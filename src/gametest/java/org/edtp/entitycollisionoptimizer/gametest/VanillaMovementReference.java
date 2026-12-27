package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.edtp.entitycollisionoptimizer.gametest.mixin.EntityCollisionInvoker;

import java.util.List;

/** Reference assembly using Minecraft's section traversal, collider collection and clipping. */
public final class VanillaMovementReference {
    public static Vec3 collide(Entity entity, Vec3 requested) {
        AABB bounds = entity.getBoundingBox();
        AABB scan = bounds.expandTowards(requested);
        List<VoxelShape> entities = entity.level().getEntityCollisions(entity,
            scan.expandTowards(0, entity.maxUpStep(), 0));
        Vec3 clipped = requested.lengthSqr() == 0.0 ? requested
            : collideBox(entity, requested, bounds, entity.level(), entities);
        boolean landed = requested.y != clipped.y && requested.y < 0.0;
        if (entity.maxUpStep() > 0.0F && (landed || entity.onGround())
                && (requested.x != clipped.x || requested.z != clipped.z)) {
            AABB base = landed ? bounds.move(0.0, clipped.y, 0.0) : bounds;
            AABB stepScan = base.expandTowards(requested.x, entity.maxUpStep(), requested.z);
            if (!landed) stepScan = stepScan.expandTowards(0.0, -1.0E-5F, 0.0);
            List<VoxelShape> shapes = EntityCollisionInvoker.eco$colliders(entity, entity.level(), entities, stepScan);
            float[] heights = EntityCollisionInvoker.eco$stepHeights(
                    base, shapes, entity.maxUpStep(), (float) clipped.y);
            for (float height : heights) {
                Vec3 stepped = EntityCollisionInvoker.eco$collideWithShapes(
                        new Vec3(requested.x, height, requested.z), base, shapes);
                if (stepped.horizontalDistanceSqr() > clipped.horizontalDistanceSqr()) {
                    return stepped.subtract(0.0, bounds.minY - base.minY, 0.0);
                }
            }
        }
        return clipped;
    }

    public static Vec3 collideBox(Entity source, Vec3 movement, AABB box, Level level,
        List<VoxelShape> entities) {
        var shapes = EntityCollisionInvoker.eco$colliders(source, level, entities, box.expandTowards(movement));
        return EntityCollisionInvoker.eco$collideWithShapes(movement, box, shapes);
    }

    public static Vec3 collideBox(CollisionContext source, Vec3 movement, AABB box, Level level,
        List<VoxelShape> entities) {
        var shapes = EntityCollisionInvoker.eco$colliders(source, level, entities, box.expandTowards(movement));
        return EntityCollisionInvoker.eco$collideWithShapes(movement, box, shapes);
    }

    private VanillaMovementReference() {}
}
