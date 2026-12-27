package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import static org.edtp.entitycollisionoptimizer.collision.entity.SectionMembers.*;

/** One reusable push scan per index. A nested scan invalidates the caller's partial result. */
final class PushQuery implements SpatialIndex.SectionVisitor {
    private final SpatialIndex index;
    private SpatialIndex.MetadataResolver resolver;
    private AABB box;
    private int excludedBody;
    private long queryId;
    // The sign bit marks a target that can be pushed without a virtual callback.
    private int[] candidates = new int[0];
    private int count, nonPassengers;
    private PlayerTeam sourceTeam;
    private int alliedMask, otherMask;
    private boolean batchPush;
    boolean singleRun;
    boolean needsBinding;

    PushQuery(SpatialIndex index) { this.index = index; }

    void begin(AABB box, int excludedBody, PlayerTeam team, Team.CollisionRule rule,
        boolean batchPush, long queryId, SpatialIndex.MetadataResolver resolver, int capacity) {
        this.box = box;
        this.excludedBody = excludedBody;
        this.resolver = resolver;
        sourceTeam = team;
        int relations = pushRelations(rule);
        otherMask = relations & PUSH_OTHERS;
        // Two unteamed entities are not allies even though their team references compare equal.
        alliedMask = team == null ? otherMask : relations & PUSH_ALLIES;
        this.batchPush = batchPush;
        this.queryId = queryId;
        count = nonPassengers = 0;
        singleRun = batchPush;
        needsBinding = false;
        if (capacity > candidates.length) {
            candidates = new int[capacity];
        }
    }

    int size() { return count; }
    int nonPassengerCount() { return nonPassengers; }
    int get(int index) { return candidates[index] & Integer.MAX_VALUE; }

    // The batch owns the completed buffer until close, even across nested queries.
    int[] takeCandidates(int[] spare) {
        int[] completed = candidates;
        candidates = spare;
        count = nonPassengers = 0;
        return completed;
    }

    @Override
    public boolean visit(SectionMembers section) {
        // A block change can reactivate excluded members. Expire flags before reading any mask.
        section.invalidateStaleFields(index.blockRevisionAtQuery, index.teamRevisionAtQuery);
        if (section.size == section.excludedCount) return true;
        SectionMasks masks = section.pushMasks();
        if (masks == null) {
            for (int member = 0; member < section.size; member++) {
                if ((section.flags[member] & EXCLUDED) != 0) continue;
                if (!collect(section, member)) return false;
            }
            return true;
        }

        var bins = masks.bins(box);
        for (int group = 0; group < section.size; group += Long.SIZE) {
            long hits = masks.candidates(group, bins);
            while (hits != 0) {
                int member = group + Long.numberOfTrailingZeros(hits);
                if (!collect(section, member)) return false;
                hits &= hits - 1;
            }
        }
        return true;
    }

    // A false return aborts the entire scan. The caller retries with fresh input and scratch.
    private boolean collect(SectionMembers section, int member) {
        if (!section.intersects(member, box)) return true;
        int bodySlot = section.bodySlots[member];
        if (bodySlot == excludedBody) return true;
        int flags = section.flags[member];
        int required = flags & (STATE_MISSING | TEAM_MISSING);
        if ((flags & DERIVED_TEAM) != 0 && section.teamQueryIds[member] != queryId) required |= TEAM_MISSING;
        if (required != 0) {
            long revision = index.scanRevision();
            if (!resolver.refresh(bodySlot, required, queryId) || !index.canResume(revision)) return false;
            flags = section.flags[member];
            if ((flags & EXCLUDED) != 0) return true;
        }
        int relation = section.teams[member] == sourceTeam ? alliedMask : otherMask;
        if ((flags & relation) != 0) {
            if ((flags & PASSENGER) == 0) nonPassengers++;
            if ((flags & UNBOUND) != 0) needsBinding = true;
            if (batchPush && (flags & BATCH_PUSH) != 0) {
                candidates[count++] = bodySlot | Integer.MIN_VALUE;
            } else {
                singleRun = false;
                candidates[count++] = bodySlot;
            }
        }
        return true;
    }
}
