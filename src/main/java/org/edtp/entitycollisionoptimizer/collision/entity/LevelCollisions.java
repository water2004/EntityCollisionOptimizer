package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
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
import org.edtp.entitycollisionoptimizer.collision.CollisionRevisions;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Owns one level's spatial index, body table and reusable query buffers. */
public final class LevelCollisions implements AutoCloseable {
    private static final EntityTypeTest<Entity, Entity> ALL_ENTITIES = EntityTypeTest.forClass(Entity.class);
    private static final Entity[] EMPTY_ENTITIES = new Entity[0];
    // The index monitor protects membership, query scratch and the batch pool.
    private final SpatialIndex spatialIndex = new SpatialIndex();
    private final CollisionStateTable bodies = new CollisionStateTable(spatialIndex);
    private final ArrayDeque<PushBatch> batchPool = new ArrayDeque<>();
    // Snapshot references before a callback can remove a candidate and reuse its slot.
    private final ArrayDeque<Entity[]> entityQuerySnapshots = new ArrayDeque<>();
    private final SpatialIndex.MetadataResolver metadataResolver = this::refreshCandidateMetadata;

    private long membershipRevision;

    // Potential hard colliders, including spectators. Zero can skip an entire
    // hard-only query without publishing unrelated movement updates.
    private volatile int hardColliderCount;
    private long lastPushQueryId;

    @Override
    public void close() {
        synchronized (spatialIndex) {
            bodies.close();
            spatialIndex.close();
            batchPool.clear();
            entityQuerySnapshots.clear();
            hardColliderCount = 0;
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
            if (behavior.potentialHardCollider()) hardColliderCount++;
            membershipRevision++;
            spatialIndex.insertEntity(slot, entity.getBoundingBox(), SectionPos.asLong(entity.blockPosition()),
                !entity.isSpectator() && behavior.potentialHardCollider(), behavior.derivedTeam());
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
            if (CollisionBehavior.of(entity).potentialHardCollider()) hardColliderCount--;
            membershipRevision++;
            bodies.retire(slot);
        }
    }

    public Entity[] hardCollisionEntities(Entity source, AABB scan) {
        boolean hardOnly = source == null || CollisionBehavior.of(source).checksOnlyHardColliders();
        if ((hardOnly && hardColliderCount == 0) || scan.getSize() < 1.0E-7) return EMPTY_ENTITIES;
        synchronized (spatialIndex) {
            // A placement check may query with an entity that has never been tracked.
            int excluded = source == null ? -1 : bodies.trackedSlot(source);
            QueryResult result = spatialIndex.queryHard(scan.inflate(1.0E-7), excluded, hardOnly);
            if (result.size() == 0) {
                return EMPTY_ENTITIES;
            }
            int size = result.size();
            Entity[] matches = new Entity[size];
            for (int index = 0; index < size; index++) matches[index] = bodies.trackedEntity(result.get(index));
            int count = 0;
            for (int index = 0; index < size; index++) {
                Entity target = matches[index];
                if (target.isRemoved() || target.isSpectator()) continue;
                if (source == null ? !target.canBeCollidedWith(null) : !source.canCollideWith(target)) continue;
                matches[count++] = target;
            }
            if (count == 0) return EMPTY_ENTITIES;
            return count == matches.length ? matches : Arrays.copyOf(matches, count);
        }
    }

    public <T extends Entity> void getEntities(
        EntityTypeTest<Entity, T> type, AABB box, AbortableIterationConsumer<? super T> consumer) {
        synchronized (spatialIndex) {
            QueryResult result = spatialIndex.queryEntities(box);
            int count = result.size();
            if (count == 0) return;
            Entity[] snapshot = snapshot(result);
            try {
                for (int index = 0; index < count; index++) {
                    T candidate = type.tryCast(snapshot[index]);
                    if (candidate != null && consumer.accept(candidate).shouldAbort()) break;
                }
            } finally {
                Arrays.fill(snapshot, 0, count, null);
                entityQuerySnapshots.addFirst(snapshot);
            }
        }
    }

    public void getEntities(AABB box, AbortableIterationConsumer<Entity> consumer) {
        getEntities(ALL_ENTITIES, box, consumer);
    }

    // Resolve IDs before calling user code. Nested queries may recycle IDs and overwrite index scratch.
    private Entity[] snapshot(QueryResult result) {
        Entity[] snapshot = entityQuerySnapshots.pollFirst();
        if (snapshot == null || snapshot.length < result.size()) {
            int capacity = 16;
            while (capacity < result.size()) capacity = Math.multiplyExact(capacity, 2);
            snapshot = new Entity[capacity];
        }
        for (int i = 0; i < result.size(); i++) snapshot[i] = bodies.trackedEntity(result.get(i));
        return snapshot;
    }

    public List<VoxelShape> getEntityCollisions(Entity entity, AABB box) {
        Entity[] candidates = hardCollisionEntities(entity, box);
        if (candidates.length == 0) return List.of();
        List<VoxelShape> shapes = new ArrayList<>(candidates.length);
        for (Entity target : candidates) shapes.add(Shapes.create(target.getBoundingBox()));
        return List.copyOf(shapes);
    }

    // Caller holds the index monitor until the result is consumed or transferred to a batch.
    private QueryResult queryPushable(Entity excluded, AABB queryBounds,
        PlayerTeam sourceTeam, Team.CollisionRule sourceRule, boolean batchPush) {
        // Reentrant queries overwrite scratch. Only a membership change requires rereading derived teams.
        long queryId = ++lastPushQueryId;
        while (true) {
            // Each section checks these revisions lazily, when the query reaches it.
            spatialIndex.blockRevisionAtQuery = spatialIndex.blockRevision();
            spatialIndex.teamRevisionAtQuery = CollisionRevisions.teamRevision();
            long revision = membershipRevision;
            int excludedSlot = excluded == null ? -1 : bodies.trackedSlot(excluded);
            QueryResult result = spatialIndex.queryPushable(queryBounds, excludedSlot, sourceTeam,
                    sourceRule, batchPush, queryId, metadataResolver);
            if (result != null) return result;
            if (revision != membershipRevision) queryId = ++lastPushQueryId;
        }
    }

    /** Returns candidates without binding bodies or borrowing their velocity rows. */
    public List<Entity> getPushableEntities(Entity excluded, AABB queryBounds,
        PlayerTeam sourceTeam, Team.CollisionRule sourceRule) {
        synchronized (spatialIndex) {
            QueryResult result = queryPushable(excluded, queryBounds, sourceTeam, sourceRule, false);
            List<Entity> entities = new ArrayList<>(result.size());
            for (int index = 0; index < result.size(); index++) entities.add(bodies.trackedEntity(result.get(index)));
            return entities;
        }
    }

    public PushBatch collectPushable(LivingEntity source, PlayerTeam sourceTeam,
        Team.CollisionRule sourceRule) {
        synchronized (spatialIndex) {
            long ownershipRevision = bodies.ownershipTransferRevision();
            QueryResult result = queryPushable(source, source.getBoundingBox(), sourceTeam, sourceRule,
                CollisionBehavior.of(source).batchPushSource());
            PushBatch batch = batchPool.pollFirst();
            if (batch == null) {
                batch = new PushBatch(this, bodies);
            }
            try {
                batch.prepare(result, source, ownershipRevision);
                return batch;
            } catch (RuntimeException failure) {
                batch.close();
                throw failure;
            }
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
            CollisionBehavior behavior = CollisionBehavior.of(entity);
            boolean hardCollidable = !entity.isRemoved() && !entity.isSpectator() && behavior.potentialHardCollider();
            // isPushable can pump chunk tasks. Never publish its old result into a retired/reused slot.
            if (membership != membershipRevision
                    || entityRevision != state.eco$collisionRevision()
                    || blockRevision != spatialIndex.blockRevision()) return false;
            spatialIndex.updateEntityState(slot, selectable, passenger, behavior.batchPushTarget(), hardCollidable);
        }
        if ((requiredFields & SectionMembers.TEAM_MISSING) != 0 && selectable) {
            long teamRevision = CollisionRevisions.teamRevision();
            PlayerTeam team = entity.getTeam();
            if (membership != membershipRevision || teamRevision != CollisionRevisions.teamRevision()) return false;
            // Team-only refresh never evaluates pushability or reads the entity's block state.
            spatialIndex.updateEntityTeam(slot, team,
                    team == null ? Team.CollisionRule.ALWAYS : team.getCollisionRule(), queryId);
        }
        return spatialIndex.blockRevisionAtQuery == spatialIndex.blockRevision()
                && spatialIndex.teamRevisionAtQuery == CollisionRevisions.teamRevision();
    }
}
