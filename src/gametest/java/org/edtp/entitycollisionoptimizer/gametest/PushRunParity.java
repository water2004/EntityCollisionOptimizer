package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.edtp.entitycollisionoptimizer.EntityCollisionOptimizer;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.edtp.entitycollisionoptimizer.gametest.mixin.EntityVelocityAccessor;

import java.util.ArrayList;
import java.util.List;

/** Compare complete runs AND split-run commit boundaries to actual vanilla Entity.push(Entity). */
final class PushRunParity {
    static void verify(GameTestHelper helper) {
        Vec3[] initial = {new Vec3(0, -0.0, 0), new Vec3(.125, -.0, -.375),
                new Vec3(0x1.0p49, 0, -0x1.0p49), new Vec3(Double.MAX_VALUE, 0, -Double.MAX_VALUE),
                new Vec3(Double.NaN, 0, .125), new Vec3(.125, Double.POSITIVE_INFINITY, .25)};
        int cases = 0;
        for (int targets : new int[]{1, 7, 19}) for (Vec3 velocity : initial) for (int guards = 0; guards < 5; guards++) {
            compare(helper, targets, velocity, guards);
            cases++;
        }
        EntityCollisionOptimizer.LOGGER.info("ECO_PUSH_RUN_PARITY cases={} entity_counts=2,8,20 full_and_split_runs=bitwise result=passed", cases);
    }

    private static void compare(GameTestHelper helper, int count, Vec3 initial, int guards) {
        try (var scene = new InteractionScene(helper)) {
            var source = (Zombie) scene.spawn(EntityTypes.ZOMBIE, new Vec3(4.5, 1, 4.5));
            List<Entity> entities = new ArrayList<>();
            entities.add(source);
            for (int i = 0; i < count; i++) {
                entities.add(scene.spawn(EntityTypes.ZOMBIE,
                        new Vec3(4.5 + (i % 5 - 2) * .06, 1, 4.5 + (i / 5 - 2) * .06)));
            }
            // Snapshot candidates before transitions: execution must read the live guards after collection.
            var targets = VanillaReference.pushableEntities(source);
            try (var batch = CollisionAccess.of(source).collectPushable(source, null, Team.CollisionRule.ALWAYS)) {
                helper.assertValueEqual(targets.size(), count, "batch run fixture candidates");
                CollisionContractParity.assertOrder(helper, batch, targets, "push run");
                for (int i = 0; i < count; i++) {
                    helper.assertTrue(batch.usesBatchPush(i), "run fixture must actually use batch execution");
                    if (guards == 1 && i % 3 == 0) targets.get(i).noPhysics = true;
                    if (guards == 2 && i % 3 == 0) {
                        var target = (Zombie) targets.get(i);
                        target.setSleepingPos(target.blockPosition());
                    }
                }
                if (guards == 3) source.setHealth(0);
                if (guards == 4) source.noPhysics = true;
                int split = Math.max(1, count / 2);
                reset(entities, initial);
                for (int i = 0; i < split; i++) targets.get(i).push(source);
                var expectedMiddle = snapshot(entities);
                for (int i = split; i < count; i++) targets.get(i).push(source);
                var expected = snapshot(entities);
                String label = "run n=" + count + " initial=" + initial + " guards=" + guards;
                reset(entities, initial);
                batch.applyPushRun(source, 0, count);
                compare(helper, entities, expected, label + " full");
                reset(entities, initial);
                batch.applyPushRun(source, 0, split);
                compare(helper, entities, expectedMiddle, label + " first commit");
                batch.applyPushRun(source, split, count);
                compare(helper, entities, expected, label + " second commit");
                // A consumed sync flag must not be resurrected by a later getter or query.
                entities.forEach(entity -> entity.needsSync = false);
                for (Entity entity : entities) {
                    entity.getDeltaMovement();
                    helper.assertTrue(!entity.needsSync, "no deferred sync after run commit");
                }
            }
        }
    }

    private static void reset(List<Entity> entities, Vec3 velocity) {
        for (int i = 0; i < entities.size(); i++) {
            // Non-finite raw states are numerical guard probes, not a custom entity implementation.
            ((EntityVelocityAccessor) entities.get(i)).eco$rawVelocity(velocity);
            entities.get(i).needsSync = (i & 1) != 0;
        }
    }

    private static List<State> snapshot(List<Entity> entities) {
        return entities.stream().map(entity -> new State(((EntityVelocityAccessor) entity).eco$rawVelocity(), entity.needsSync)).toList();
    }

    private static void compare(GameTestHelper helper, List<Entity> entities, List<State> expected, String label) {
        for (int i = 0; i < entities.size(); i++) {
            ImpulseParity.exact(helper, ((EntityVelocityAccessor) entities.get(i)).eco$rawVelocity(),
                    expected.get(i).velocity, label + " raw velocity " + i);
            helper.assertValueEqual(entities.get(i).needsSync, expected.get(i).sync, label + " sync " + i);
        }
    }

    private record State(Vec3 velocity, boolean sync) {}
}
