package org.edtp.entitycollisionoptimizer.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public final class MixedCollisionBenchmark {
    @GameTest(maxTicks = CollisionBenchmarkRunner.SUITE_MAX_TICKS, padding = 16)
    public void denseHardAndSoftEntities(GameTestHelper helper) {
        CollisionBenchmarkRunner.run(helper, new MixedCollisionChamber(helper));
    }
}
