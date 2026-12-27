package org.edtp.entitycollisionoptimizer.gametest.mixin;

import org.edtp.entitycollisionoptimizer.collision.entity.PushBatch;
import org.edtp.entitycollisionoptimizer.collision.entity.PushQueryObservation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = PushBatch.class, remap = false)
abstract class PushRunObservationMixin {
    @Inject(method = "applyPushRun", at = @At("HEAD"))
    private void eco$onRun(CallbackInfo ci) {
        PushQueryObservation.onRun((PushBatch) (Object) this);
    }
}
