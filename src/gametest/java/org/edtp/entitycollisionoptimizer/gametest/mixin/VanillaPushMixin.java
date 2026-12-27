package org.edtp.entitycollisionoptimizer.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.LivingEntity;
import org.edtp.entitycollisionoptimizer.gametest.VanillaReference;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(LivingEntity.class)
abstract class VanillaPushMixin {
    // Apply after ECO's wrapper so a reference run bypasses the entire batch path.
    @WrapMethod(method = "pushEntities", order = 1100)
    private void eco$referencePush(Operation<Void> original) {
        if (VanillaReference.active()) VanillaReference.pushLivingEntity((LivingEntity) (Object) this);
        else original.call();
    }
}
