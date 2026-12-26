package org.edtp.entitycollisionoptimizer.collision.blocks;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/** Preserves vanilla's z/y/x traversal, halo tests, shape context and collider order. */
public final class BlockCollisionQuery {
    private BlockCollisionQuery() {}

    /** Probe the supporting block without loading a missing chunk. */
    static VoxelShape support(Entity entity, AABB bounds, AABB scan, double requestedY) {
        Level level = entity.level();
        BlockPos pos = entity.mainSupportingBlockPos.orElseGet(() -> BlockPos.containing(
            bounds.minX + (bounds.maxX - bounds.minX) / 2, bounds.minY,
            bounds.minZ + (bounds.maxZ - bounds.minZ) / 2));
        if (level.isOutsideBuildHeight(pos.getY())) return null;
        var chunk = level.getChunk(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL, false);
        if (chunk == null) return null;
        VoxelShape shape = CollisionContext.of(entity).getCollisionShape(chunk.getBlockState(pos), level, pos);
        if (shape.isEmpty()) return null;
        VoxelShape moved = shape.move(pos.getX(), pos.getY(), pos.getZ());
        // Sub-epsilon falls may stop only on a shape that actually intersects the scan.
        if (requestedY > -1e-7 && !Shapes.joinIsNotEmpty(moved, Shapes.create(scan), BooleanOp.AND)) return null;
        return moved;
    }

    public static boolean intersects(Level level, CollisionContext context, AABB box) {
        return scan(level, context, box, null);
    }

    public static void collect(Level level, CollisionContext context, Entity entity,
        AABB box, List<VoxelShape> entityShapes, MovementColliders result) {
        for (VoxelShape shape : entityShapes) result.add(shape);
        collectWorld(level, context, entity, box, result);
    }

    public static void collect(Level level, CollisionContext context, Entity entity,
        AABB box, Entity[] hardEntities, MovementColliders result) {
        for (Entity target : hardEntities) result.addBounds(target.getBoundingBox());
        collectWorld(level, context, entity, box, result);
    }

    private static void collectWorld(Level level, CollisionContext context, Entity entity,
        AABB box, MovementColliders result) {
        var border = level.getWorldBorder();
        if (entity != null && border.isInsideCloseToBorder(entity, box)) result.add(border.getCollisionShape());
        scan(level, context, box, result);
    }

    // With no output buffer the first hit completes the query. Movement consumes every hit in order.
    private static boolean scan(Level level, CollisionContext context, AABB box, MovementColliders output) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        VoxelShape boxShape = null;
        try (BlockMaskScan cursor = BlockMaskScan.acquire()) {
            cursor.prepare(level, box);
            while (cursor.next()) {
                int x = cursor.x, y = cursor.y, z = cursor.z;
                VoxelShape shape = context.getCollisionShape(cursor.blockState(), level, pos.set(x, y, z));
                if (shape == Shapes.block()) {
                    if (!box.intersects(x, y, z, x + 1.0, y + 1.0, z + 1.0)) continue;
                    if (output == null) return true;
                    output.addBlock(x, y, z);
                    continue;
                }
                // Movement checks the translated shape. First-hit queries skip empty shapes before translating.
                if (output == null && shape.isEmpty()) continue;
                VoxelShape moved = shape.move(x, y, z);
                if (output != null && moved.isEmpty()) continue;
                if (boxShape == null) boxShape = Shapes.create(box);
                if (!Shapes.joinIsNotEmpty(moved, boxShape, BooleanOp.AND)) continue;
                if (output == null) return true;
                output.add(moved);
            }
        }
        return false;
    }
}
