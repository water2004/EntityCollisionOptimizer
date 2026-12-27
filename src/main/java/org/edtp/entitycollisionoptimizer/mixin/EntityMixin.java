package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.edtp.entitycollisionoptimizer.collision.CollisionBodyAccess;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.edtp.entitycollisionoptimizer.collision.entity.IndexedEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicLongFieldUpdater;

@Mixin(Entity.class)
public abstract class EntityMixin implements CollisionCacheState {
    @Unique private static final int eco$FALL_FLYING = 7;

    @Unique private volatile long eco$collisionRevision;

    @Unique
    private static final AtomicLongFieldUpdater<Entity> eco$REVISION = AtomicLongFieldUpdater.newUpdater(
            Entity.class, "eco$collisionRevision");

    @Unique private volatile IndexedEntity eco$indexEntry;

    @Override
    public IndexedEntity eco$indexEntry() { return eco$indexEntry; }

    @Override
    public void eco$setIndexEntry(IndexedEntity entry) { eco$indexEntry = entry; }

    @Override
    public long eco$collisionRevision() {
        return eco$collisionRevision;
    }

    @Unique
    private void eco$expirePushability() {
        eco$REVISION.incrementAndGet((Entity) (Object) this);
        ((CollisionBodyAccess) this).eco$invalidatePushState();
    }

    @Override
    public void eco$invalidateCollisionCache() {
        eco$expirePushability();
        IndexedEntity entry = eco$indexEntry;
        if (entry != null) entry.invalidatePushState();
    }

    @Inject(method = "setBoundingBox", at = @At("RETURN"))
    private void eco$onSetBoundingBox(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        eco$expirePushability();
        // Chunk workers construct untracked entities while the level may be waiting for that chunk.
        IndexedEntity entry = eco$indexEntry;
        if (entry != null) entry.updateBounds(self.getBoundingBox());
    }

    @Inject(method = "setRemoved", at = @At("RETURN"))
    private void eco$onSetRemoved(CallbackInfo ci) {
        eco$invalidateCollisionCache();
        Entity self = (Entity) (Object) this;
        if (self.level() instanceof ServerLevel level) {
            CollisionAccess.of(level).removeEntity(self);
        }
    }

    @Inject(method = {"baseTick", "setPosRaw"}, at = @At(value = "FIELD",
            target = "Lnet/minecraft/world/entity/Entity;inBlockState:"
                + "Lnet/minecraft/world/level/block/state/BlockState;",
            opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER))
    private void eco$onInBlockStateExpired(CallbackInfo ci) {
        // Raw movement can expire the in-block state without changing the bounding box.
        eco$invalidateCollisionCache();
    }

    @Inject(method = {"unsetRemoved", "setPose"}, at = @At("RETURN"))
    private void eco$onCollisionStateChanged(CallbackInfo ci) {
        eco$invalidateCollisionCache();
    }

    @Inject(method = "setSharedFlag", at = @At("RETURN"))
    private void eco$onSharedFlagChanged(int flag, boolean value, CallbackInfo ci) {
        if (flag == eco$FALL_FLYING) eco$invalidateCollisionCache();
    }

    @Inject(method = {"addPassenger", "removePassenger"}, at = @At("RETURN"))
    private void eco$passengersChanged(Entity passenger, CallbackInfo ci) {
        eco$invalidateCollisionCache();
        ((CollisionCacheState) passenger).eco$invalidateCollisionCache();
        // Moving a branch changes the root of every rider below it, even when their seats stay put.
        if (!passenger.getPassengers().isEmpty()) {
            for (Entity rider : passenger.getIndirectPassengers()) {
                ((CollisionCacheState) rider).eco$invalidateCollisionCache();
            }
        }
    }
}
