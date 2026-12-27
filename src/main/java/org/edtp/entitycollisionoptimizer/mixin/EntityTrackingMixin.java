package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Track query visibility, including accessible non-ticking chunks; not just entity ticking. */
@Mixin(targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks")
public abstract class EntityTrackingMixin {
    @Shadow @Final private ServerLevel this$0;

    @Inject(method = "onTrackingStart(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void eco$onTrackingStart(Entity entity, CallbackInfo ci) {
        CollisionAccess.of(this$0).addEntity(entity);
    }

    @Inject(method = "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V", at = @At("RETURN"))
    private void eco$onTrackingEnd(Entity entity, CallbackInfo ci) {
        CollisionAccess.of(this$0).removeEntity(entity);
    }

    @Inject(method = "onSectionChange(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"))
    private void eco$onSectionChange(Entity entity, CallbackInfo ci) {
        CollisionAccess.of(this$0).updateSection(entity);
    }

    @Inject(method = {"onTickingStart(Lnet/minecraft/world/entity/Entity;)V",
            "onTickingEnd(Lnet/minecraft/world/entity/Entity;)V"}, at = @At("RETURN"))
    private void eco$tickingChanged(Entity entity, CallbackInfo ci) {
        // Since 26.3, living-entity pushability depends on entity ticking, even without movement.
        ((CollisionCacheState) entity).eco$invalidateCollisionCache();
    }
}
