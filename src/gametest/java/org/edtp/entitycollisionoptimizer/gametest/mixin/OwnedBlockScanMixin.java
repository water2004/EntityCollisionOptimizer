package org.edtp.entitycollisionoptimizer.gametest.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.edtp.entitycollisionoptimizer.gametest.MovementScanDiagnostics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "org.edtp.entitycollisionoptimizer.collision.blocks.BlockMaskScan", remap = false)
public abstract class OwnedBlockScanMixin {
    @Shadow int x, y, z;
    @Shadow private int minX, minY, minZ, maxX, maxY, maxZ;
    @Unique private MovementScanDiagnostics.Probe eco$probe;
    @Unique private boolean eco$step;

    @Inject(method = "prepare", at = @At("RETURN"))
    private void eco$scan(Level level, AABB box, CallbackInfo ci) {
        eco$probe = MovementScanDiagnostics.current();
        if (eco$probe == null) return;
        eco$step = eco$probe.step;
        eco$probe.scan(box, eco$step, true);
    }

    @Inject(method = "blockState", at = @At("RETURN"))
    private void eco$read(CallbackInfoReturnable<BlockState> cir) {
        if (eco$probe == null) return;
        BlockState state = cir.getReturnValue();
        eco$probe.read(BlockPos.asLong(x, y, z), eco$step, state.isAir());
        int edges = (x == minX || x == maxX ? 1 : 0) + (y == minY || y == maxY ? 1 : 0)
            + (z == minZ || z == maxZ ? 1 : 0);
        if ((edges == 1 && !state.hasLargeCollisionShape()) || (edges == 2 && !state.is(Blocks.MOVING_PISTON))) {
            eco$probe.rejectedByHalo(eco$step);
        }
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void eco$clearProbe(CallbackInfo ci) {
        eco$probe = null;
    }
}
