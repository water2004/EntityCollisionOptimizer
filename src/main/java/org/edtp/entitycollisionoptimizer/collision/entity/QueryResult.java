package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import static org.edtp.entitycollisionoptimizer.collision.entity.SectionMembers.*;

/** Reusable scratch for one spatial index. Nested queries overwrite the current scan. */
final class QueryResult {
    // The sign bit marks a target that can be pushed without a virtual callback.
    private int[] candidates = new int[0];
    private int count, nonPassengers;
    private PlayerTeam sourceTeam;
    private int alliedMask, otherMask;
    int missingFields;
    private boolean batchPush;
    boolean singleRun;
    boolean needsBinding;
    long queryId;

    void beginPush(PlayerTeam team, Team.CollisionRule rule, boolean batchPush, long queryId) {
        sourceTeam = team;
        int relations = pushRelations(rule);
        otherMask = relations & PUSH_OTHERS;
        // Two unteamed entities are not allies even though their team references compare equal.
        alliedMask = team == null ? otherMask : relations & PUSH_ALLIES;
        this.batchPush = batchPush;
        this.queryId = queryId;
    }

    void reset(int capacity) {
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

    private static boolean intersects(SectionMembers section, int member, AABB box) {
        // Reject vertically separated entities before loading X/Z. Use & within each group.
        return (box.minY < section.maxY[member] & box.maxY > section.minY[member])
                && (box.minX < section.maxX[member] & box.maxX > section.minX[member]
                    & box.minZ < section.maxZ[member] & box.maxZ > section.minZ[member]);
    }

    void collectIntersections(SectionMembers section, AABB box, int excludedBody, boolean hardOnly) {
        int next = count;
        if (hardOnly) {
            for (int hard = 0; hard < section.hardIndices.size(); hard++) {
                int member = section.hardIndices.getInt(hard);
                if (intersects(section, member, box) && section.bodySlots[member] != excludedBody) {
                    candidates[next++] = section.bodySlots[member];
                }
            }
        } else {
            for (int member = 0; member < section.size; member++) {
                if (intersects(section, member, box) && section.bodySlots[member] != excludedBody) {
                    candidates[next++] = section.bodySlots[member];
                }
            }
        }
        count = next;
    }

    // Pause at an unresolved candidate. The caller resumes at this member after checking for reentry.
    int scanPushable(SectionMembers section, AABB box, int excludedBody, int start) {
        SectionMasks masks = section.pushMasks();
        if (masks != null) return masks.scanPushable(section, box, excludedBody, start, this);
        for (int member = start; member < section.size; member++) {
            if ((section.flags[member] & EXCLUDED) != 0) continue;
            if (!tryCollectPushable(section, member, box, excludedBody)) return member;
        }
        return section.size;
    }

    // False suspends the scan for metadata. Filtered candidates need no callback.
    boolean tryCollectPushable(SectionMembers section, int member, AABB box, int excludedBody) {
        if (!intersects(section, member, box)) return true;
        int bodySlot = section.bodySlots[member];
        if (bodySlot == excludedBody) return true;
        int flags = section.flags[member];
        int required = flags & (STATE_MISSING | TEAM_MISSING);
        if ((flags & DERIVED_TEAM) != 0 && section.teamQueryIds[member] != queryId) required |= TEAM_MISSING;
        if (required != 0) {
            missingFields = required;
            return false;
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
