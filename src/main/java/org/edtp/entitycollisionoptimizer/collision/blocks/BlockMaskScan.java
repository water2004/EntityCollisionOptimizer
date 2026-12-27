package org.edtp.entitycollisionoptimizer.collision.blocks;

import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.Arrays;

/** One cursor per active scan. Shape callbacks may start another scan on the same thread. */
final class BlockMaskScan implements AutoCloseable {
    private static final ThreadLocal<ArrayDeque<BlockMaskScan>> POOL = ThreadLocal.withInitial(ArrayDeque::new);

    private CollisionRows[] rows = new CollisionRows[0];
    private LevelChunkSection[] sections = new LevelChunkSection[0];
    private int sectionCount, sectionWidth, sectionHeight;
    private int minX, minY, minZ, maxX, maxY, maxZ;
    private long[] xMasks = new long[0];
    private int nextColumn;
    private int rowStartX, rowIndex, planeShift;
    private long remainingMask;
    private CollisionRows sectionRows;
    private LevelChunkSection section;
    // Current candidate in world coordinates.
    int x, y, z;

    private BlockMaskScan() {}

    static BlockMaskScan acquire() {
        BlockMaskScan cursor = POOL.get().pollFirst();
        return cursor != null ? cursor : new BlockMaskScan();
    }

    BlockState blockState() {
        return section.getBlockState(x & 15, y & 15, z & 15);
    }

    private int sectionLayer(int sectionZ) {
        return (sectionZ - (minZ >> 4)) * sectionHeight;
    }

    private int firstColumn(int layer, int sectionY) {
        return (layer + sectionY - (minY >> 4)) * sectionWidth;
    }

    private void ensureCapacity(int count) {
        if (count <= sections.length) return;
        int capacity = Math.max(count, sections.length + (sections.length >> 1) + 8);
        rows = new CollisionRows[capacity];
        sections = new LevelChunkSection[capacity];
    }

    private void prepareColumns() {
        if (xMasks.length < sectionWidth) xMasks = new long[sectionWidth];
        for (int column = 0; column < sectionWidth; column++) {
            int left = column == 0 ? minX & 15 : 0;
            int right = column == sectionWidth - 1 ? maxX & 15 : 15;
            int range = (0xffff << left) & (0xffff >>> (15 - right));
            int boundary = (column == 0 ? 1 << left : 0) | (column == sectionWidth - 1 ? 1 << right : 0);
            // X boundaries use the next 16-bit plane. The unused fourth plane excludes corners.
            xMasks[column] = (range & ~boundary) | ((long) boundary << 16);
        }
    }

    void prepare(Level level, AABB box) {
        minX = Mth.floor(box.minX - 1e-7) - 1;
        minY = Mth.floor(box.minY - 1e-7) - 1;
        minZ = Mth.floor(box.minZ - 1e-7) - 1;
        maxX = Mth.floor(box.maxX + 1e-7) + 1;
        maxY = Mth.floor(box.maxY + 1e-7) + 1;
        maxZ = Mth.floor(box.maxZ + 1e-7) + 1;
        sectionWidth = (maxX >> 4) - (minX >> 4) + 1;
        sectionHeight = (maxY >> 4) - (minY >> 4) + 1;
        nextColumn = 0;
        y = minY;
        z = minZ;
        remainingMask = 0;
        int sectionDepth = (maxZ >> 4) - (minZ >> 4) + 1;
        int count = Math.multiplyExact(Math.multiplyExact(sectionWidth, sectionHeight), sectionDepth);
        ensureCapacity(count);
        prepareColumns();
        sectionCount = count;
        // Resolve all chunks before the first shape callback. Row masks remain live during traversal.
        for (int sectionZ = minZ >> 4; sectionZ <= maxZ >> 4; sectionZ++) {
            int layer = sectionLayer(sectionZ);
            for (int sectionX = minX >> 4; sectionX <= maxX >> 4; sectionX++) {
                ChunkAccess chunk = (ChunkAccess) level.getChunkForCollisions(sectionX, sectionZ);
                if (chunk == null) continue;
                for (int sectionY = minY >> 4; sectionY <= maxY >> 4; sectionY++) {
                    int chunkIndex = chunk.getSectionIndex(sectionY << 4);
                    if (chunkIndex < 0 || chunkIndex >= chunk.getSections().length) continue;
                    LevelChunkSection section = chunk.getSections()[chunkIndex];
                    if (section == null) continue;
                    int index = firstColumn(layer, sectionY) + sectionX - (minX >> 4);
                    sections[index] = section;
                    rows[index] = ((CollisionBlockMask) section.getStates()).eco$collisionRows(
                        Math.max(minY, sectionY << 4) & 15, Math.min(maxY, (sectionY << 4) + 15) & 15,
                        Math.max(minZ, sectionZ << 4) & 15, Math.min(maxZ, (sectionZ << 4) + 15) & 15);
                }
            }
        }
    }

    private boolean select(long matches) {
        int bits = (int) matches | (int) (matches >>> 16);
        int bit = Integer.numberOfTrailingZeros(bits & 0xffff);
        x = rowStartX + bit;
        // Keep all later positions eligible, even if they were empty before the callback.
        long visited = (1L << (bit + 1)) - 1;
        remainingMask &= ~(visited | (visited << 16));
        return true;
    }

    boolean next() {
        if (remainingMask != 0) {
            long matches = (sectionRows.masks(rowIndex) >>> planeShift) & remainingMask;
            if (matches != 0) return select(matches);
        }
        return findNextRow();
    }

    private boolean findNextRow() {
        int column = nextColumn;
        int startY = y;
        if (column == sectionWidth) {
            column = 0;
            startY++;
        }
        for (int scanZ = z; scanZ <= maxZ; scanZ++) {
            int layer = sectionLayer(scanZ >> 4);
            int zEdge = scanZ == minZ || scanZ == maxZ ? 1 : 0;
            for (int scanY = startY; scanY <= maxY; scanY++) {
                int first = firstColumn(layer, scanY >> 4);
                int row = (scanY & 15) << 4 | (scanZ & 15);
                int shift = 16 * (zEdge + (scanY == minY || scanY == maxY ? 1 : 0));
                for (; column < sectionWidth; column++) {
                    int index = first + column;
                    CollisionRows source = rows[index];
                    if (source == null) continue;
                    long mask = xMasks[column];
                    long matches = (source.masks(row) >>> shift) & mask;
                    if (matches == 0) continue;

                    // Publish progress only when handing a candidate to the caller.
                    section = sections[index];
                    sectionRows = source;
                    rowIndex = row;
                    planeShift = shift;
                    nextColumn = column + 1;
                    rowStartX = (minX & ~15) + (column << 4);
                    remainingMask = mask;
                    y = scanY;
                    z = scanZ;
                    return select(matches);
                }
                column = 0;
            }
            startY = minY;
        }
        remainingMask = 0;
        z = maxZ + 1;
        return false;
    }

    @Override
    public void close() {
        // The next scan skips absent chunks and assumes their slots are empty.
        Arrays.fill(sections, 0, sectionCount, null);
        Arrays.fill(rows, 0, sectionCount, null);
        sectionCount = 0;
        sectionRows = null;
        section = null;
        POOL.get().addFirst(this);
    }
}
