package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.collision.entity.PushQueryObservation;

import static org.edtp.entitycollisionoptimizer.gametest.CollisionTestSupport.*;

/** Exercises observations between pushing and the first subsequent velocity read. */
final class CollisionImpulseParity {
    static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        int cramming = level.getGameRules().get(GameRules.MAX_ENTITY_CRAMMING);
        try {
            level.getGameRules().set(GameRules.MAX_ENTITY_CRAMMING, 0, level.getServer());
            for (int scenario : new int[]{0, 1, 2, 3, 4}) {
                Outcome expected = VanillaReference.call(() -> run(helper, scenario));
                Outcome actual = run(helper, scenario);
                assertVectorEqual(helper, actual.source, expected.source, "impulse observation source " + scenario);
                assertVectorEqual(helper, actual.target, expected.target, "impulse observation target " + scenario);
                helper.assertValueEqual(actual.sync, expected.sync, "immediate sync flag " + scenario);
                helper.assertValueEqual(actual.health, expected.health, "impulse observation health " + scenario);
            }
        } finally {
            level.getGameRules().set(GameRules.MAX_ENTITY_CRAMMING, cramming, level.getServer());
        }
    }

    private static Outcome run(GameTestHelper helper, int scenario) {
        var level = helper.getLevel();
        Zombie source = spawnZombie(helper, new Vec3(1.5, 1, 18.5));
        Zombie target = spawnZombie(helper, new Vec3(1.7, 1, 18.6));
        try {
            source.setDeltaMovement(new Vec3(0.125, 0.25, -0.375));
            target.setDeltaMovement(Vec3.ZERO);
            source.needsSync = target.needsSync = false;
            if (scenario == 4) {
                level.getGameRules().set(GameRules.MAX_ENTITY_CRAMMING, 1, level.getServer());
                source.setPermanentlyInvulnerable(false);
                source.setHealth(1.0F);
                source.getRandom().setSeed(seedWhoseNextIntSucceeds(source, 4));
            }
            PushQueryObservation.checkBatch(helper, source, batch -> {
                helper.assertValueEqual(batch.size(), 1, "one impulse target");
                helper.assertTrue(batch.target(0) == target && batch.usesBatchPush(0),
                        "ordinary zombie pair must use batched impulse calculation");
            });
            boolean immediateSync = target.needsSync;
            switch (scenario) {
                case 0 -> target.setDeltaMovement(new Vec3(0.75, 0.5, -0.25));
                case 1 -> target.setDeltaMovement(0.75, 0.5, -0.25);
                case 2 -> target.setDeltaMovement(new Vec3(Double.NaN, 0, 0));
                case 3 -> target.push(0.5, 0.25, -0.125);
                case 4 -> helper.assertTrue(!source.isAlive(), "cramming must kill source before pushing");
                default -> throw new AssertionError(scenario);
            }
            return new Outcome(source.getDeltaMovement(), target.getDeltaMovement(), immediateSync, source.getHealth());
        } finally {
            source.discard();
            target.discard();
            level.getGameRules().set(GameRules.MAX_ENTITY_CRAMMING, 0, level.getServer());
        }
    }

    private record Outcome(Vec3 source, Vec3 target, boolean sync, float health) {}
}
