package org.edtp.entitycollisionoptimizer.gametest.mixin;

import org.edtp.entitycollisionoptimizer.collision.entity.CollisionStateTable;
import org.edtp.entitycollisionoptimizer.collision.entity.LevelCollisions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = LevelCollisions.class, remap = false)
public interface LevelCollisionTestAccess {
    @Accessor("bodies") CollisionStateTable eco$bodies();
}
