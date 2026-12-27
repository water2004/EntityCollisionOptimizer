package org.edtp.entitycollisionoptimizer.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryProbe;
import org.edtp.entitycollisionoptimizer.collision.entity.LevelCollisions;
import org.edtp.entitycollisionoptimizer.gametest.MovementShortCircuitChecks;
import org.edtp.entitycollisionoptimizer.gametest.VanillaReference;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = LevelCollisions.class, remap = false)
abstract class EntityQueryObservationMixin {
    @WrapMethod(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;"
            + "Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)V")
    private <T extends Entity> void eco$observe(EntityTypeTest<Entity, T> type, AABB box,
            AbortableIterationConsumer<? super T> consumer, Operation<Void> original) {
        VanillaReference.assertOutsideReference("entity query");
        EntityQueryProbe.<T>observe(consumer, visitor -> original.call(type, box, visitor));
    }

    @Inject(method = "hardCollisionEntities", at = @At("HEAD"))
    private void eco$observeHardQuery(Entity source, AABB scan, CallbackInfoReturnable<Entity[]> cir) {
        VanillaReference.assertOutsideReference("hard collision query");
        MovementShortCircuitChecks.queried(source);
    }
}
