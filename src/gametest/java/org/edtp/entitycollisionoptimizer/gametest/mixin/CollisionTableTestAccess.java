package org.edtp.entitycollisionoptimizer.gametest.mixin;

import org.edtp.entitycollisionoptimizer.collision.entity.CollisionStateTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CollisionStateTable.class, remap = false)
public interface CollisionTableTestAccess {
    @Accessor("borrowers") int eco$borrowers();
}
