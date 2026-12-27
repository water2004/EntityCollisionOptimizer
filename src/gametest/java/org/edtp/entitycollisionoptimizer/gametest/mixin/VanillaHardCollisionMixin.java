package org.edtp.entitycollisionoptimizer.gametest.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.CommonLevelAccessor;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.edtp.entitycollisionoptimizer.gametest.VanillaReference;
import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

@Mixin(CommonLevelAccessor.class)
public interface VanillaHardCollisionMixin extends EntityGetter {
    @WrapMethod(method = "getEntityCollisions")
    private List<VoxelShape> eco$referenceShapes(Entity source, AABB box, Operation<List<VoxelShape>> original) {
        // CommonLevelAccessor normally delegates to this default method.
        return VanillaReference.active() ? EntityGetter.super.getEntityCollisions(source, box)
                : original.call(source, box);
    }
}
