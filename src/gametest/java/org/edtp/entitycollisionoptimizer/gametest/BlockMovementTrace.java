package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

final class BlockMovementTrace {
    static void verify(GameTestHelper helper) {
        helper.setBlock(new BlockPos(4, 1, 3), Blocks.STONE_SLAB);
        List<InteractionScene.State> expected = VanillaReference.call(() -> run(helper));
        List<InteractionScene.State> actual = run(helper);
        for (int i = 0; i < expected.size(); i++) {
            actual.get(i).compare(helper, expected.get(i), "movement tick=" + i);
        }
    }

    private static List<InteractionScene.State> run(GameTestHelper helper) {
        var entity = CollisionTestSupport.spawnZombie(helper, new Vec3(3.5, 1, 3.5));
        List<InteractionScene.State> result = new ArrayList<>();
        try {
            entity.setOnGround(true);
            for (int tick = 0; tick < 32; tick++) {
                Vec3 movement = new Vec3(tick < 16 ? 0.08 : -0.08, -0.12, (tick & 1) == 0 ? 0.02 : -0.02);
                entity.setDeltaMovement(movement);
                entity.move(MoverType.SELF, movement);
                result.add(InteractionScene.State.of(entity));
            }
        } finally {
            entity.discard();
        }
        return result;
    }
}
