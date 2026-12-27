package org.edtp.entitycollisionoptimizer.collision.blocks;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/** Palette-owned halo masks: serialized mutations, lock-free published row reads. */
public final class CollisionRows {
    private static final VarHandle LONG = MethodHandles.arrayElementVarHandle(long[].class);
    // Each row packs the interior, face and edge planes into consecutive 16-bit fields.
    private final long[] masks = new long[256];
    private final long[] known = new long[4];

    public boolean known(int row) {
        return ((long) LONG.getAcquire(known, row >>> 6) & (1L << (row & 63))) != 0;
    }

    public boolean knownRectangle(int minY, int maxY, int minZ, int maxZ) {
        long zMask = ((1L << (maxZ - minZ + 1)) - 1) << minZ;
        for (int y = minY; y <= maxY; y++) {
            long mask = zMask << ((y & 3) * 16);
            if (((long) LONG.getAcquire(known, y >>> 2) & mask) != mask) return false;
        }
        return true;
    }

    public void initialize(int row, long bits) {
        LONG.setRelease(masks, row, bits);
        int word = row >>> 6;
        LONG.setRelease(known, word, known[word] | (1L << (row & 63)));
    }

    public long masks(int row) { return (long) LONG.getAcquire(masks, row); }

    // The palette writer checks row presence under its monitor before looking up the current state.
    public void updateKnownRow(int index, long flags) {
        int row = index >>> 4;
        int bit = index & 15;
        long positions = 0x0001_0001_0001L << bit;
        LONG.setRelease(masks, row, (masks[row] & ~positions) | (flags << bit));
    }
}
