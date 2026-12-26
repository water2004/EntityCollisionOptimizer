package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.world.entity.monster.creaking.Creaking;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The creaking's AI changes canMove() during its step, which also changes pushability. */
@Mixin(Creaking.class)
public abstract class CreakingMixin {
    @Inject(method = "aiStep", at = @At("RETURN"))
    private void eco$afterCanMoveUpdate(CallbackInfo ci) {
        ((CollisionCacheState) this).eco$invalidateCollisionCache();
    }
}
