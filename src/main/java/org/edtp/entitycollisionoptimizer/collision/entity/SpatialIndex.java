package org.edtp.entitycollisionoptimizer.collision.entity;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.edtp.entitycollisionoptimizer.collision.entity.SectionMembers.*;

/** Level collisions serialize queries on this monitor. Producers only publish pending entity changes. */
final class SpatialIndex implements AutoCloseable {
    private final Long2ObjectOpenHashMap<SectionMembers> sections = new Long2ObjectOpenHashMap<>();
    // A body slot maps to a section and the entity's insertion index within it.
    private SectionMembers[] sectionByBody = new SectionMembers[256];
    private int[] indexInSection = new int[256];
    private final AtomicReference<IndexedEntity> pending = new AtomicReference<>();
    private final QueryResult result = new QueryResult();
    // Nested queries reuse result. A section move can also invalidate a suspended member.
    private long querySequence;
    private final AtomicLong blockRevision = new AtomicLong();
    long blockRevisionAtQuery, teamRevisionAtQuery;

    void blocksChanged() { blockRevision.incrementAndGet(); }
    long blockRevision() { return blockRevision.get(); }

    @FunctionalInterface
    interface MetadataResolver {
        boolean refresh(int bodySlot, int fields, long queryId);
    }

    private boolean scanPushableSection(SectionMembers section, AABB box, int excludedBody,
        MetadataResolver resolver, long sequence) {
        // Expire exclusions before checking for an empty section or reading active masks.
        section.invalidateStaleFields(blockRevisionAtQuery, teamRevisionAtQuery);
        if (section.size == section.excludedCount) return true;
        int member = 0;
        while ((member = result.scanPushable(section, box, excludedBody, member)) < section.size) {
            if (!resolver.refresh(section.bodySlots[member], result.missingFields, result.queryId)
                    || querySequence != sequence || pending.getAcquire() != null) return false;
        }
        return true;
    }

    void enqueue(IndexedEntity entry) {
        IndexedEntity previous;
        do {
            previous = pending.get();
            entry.next = previous;
        } while (!pending.compareAndSet(previous, entry));
    }

    private void publishPending() {
        if (pending.getAcquire() == null) return;
        IndexedEntity entry = pending.getAndSet(null);
        while (entry != null) {
            IndexedEntity next = entry.next;
            entry.next = null;
            entry.publish();
            entry = next;
        }
    }

    private SectionMembers getOrCreateSection(long key) {
        SectionMembers section = sections.get(key);
        if (section == null) {
            section = new SectionMembers(key);
            sections.put(key, section);
        }
        return section;
    }

    void insertEntity(int bodySlot, AABB bounds, long key, boolean hard, boolean derivedTeam) {
        if (bodySlot >= sectionByBody.length) {
            int capacity = Math.max(bodySlot + 1, sectionByBody.length * 2);
            sectionByBody = Arrays.copyOf(sectionByBody, capacity);
            indexInSection = Arrays.copyOf(indexInSection, capacity);
        }
        SectionMembers section = getOrCreateSection(key);
        sectionByBody[bodySlot] = section;
        indexInSection[bodySlot] = section.insert(bodySlot, UNBOUND | STATE_MISSING | TEAM_MISSING
                | (hard ? HARD : 0) | (derivedTeam ? DERIVED_TEAM : 0), bounds);
    }

    void removeEntity(int bodySlot) {
        SectionMembers section = sectionByBody[bodySlot];
        section.remove(indexInSection[bodySlot], indexInSection);
        if (section.size == 0) sections.remove(section.key);
        sectionByBody[bodySlot] = null;
    }

    void updateEntitySection(int bodySlot, long key) {
        SectionMembers old = sectionByBody[bodySlot];
        querySequence++;
        invalidatePushState(bodySlot);
        if (old.key == key) return;
        SectionMembers next = getOrCreateSection(key);
        int destinationIndex = next.transferFrom(old, indexInSection[bodySlot]);
        // The destination may already have consumed a scoreboard change that the
        // source section has not seen. Moving always invalidates the state bits.
        if (old.teamRevision != teamRevisionAtQuery) next.flags[destinationIndex] |= TEAM_MISSING;
        removeEntity(bodySlot);
        sectionByBody[bodySlot] = next;
        indexInSection[bodySlot] = destinationIndex;
    }

    // A set bit requests a binding check. Only a completed batch can clear it.
    void setBodyBound(int bodySlot, boolean bound) {
        SectionMembers section = sectionByBody[bodySlot];
        if (bound) section.flags[indexInSection[bodySlot]] &= ~UNBOUND;
        else section.flags[indexInSection[bodySlot]] |= UNBOUND;
    }

    void updateEntityBounds(int bodySlot, AABB bounds) {
        sectionByBody[bodySlot].move(indexInSection[bodySlot], bounds);
        invalidatePushState(bodySlot);
    }

    void updateEntityState(int bodySlot, boolean selectable, boolean passenger, boolean batchTarget, boolean hard) {
        SectionMembers section = sectionByBody[bodySlot];
        int member = indexInSection[bodySlot];
        section.updateFlags(member, (section.flags[member] & (DERIVED_TEAM | TEAM_MISSING | UNBOUND | PUSH_RELATIONS))
                | (selectable ? 0 : EXCLUDED) | (passenger ? PASSENGER : 0)
                | (batchTarget ? BATCH_PUSH : 0) | (hard ? HARD : 0));
    }

    void updateEntityTeam(int bodySlot, PlayerTeam team, Team.CollisionRule rule, long queryId) {
        SectionMembers section = sectionByBody[bodySlot];
        int member = indexInSection[bodySlot];
        section.teams[member] = team;
        section.teamQueryIds[member] = queryId;
        section.flags[member] = (section.flags[member] & ~(TEAM_MISSING | PUSH_RELATIONS)) | pushRelations(rule);
    }

    void invalidatePushState(int bodySlot) {
        SectionMembers section = sectionByBody[bodySlot];
        int member = indexInSection[bodySlot];
        section.updateFlags(member, (section.flags[member] & ~EXCLUDED) | STATE_MISSING);
    }

    QueryResult queryEntities(AABB box) {
        return query(box, -1, false, null);
    }

    QueryResult queryHard(AABB box, int excludedBody, boolean hardOnly) {
        return query(box, excludedBody, hardOnly, null);
    }

    /** Returns null if a metadata callback invalidated the scan. */
    QueryResult queryPushable(AABB box, int excludedBody, PlayerTeam team, Team.CollisionRule rule,
        boolean batchPush, long queryId, MetadataResolver resolver) {
        result.beginPush(team, rule, batchPush, queryId);
        return query(box, excludedBody, false, resolver);
    }

    private QueryResult query(AABB box, int excludedBody, boolean hardOnly, MetadataResolver resolver) {
        long sequence = ++querySequence;
        publishPending();
        result.reset(sectionByBody.length);
        if (!(box.minX < box.maxX && box.minY < box.maxY && box.minZ < box.maxZ)
                || !Double.isFinite(box.minX) || !Double.isFinite(box.minY) || !Double.isFinite(box.minZ)
                || !Double.isFinite(box.maxX) || !Double.isFinite(box.maxY) || !Double.isFinite(box.maxZ)) {
            return result;
        }
        int x0 = SectionPos.posToSectionCoord(box.minX - 2), x1 = SectionPos.posToSectionCoord(box.maxX + 2);
        int y0 = SectionPos.posToSectionCoord(box.minY - 4), y1 = SectionPos.posToSectionCoord(box.maxY);
        int z0 = SectionPos.posToSectionCoord(box.minZ - 2), z1 = SectionPos.posToSectionCoord(box.maxZ + 2);
        // Packed section keys sort X signed, then Z and Y unsigned across zero.
        int firstZ = z0 < 0 && z1 >= 0 ? 0 : z0;
        int firstY = y0 < 0 && y1 >= 0 ? 0 : y0;
        for (int x = x0; x <= x1; x++) {
            int z = firstZ;
            for (int zi = 0; zi <= z1 - z0; zi++, z = z == z1 ? z0 : z + 1) {
                int y = firstY;
                for (int yi = 0; yi <= y1 - y0; yi++, y = y == y1 ? y0 : y + 1) {
                    SectionMembers section = sections.get(SectionPos.asLong(x, y, z));
                    if (section == null) continue;
                    if (resolver == null) {
                        result.collectIntersections(section, box, excludedBody, hardOnly);
                    } else if (!scanPushableSection(section, box, excludedBody, resolver, sequence)) {
                        return null;
                    }
                }
            }
        }
        return result;
    }

    @Override public void close() {
        sections.clear();
        Arrays.fill(sectionByBody, null);
        pending.set(null);
    }
}
