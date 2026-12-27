package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.edtp.entitycollisionoptimizer.collision.CollisionTeams;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Owns one level's spatial index, body table and reusable query buffers. */
public final class LevelCollisions implements AutoCloseable {
    private static final EntityTypeTest<Entity, Entity> ALL_ENTITIES = EntityTypeTest.forClass(Entity.class);
    private static final Entity[] EMPTY_ENTITIES = new Entity[0];
    private final ServerLevel level;
    // The index monitor protects membership, query scratch and the batch pool.
    private final SpatialIndex spatialIndex = new SpatialIndex();
    private final CollisionStateTable bodies = new CollisionStateTable(spatialIndex);
    private final ArrayDeque<PushBatch> batchPool = new ArrayDeque<>();
    private final SpatialIndex.MetadataResolver metadataResolver = this::refreshCandidateMetadata;

    private long membershipRevision;
    private long lastPushQueryId;

    public LevelCollisions(ServerLevel level) {
        this.level = level;
    }

    private long teamRevision() {
        return ((CollisionTeams) level.getScoreboard()).eco$teamRevision();
    }

    @Override
    public void close() {
        synchronized (spatialIndex) {
            bodies.close();
            spatialIndex.close();
            batchPool.clear();
            membershipRevision++;
        }
    }

    public void blocksChanged() {
        spatialIndex.blocksChanged();
    }

    public void addEntity(Entity entity) {
        synchronized (spatialIndex) {
            if (entity.isRemoved()) return;
            int slot = bodies.startTracking(entity);
            if (slot < 0) return;
            CollisionBehavior behavior = CollisionBehavior.of(entity);
            membershipRevision++;
            spatialIndex.insertEntity(slot, entity.getBoundingBox(), SectionPos.asLong(entity.blockPosition()),
                behavior.memberFlags());
        }
    }

    public void updateSection(Entity entity) {
        synchronized (spatialIndex) {
            int slot = bodies.trackedSlot(entity);
            if (slot < 0) return;
            spatialIndex.updateEntitySection(slot, SectionPos.asLong(entity.blockPosition()));
        }
    }

    public void removeEntity(Entity entity) {
        // Chunk generation can discard an untracked entity while the level waits for that chunk.
        if (((CollisionCacheState) entity).eco$indexEntry() == null) return;
        synchronized (spatialIndex) {
            int slot = bodies.trackedSlot(entity);
            if (slot < 0) return;
            spatialIndex.removeEntity(slot);
            membershipRevision++;
            bodies.retire(slot);
        }
    }

    public Entity[] hardCollisionEntities(Entity source, AABB scan) {
        boolean hardOnly = source == null || CollisionBehavior.of(source).checksOnlyHardColliders();
        if ((hardOnly && !spatialIndex.hasHardColliders()) || scan.getSize() < 1.0E-7) return EMPTY_ENTITIES;
        synchronized (spatialIndex) {
            var query = new HardCollisions(bodies, scan.inflate(1.0E-7), hardOnly, source);
            query.run();
            return query.matches();
        }
    }

    private static final class HardCollisions extends EntityQuery {
        private final Entity source;
        private Entity[] hits = EMPTY_ENTITIES;
        private int count;

        HardCollisions(CollisionStateTable bodies, AABB box, boolean hardOnly, Entity source) {
            super(bodies, box, hardOnly);
            this.source = source;
        }

        @Override boolean accept(Entity target) {
            if (target == source || target.isSpectator()) return true;
            if (source == null ? target.canBeCollidedWith(null) : source.canCollideWith(target)) {
                if (count == hits.length) hits = Arrays.copyOf(hits, Math.max(1, count * 2));
                hits[count++] = target;
            }
            return true;
        }

        Entity[] matches() { return count == hits.length ? hits : Arrays.copyOf(hits, count); }
    }

    public <T extends Entity> void getEntities(
        EntityTypeTest<Entity, T> type, AABB box, AbortableIterationConsumer<? super T> consumer) {
        synchronized (spatialIndex) {
            new EntityQuery(bodies, box, false) {
                @Override boolean accept(Entity entity) {
                    T candidate = type.tryCast(entity);
                    return candidate == null || !consumer.accept(candidate).shouldAbort();
                }
            }.run();
        }
    }

    public void getEntities(AABB box, AbortableIterationConsumer<Entity> consumer) {
        getEntities(ALL_ENTITIES, box, consumer);
    }

    public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) {
        Entity[] candidates = hardCollisionEntities(entity, box);
        if (candidates.length == 0) return List.of();
        List<VoxelShape> shapes = new ArrayList<>(candidates.length);
        for (Entity target : candidates) shapes.add(Shapes.create(target.getBoundingBox()));
        return List.copyOf(shapes);
    }

    // Caller holds the index monitor until the result is consumed or transferred to a batch.
    private PushQuery queryPushable(Entity excluded, AABB queryBounds,
        PlayerTeam sourceTeam, Team.CollisionRule sourceRule, boolean batchPush) {
        // Reentrant queries overwrite scratch. Only a membership change requires rereading derived teams.
        long queryId = ++lastPushQueryId;
        while (true) {
            // Each section checks these revisions lazily, when the query reaches it.
            spatialIndex.blockRevisionAtQuery = spatialIndex.blockRevision();
            spatialIndex.teamRevisionAtQuery = teamRevision();
            long revision = membershipRevision;
            int excludedSlot = excluded == null ? -1 : bodies.trackedSlot(excluded);
            PushQuery result = spatialIndex.queryPushable(queryBounds, excludedSlot, sourceTeam,
                    sourceRule, batchPush, queryId, metadataResolver);
            if (result != null) return result;
            if (revision != membershipRevision) queryId = ++lastPushQueryId;
        }
    }

    /** Returns candidates without binding bodies or borrowing their velocity rows. */
    public List<Entity> getPushableEntities(Entity excluded, AABB queryBounds,
        PlayerTeam sourceTeam, Team.CollisionRule sourceRule) {
        synchronized (spatialIndex) {
            PushQuery result = queryPushable(excluded, queryBounds, sourceTeam, sourceRule, false);
            List<Entity> entities = new ArrayList<>(result.size());
            for (int index = 0; index < result.size(); index++) entities.add(bodies.trackedEntity(result.get(index)));
            return entities;
        }
    }

    public PushBatch collectPushable(LivingEntity source, PlayerTeam sourceTeam,
        Team.CollisionRule sourceRule) {
        synchronized (spatialIndex) {
            long ownershipRevision = bodies.ownershipTransferRevision();
            PushQuery result = queryPushable(source, source.getBoundingBox(), sourceTeam, sourceRule,
                CollisionBehavior.of(source).batchPushSource());
            PushBatch batch = batchPool.pollFirst();
            if (batch == null) batch = new PushBatch(this, bodies);
            batch.prepare(result, source, ownershipRevision);
            return batch;
        }
    }

    // PushBatch.close holds the spatial index monitor through release and pool return.
    void recycle(PushBatch batch) {
        batchPool.addFirst(batch);
    }

    private boolean refreshCandidateMetadata(int slot, int requiredFields, long queryId) {
        Entity entity = bodies.trackedEntity(slot);
        long membership = membershipRevision;
        boolean selectable = true;
        if ((requiredFields & SectionMembers.STATE_MISSING) != 0) {
            CollisionCacheState state = (CollisionCacheState) entity;
            long entityRevision = state.eco$collisionRevision();
            long blockRevision = spatialIndex.blockRevision();
            int flags = entity.isRemoved() || entity.isSpectator() ? 0
                    : bodies.pushStates.resolve(slot, entity, entityRevision, blockRevision);
            selectable = (flags & CollisionCacheState.PUSHABLE) != 0;
            boolean passenger = (flags & CollisionCacheState.PASSENGER) != 0;
            // isPushable can pump chunk tasks. Never publish its old result into a retired/reused slot.
            if (membership != membershipRevision
                    || entityRevision != state.eco$collisionRevision()
                    || blockRevision != spatialIndex.blockRevision()) return false;
            spatialIndex.updatePushState(slot, selectable, passenger);
        }
        if ((requiredFields & SectionMembers.TEAM_MISSING) != 0 && selectable) {
            long beforeLookup = teamRevision();
            PlayerTeam team = entity.getTeam();
            Team.CollisionRule rule = team == null ? Team.CollisionRule.ALWAYS : team.getCollisionRule();
            if (membership != membershipRevision || beforeLookup != teamRevision()) return false;
            spatialIndex.updateEntityTeam(slot, team, rule, queryId);
        }
        return spatialIndex.blockRevisionAtQuery == spatialIndex.blockRevision()
                && spatialIndex.teamRevisionAtQuery == teamRevision();
    }
}
