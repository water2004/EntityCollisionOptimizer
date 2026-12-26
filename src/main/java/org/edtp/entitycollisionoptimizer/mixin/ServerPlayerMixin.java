package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Inject(method = "setGameMode", at = @At("RETURN"))
    private void eco$onSetGameMode(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            ((CollisionCacheState) this).eco$invalidateCollisionCache();
        }
    }
}
