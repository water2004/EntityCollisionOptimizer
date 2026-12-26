package org.edtp.entitycollisionoptimizer.gametest.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.edtp.entitycollisionoptimizer.collision.entity.LevelCollisions;
import org.edtp.entitycollisionoptimizer.gametest.MovementShortCircuitChecks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Unit-test observer only; not loaded in benchmarks or the released mod. */
@Mixin(value = LevelCollisions.class, remap = false)
public abstract class HardQueryObservationMixin {
    @Inject(method = "hardCollisionEntities", at = @At("HEAD"))
    private void eco$observeQuery(Entity source, AABB scan, CallbackInfoReturnable<Entity[]> cir) {
        MovementShortCircuitChecks.queried(source);
    }
}
