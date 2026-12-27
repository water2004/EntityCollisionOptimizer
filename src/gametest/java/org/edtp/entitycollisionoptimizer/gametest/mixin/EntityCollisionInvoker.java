package org.edtp.entitycollisionoptimizer.gametest.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Only invoke helpers whose method bodies ECO leaves untouched. */
@Mixin(Entity.class)
public interface EntityCollisionInvoker {
    @Invoker("collideWithShapes")
    static Vec3 eco$collideWithShapes(Vec3 movement, AABB box, List<VoxelShape> shapes) {
        throw new AssertionError("Mixin invoker was not applied");
    }

    @Invoker("collectCandidateStepUpHeights")
    static float[] eco$stepHeights(AABB box, List<VoxelShape> shapes, float maxStep, float clippedY) {
        throw new AssertionError("Mixin invoker was not applied");
    }

    @Invoker("collectCollidersIgnoringWorldBorder")
    static List<VoxelShape> eco$colliders(Entity source, Level level, List<VoxelShape> entities, AABB scan) {
        throw new AssertionError("Mixin invoker was not applied");
    }

    @Invoker("collectCollidersIgnoringWorldBorder")
    static List<VoxelShape> eco$colliders(CollisionContext source, Level level, List<VoxelShape> entities, AABB scan) {
        throw new AssertionError("Mixin invoker was not applied");
    }
}
