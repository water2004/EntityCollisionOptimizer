package org.edtp.entitycollisionoptimizer.collision.entity;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;

import java.util.Arrays;

/** Contiguous in section insertion order. Each member refers to a level-local body slot. */
final class SectionMembers {
    static final int STATE_MISSING = 1, TEAM_MISSING = 2;
    static final int EXCLUDED = 4, PASSENGER = 8, BATCH_PUSH = 16, HARD = 32, DERIVED_TEAM = 64;
    static final int UNBOUND = 128;
    static final int PUSH_ALLIES = 1 << 8, PUSH_OTHERS = 1 << 9;
    static final int PUSH_RELATIONS = PUSH_ALLIES | PUSH_OTHERS;

    // Each side must allow the same relationship. Store the allowed targets with the other hot flags.
    static int pushRelations(Team.CollisionRule rule) {
        return switch (rule) {
            case ALWAYS -> PUSH_RELATIONS;
            case NEVER -> 0;
            case PUSH_OWN_TEAM -> PUSH_OTHERS;
            case PUSH_OTHER_TEAMS -> PUSH_ALLIES;
        };
    }

    // Build on the first dense push query. Hysteresis avoids rebuilding around the cutoff.
    private static final int MASK_THRESHOLD = Long.SIZE;

    final long key;
    int size, excludedCount;
    private long blockRevision;
    long teamRevision;
    // General queries reuse existing spatial bins without building them or consulting push eligibility.
    SectionMasks masks;
    // Type eligibility is fixed at insertion. Spectator and collision predicates are read live.
    private final IntArrayList hardIndices = new IntArrayList();
    EntityQuery reader;
    int[] bodySlots = new int[8], flags = new int[8];
    PlayerTeam[] teams = new PlayerTeam[8];
    long[] teamQueryIds = new long[8];
    double[] minX = new double[8], minY = new double[8], minZ = new double[8];
    double[] maxX = new double[8], maxY = new double[8], maxZ = new double[8];

    SectionMembers(long key) { this.key = key; }

    private int append(int bodySlot, int state) {
        if (size == bodySlots.length) grow();
        int member = size++;
        bodySlots[member] = bodySlot;
        flags[member] = state;
        if ((state & HARD) != 0) hardIndices.add(member);
        if ((state & EXCLUDED) != 0) excludedCount++;
        return member;
    }

    SectionMasks pushMasks() {
        if (masks == null && size >= MASK_THRESHOLD) masks = new SectionMasks(this);
        return masks;
    }

    int insert(int bodySlot, int state, AABB box) {
        int member = append(bodySlot, state);
        bounds(member, box);
        if (masks != null) masks.add(this, member);
        return member;
    }

    void move(int member, AABB box) {
        if (masks != null) masks.move(this, member, box);
        bounds(member, box);
    }

    private void bounds(int member, AABB box) {
        minX[member] = box.minX;
        minY[member] = box.minY;
        minZ[member] = box.minZ;
        maxX[member] = box.maxX;
        maxY[member] = box.maxY;
        maxZ[member] = box.maxZ;
    }

    int transferFrom(SectionMembers from, int member) {
        int destination = append(from.bodySlots[member], from.flags[member]);
        minX[destination] = from.minX[member];
        minY[destination] = from.minY[member];
        minZ[destination] = from.minZ[member];
        maxX[destination] = from.maxX[member];
        maxY[destination] = from.maxY[member];
        maxZ[destination] = from.maxZ[member];
        teams[destination] = from.teams[member];
        teamQueryIds[destination] = from.teamQueryIds[member];
        if (masks != null) masks.add(this, destination);
        return destination;
    }

    void invalidateStaleFields(long currentBlockRevision, long currentTeamRevision) {
        if (currentBlockRevision == blockRevision && currentTeamRevision == teamRevision) return;
        int fields = 0;
        int keep = -1;
        if (currentBlockRevision != blockRevision) {
            blockRevision = currentBlockRevision;
            fields |= STATE_MISSING;
            keep = ~EXCLUDED;
            excludedCount = 0;
            if (masks != null) masks.activateAll(size);
        }
        if (currentTeamRevision != teamRevision) {
            teamRevision = currentTeamRevision;
            fields |= TEAM_MISSING;
        }
        for (int i = 0; i < size; i++) flags[i] = (flags[i] & keep) | fields;
    }

    void updateFlags(int member, int state) {
        int changed = flags[member] ^ state;
        if ((changed & EXCLUDED) != 0) {
            excludedCount += (state & EXCLUDED) != 0 ? 1 : -1;
            if (masks != null) masks.setActive(member, (state & EXCLUDED) == 0);
        }
        flags[member] = state;
    }

    int memberCount(boolean hardOnly) { return hardOnly ? hardIndices.size() : size; }

    int memberAt(int position, boolean hardOnly) {
        return hardOnly ? hardIndices.getInt(position) : position;
    }

    boolean intersects(int member, AABB box) {
        // Reject vertically separated entities before loading X/Z.
        return (box.minY < maxY[member] & box.maxY > minY[member])
                && (box.minX < maxX[member] & box.maxX > minX[member]
                    & box.minZ < maxZ[member] & box.maxZ > minZ[member]);
    }

    void remove(int member, int[] indexInSection) {
        if (reader != null) reader.beforeCompaction(this);
        if (!hardIndices.isEmpty()) {
            int position = Arrays.binarySearch(hardIndices.elements(), 0, hardIndices.size(), member);
            if (position >= 0) hardIndices.removeInt(position);
            else position = ~position;
            for (int i = position; i < hardIndices.size(); i++) hardIndices.elements()[i]--;
        }
        if ((flags[member] & EXCLUDED) != 0) excludedCount--;
        int tail = --size - member;
        if (masks != null) {
            if (size < MASK_THRESHOLD / 2) masks = null;
            else masks.remove(member, size);
        }
        if (tail == 0) {
            teams[size] = null;
            return;
        }
        // A swap with the last member would change push order and velocity rounding.
        System.arraycopy(bodySlots, member + 1, bodySlots, member, tail);
        System.arraycopy(flags, member + 1, flags, member, tail);
        System.arraycopy(teams, member + 1, teams, member, tail);
        teams[size] = null;
        System.arraycopy(teamQueryIds, member + 1, teamQueryIds, member, tail);
        System.arraycopy(minX, member + 1, minX, member, tail);
        System.arraycopy(minY, member + 1, minY, member, tail);
        System.arraycopy(minZ, member + 1, minZ, member, tail);
        System.arraycopy(maxX, member + 1, maxX, member, tail);
        System.arraycopy(maxY, member + 1, maxY, member, tail);
        System.arraycopy(maxZ, member + 1, maxZ, member, tail);
        for (int i = member; i < size; i++) indexInSection[bodySlots[i]] = i;
    }

    private void grow() {
        int capacity = size + (size >> 1);
        bodySlots = Arrays.copyOf(bodySlots, capacity);
        flags = Arrays.copyOf(flags, capacity);
        teams = Arrays.copyOf(teams, capacity);
        teamQueryIds = Arrays.copyOf(teamQueryIds, capacity);
        minX = Arrays.copyOf(minX, capacity);
        minY = Arrays.copyOf(minY, capacity);
        minZ = Arrays.copyOf(minZ, capacity);
        maxX = Arrays.copyOf(maxX, capacity);
        maxY = Arrays.copyOf(maxY, capacity);
        maxZ = Arrays.copyOf(maxZ, capacity);
    }
}
