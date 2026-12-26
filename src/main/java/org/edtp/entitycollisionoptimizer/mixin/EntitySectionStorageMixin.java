package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryPlan;
import org.edtp.entitycollisionoptimizer.collision.entity.LevelCollisions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Unbound storage (including client levels) keeps its original traversal. */
@Mixin(EntitySectionStorage.class)
public abstract class EntitySectionStorageMixin implements CollisionAccess.Storage {
    @Unique private LevelCollisions eco$collisions;

    @Override
    public void eco$bindCollisions(LevelCollisions collisions) {
        eco$collisions = collisions;
    }

    @SuppressWarnings("unchecked")
    @Inject(
        method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;"
            + "Lnet/minecraft/util/AbortableIterationConsumer;)V",
        at = @At("HEAD"), cancellable = true
    )
    private <T extends Entity> void eco$typedGetEntities(EntityTypeTest<Entity, T> type, AABB box,
        AbortableIterationConsumer<T> consumer, CallbackInfo ci) {
        if (eco$collisions == null) return;
        var storage = (EntitySectionStorage<Entity>) (Object) this;
        EntityQueryPlan plan = EntityQueryPlan.typed(storage, type, box);
        if (plan == EntityQueryPlan.VANILLA) return;
        if (plan == EntityQueryPlan.INDEX) eco$collisions.getEntities(type, box, consumer);
        ci.cancel();
    }

    @Inject(
        method = "getEntities(Lnet/minecraft/world/phys/AABB;"
            + "Lnet/minecraft/util/AbortableIterationConsumer;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    @SuppressWarnings("unchecked")
    private void eco$getEntitiesAll(AABB box, AbortableIterationConsumer<Entity> consumer, CallbackInfo ci) {
        if (eco$collisions == null) return;
        if (!EntityQueryPlan.preferIndex((EntitySectionStorage<Entity>) (Object) this, box)) return;
        eco$collisions.getEntities(box, consumer);
        ci.cancel();
    }
}
