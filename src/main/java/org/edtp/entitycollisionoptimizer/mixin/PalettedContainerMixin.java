package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.edtp.entitycollisionoptimizer.collision.blocks.CollisionBlockMask;
import org.edtp.entitycollisionoptimizer.collision.blocks.CollisionRows;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Attached to the palette itself, so direct palette writes also update the index. */
@Mixin(PalettedContainer.class)
public abstract class PalettedContainerMixin<T> implements CollisionBlockMask {
    @Shadow public abstract T get(int x, int y, int z);
    @Unique private volatile CollisionRows eco$collisionRows;

    @Unique
    private void eco$decodeRow(CollisionRows rows, int y, int z, int row) {
        long bits = 0;
        // A cold query reads only the requested 16-block row, not all 4,096 section blocks.
        for (int x = 0; x < 16; x++) bits |= eco$flags((BlockState) get(x, y, z)) << x;
        rows.initialize(row, bits);
    }

    @Override
    public CollisionRows eco$collisionRows(int minY, int maxY, int minZ, int maxZ) {
        CollisionRows rows = eco$collisionRows;
        if (rows != null && rows.knownRectangle(minY, maxY, minZ, maxZ)) return rows;
        // Warm scans never take this monitor. Cold decoding and direct palette-write
        // hooks share it so publishing one row cannot lose another reader's cache.
        synchronized (this) {
            rows = eco$collisionRows;
            if (rows == null) eco$collisionRows = rows = new CollisionRows();
            for (int y = minY; y <= maxY; y++) for (int z = minZ; z <= maxZ; z++) {
                int row = (y << 4) | z;
                if (!rows.known(row)) eco$decodeRow(rows, y, z, row);
            }
            return rows;
        }
    }

    @Inject(method = "set(ILjava/lang/Object;)V", at = @At("RETURN"))
    private void eco$afterSet(int index, T value, CallbackInfo ci) {
        eco$updateBit(index);
    }

    @Inject(method = "getAndSet(ILjava/lang/Object;)Ljava/lang/Object;", at = @At("RETURN"))
    private void eco$afterGetAndSet(int index, T value, CallbackInfoReturnable<T> cir) {
        eco$updateBit(index);
    }

    @Unique
    private void eco$updateBit(int index) {
        if (eco$collisionRows == null) return;
        synchronized (this) {
            CollisionRows rows = eco$collisionRows;
            if (rows == null || !rows.known(index >>> 4)) return;
            // A different writer may already have replaced the callback's value while
            // this hook waited. Publish the palette's current cell, never that old argument.
            BlockState current = (BlockState) get(index & 15, index >>> 8, (index >>> 4) & 15);
            rows.updateKnownRow(index, eco$flags(current));
        }
    }

    @Unique
    private static long eco$flags(BlockState state) {
        if (state.isAir()) return 0;
        // These are state-only vanilla halo predicates, not context-dependent collision shapes.
        return 1L | (state.hasLargeCollisionShape() ? 1L << 16 : 0) | (state.is(Blocks.MOVING_PISTON) ? 1L << 32 : 0);
    }

    // Discard pre-read rows and any rows decoded while the palette was being replaced.
    @Inject(method = "read", at = {@At("HEAD"), @At("RETURN")})
    private void eco$discardCollisionRows(CallbackInfo ci) {
        synchronized (this) {
            eco$collisionRows = null;
        }
    }
}
