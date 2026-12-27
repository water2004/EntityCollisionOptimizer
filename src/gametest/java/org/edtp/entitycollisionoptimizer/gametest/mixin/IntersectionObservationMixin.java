package org.edtp.entitycollisionoptimizer.gametest.mixin;

import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryProbe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "org.edtp.entitycollisionoptimizer.collision.entity.SectionMembers", remap = false)
abstract class IntersectionObservationMixin {
    @Inject(method = "intersects", at = @At("RETURN"))
    private void eco$intersected(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) EntityQueryProbe.onIntersection();
    }
}
