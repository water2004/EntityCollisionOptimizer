package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;

import java.util.Arrays;

/**
 * Spatial filter for dense sections. Each group of 64 members has one
 * push eligibility word and 16 spatial bins per axis.
 */
final class SectionMasks {
    private static final int WIDTH = 16;
    private static final int ACTIVE = 3 * WIDTH;
    private static final int STRIDE = ACTIVE + 1;

    private final int originX, originY, originZ;
    private long[] words;

    SectionMasks(SectionMembers section) {
        originX = SectionPos.x(section.key) << 4;
        originY = SectionPos.y(section.key) << 4;
        originZ = SectionPos.z(section.key) << 4;
        words = new long[offset(section.bodySlots.length - 1) + STRIDE];
        for (int i = 0; i < section.size; i++) add(section, i);
    }

    // The low six bits of the member index select a bit within the group.
    private static int offset(int member) {
        return (member >>> 6) * STRIDE;
    }

    // The two outer bins also contain bounds extending beyond the owning section.
    private static int bin(double value, int origin) {
        return Math.clamp((int) (value - origin), 0, WIDTH - 1);
    }

    void add(SectionMembers section, int member) {
        int base = offset(member);
        if (base == words.length) words = Arrays.copyOf(words, offset(section.bodySlots.length - 1) + STRIDE);
        set(base, member, originX, section.minX[member], section.maxX[member]);
        set(base + WIDTH, member, originY, section.minY[member], section.maxY[member]);
        set(base + 2 * WIDTH, member, originZ, section.minZ[member], section.maxZ[member]);
        setActive(member, (section.flags[member] & SectionMembers.EXCLUDED) == 0);
    }

    private void set(int axis, int member, int origin, double min, double max) {
        int end = axis + bin(max, origin);
        for (int i = axis + bin(min, origin); i <= end; i++) words[i] |= 1L << member;
    }

    void move(SectionMembers section, int member, AABB box) {
        int base = offset(member);
        moveAxis(base, member, originX, section.minX[member], section.maxX[member], box.minX, box.maxX);
        moveAxis(base + WIDTH, member, originY, section.minY[member], section.maxY[member], box.minY, box.maxY);
        moveAxis(base + 2 * WIDTH, member, originZ, section.minZ[member], section.maxZ[member], box.minZ, box.maxZ);
    }

    private void moveAxis(int axis, int member, int origin, double oldMin, double oldMax, double min, double max) {
        int lo = bin(oldMin, origin), hi = bin(oldMax, origin);
        if (lo == bin(min, origin) && hi == bin(max, origin)) return;
        for (int i = lo; i <= hi; i++) words[axis + i] &= ~(1L << member);
        set(axis, member, origin, min, max);
    }

    void setActive(int member, boolean active) {
        if (active) words[offset(member) + ACTIVE] |= 1L << member;
        else words[offset(member) + ACTIVE] &= ~(1L << member);
    }

    void activateAll(int size) {
        for (int member = 0; member < size; member += Long.SIZE) {
            words[offset(member) + ACTIVE] = -1L >>> (Long.SIZE - Math.min(Long.SIZE, size - member));
        }
    }

    // Mirror the stable array compaction. Carry the next group's low bit into bit 63.
    void remove(int member, int newSize) {
        int first = offset(member), last = offset(newSize);
        long prefix = (1L << member) - 1;
        for (int group = first; group <= last; group += STRIDE) {
            for (int i = group; i < group + STRIDE; i++) {
                long shifted = words[i] >>> 1;
                if (group < last) shifted |= words[i + STRIDE] << 63;
                words[i] = (words[i] & prefix) | (shifted & ~prefix);
            }
            prefix = 0;
        }
    }

    // Interior bins guarantee strict overlap on that axis. Edge bins need exact bounds.
    private long interior(int start, int end) {
        return start + 1 < end ? range(start + 1, end - 1) : 0;
    }

    boolean visitIntersections(SectionMembers section, EntityQuery query, AABB box, int limit) {
        int minX = bin(box.minX, originX), maxX = bin(box.maxX, originX);
        int minY = WIDTH + bin(box.minY, originY), maxY = WIDTH + bin(box.maxY, originY);
        int minZ = 2 * WIDTH + bin(box.minZ, originZ), maxZ = 2 * WIDTH + bin(box.maxZ, originZ);
        for (int group = 0, base = 0; group < limit; group += Long.SIZE, base += STRIDE) {
            long x = interior(base + minX, base + maxX);
            long possible = x | words[base + minX] | words[base + maxX];
            if (possible == 0) continue;
            long z = interior(base + minZ, base + maxZ);
            possible &= z | words[base + minZ] | words[base + maxZ];
            if (possible == 0) continue;
            long y = interior(base + minY, base + maxY);
            possible &= y | words[base + minY] | words[base + maxY];
            // A callback may append new members to a group we have not visited yet.
            possible &= -1L >>> (Long.SIZE - Math.min(Long.SIZE, limit - group));
            if (possible == 0) continue;
            if (!query.visitGroup(section, group, possible, x & y & z)) return false;
            if (query.finished()) return true;
        }
        return true;
    }

    boolean scanPushable(SectionMembers section, AABB box, PushQuery query) {
        int minX = bin(box.minX, originX), maxX = bin(box.maxX, originX);
        int minY = WIDTH + bin(box.minY, originY), maxY = WIDTH + bin(box.maxY, originY);
        int minZ = 2 * WIDTH + bin(box.minZ, originZ), maxZ = 2 * WIDTH + bin(box.maxZ, originZ);
        int group = 0;
        long hits = 0;
        while (group < section.size) {
            hits = scanReady(section, query, group, hits, minX, maxX, minY, maxY, minZ, maxZ);
            if (hits == 0) return true;
            group = query.staleMember & -Long.SIZE;
            hits &= hits - 1;
            if (hits == 0) group += Long.SIZE;
            if (!query.refreshAndCollect(section)) return false;
        }
        return true;
    }

    // Return the remaining bits with the stale member first, or zero when the section is done.
    private long scanReady(SectionMembers section, PushQuery query, int group, long hits,
        int minX, int maxX, int minY, int maxY, int minZ, int maxZ) {
        for (int base = offset(group); group < section.size; group += Long.SIZE, base += STRIDE) {
            if (hits == 0) {
                hits = words[base + ACTIVE];
                if (hits == 0) continue;
                hits &= range(base + minY, base + maxY);
                if (hits == 0) continue;
                hits &= range(base + minX, base + maxX) & range(base + minZ, base + maxZ);
            }
            while (hits != 0) {
                int member = group + Long.numberOfTrailingZeros(hits);
                if (!query.tryCollect(section, member)) return hits;
                hits &= hits - 1;
            }
        }
        return 0;
    }

    private long range(int start, int end) {
        long hits = words[start];
        for (int i = start + 1; i <= end; i++) hits |= words[i];
        return hits;
    }
}
