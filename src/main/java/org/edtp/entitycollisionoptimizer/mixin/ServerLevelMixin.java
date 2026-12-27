package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.server.level.ServerLevel;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.edtp.entitycollisionoptimizer.collision.entity.LevelCollisions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin implements CollisionAccess {
    @Unique private final LevelCollisions eco$collisions = new LevelCollisions((ServerLevel) (Object) this);

    @Override
    public LevelCollisions eco$collisions() {
        return eco$collisions;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void eco$bindEntityStorage(CallbackInfo ci) {
        var manager = ((ServerLevelAccessor) this).eco$entityManager();
        var storage = ((PersistentEntitySectionManagerAccessor) manager).eco$sectionStorage();
        CollisionAccess.bind(storage, eco$collisions);
    }
}
