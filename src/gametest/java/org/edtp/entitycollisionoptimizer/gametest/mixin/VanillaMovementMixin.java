package org.edtp.entitycollisionoptimizer.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.edtp.entitycollisionoptimizer.gametest.VanillaMovementReference;
import org.edtp.entitycollisionoptimizer.gametest.VanillaReference;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

@Mixin(Entity.class)
abstract class VanillaMovementMixin {
    @WrapMethod(method = "collide")
    private Vec3 eco$referenceMove(Vec3 movement, Operation<Vec3> original) {
        if (VanillaReference.active()) {
            return VanillaMovementReference.collide((Entity) (Object) this, movement);
        }
        return original.call(movement);
    }

    @WrapMethod(method = "collideBoundingBox(Lnet/minecraft/world/entity/Entity;"
        + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;"
        + "Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;")
    private static Vec3 eco$referenceEntityBox(Entity source, Vec3 movement, AABB box, Level level,
        List<VoxelShape> entities, Operation<Vec3> original) {
        return VanillaReference.active()
            ? VanillaMovementReference.collideBox(source, movement, box, level, entities)
            : original.call(source, movement, box, level, entities);
    }

    @WrapMethod(method = "collideBoundingBox(Lnet/minecraft/world/phys/shapes/CollisionContext;"
        + "Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;"
        + "Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;")
    private static Vec3 eco$referenceCollisionContextBox(CollisionContext source, Vec3 movement, AABB box, Level level,
        List<VoxelShape> entities, Operation<Vec3> original) {
        return VanillaReference.active()
            ? VanillaMovementReference.collideBox(source, movement, box, level, entities)
            : original.call(source, movement, box, level, entities);
    }
}
