package org.edtp.entitycollisionoptimizer.gametest.mixin;

import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryProbe;
import org.edtp.entitycollisionoptimizer.collision.entity.PushQueryObservation;
import org.edtp.entitycollisionoptimizer.gametest.VanillaReference;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "org.edtp.entitycollisionoptimizer.collision.entity.SpatialIndex", remap = false)
abstract class IndexQueryObservationMixin {
    @Inject(method = "queryEntities", at = @At("RETURN"))
    private void eco$entities(CallbackInfoReturnable<?> cir) {
        EntityQueryProbe.observe(cir.getReturnValue());
    }

    @Inject(method = "queryPushable", at = @At("HEAD"))
    private void eco$pushable(CallbackInfoReturnable<?> cir) {
        VanillaReference.assertOutsideReference("push query");
        PushQueryObservation.observe();
    }
}
