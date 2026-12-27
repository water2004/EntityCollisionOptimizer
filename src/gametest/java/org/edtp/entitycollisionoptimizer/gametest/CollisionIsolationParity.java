package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class CollisionIsolationParity {
    private CollisionIsolationParity() {
    }

    static void verify(GameTestHelper helper) {
        ServerLevel overworld = helper.getLevel().getServer().overworld();
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        ServerLevel end = helper.getLevel().getServer().getLevel(Level.END);
        helper.assertTrue(nether != null, "Nether level must be available");
        helper.assertTrue(end != null, "End level must be available");

        // All three queries cover the same coordinates. A shared index must fail this check.
        List<LevelQueryGroup> groups = List.of(
                createLevelQueryGroup(overworld, 3),
                createLevelQueryGroup(nether, 5),
                createLevelQueryGroup(end, 7)
        );
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(groups.size())) {
            List<Future<?>> futures = new ArrayList<>();
            for (LevelQueryGroup group : groups) {
                futures.add(executor.submit(() -> {
                    start.await();
                    verifyGroup(group, 300);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Concurrent level collision test was interrupted", failure);
        } catch (ExecutionException | TimeoutException failure) {
            throw new IllegalStateException("Concurrent level collision test failed", failure);
        } finally {
            for (LevelQueryGroup group : groups) {
                for (Entity entity : group.entities()) entity.discard();
            }
        }
    }

    private static LevelQueryGroup createLevelQueryGroup(ServerLevel level, int entityCount) {
        List<Zombie> entities = new ArrayList<>(entityCount);
        Vec3 position = new Vec3(1_000_000.5, 64.0, 1_000_000.5);
        for (int index = 0; index < entityCount; index++) {
            Zombie zombie = new WorldlessPushableZombie(level);
            zombie.setPos(position.add(index * 0.03, 0, index * 0.02));
            CollisionAccess.of(level).addEntity(zombie);
            entities.add(zombie);
        }
        return new LevelQueryGroup(level, List.copyOf(entities));
    }

    private static void verifyGroup(LevelQueryGroup group, int iterations) {
        List<Zombie> entities = group.entities();
        for (int iteration = 0; iteration < iterations; iteration++) {
            for (Zombie source : entities) {
                // These fixtures are registered in one ECO index at the same position in every level.
                List<Entity> spatial = new ArrayList<>();
                CollisionAccess.of(group.level()).getEntities(source.getBoundingBox(),
                        AbortableIterationConsumer.forConsumer(spatial::add));
                if (!spatial.equals(entities)) {
                    throw new AssertionError(
                            group.level().dimension().identifier()
                                    + " returned a foreign, duplicate, or missing entity"
                    );
                }

                verifyIndexBatch(group, source);
            }
        }
    }

    private static void verifyIndexBatch(LevelQueryGroup group, Zombie source) {
        List<Zombie> entities = group.entities();
        for (Zombie entity : entities) entity.setDeltaMovement(Vec3.ZERO);
        for (Zombie target : entities) if (target != source) target.push(source);
        Vec3[] expected = new Vec3[entities.size()];
        for (int i = 0; i < entities.size(); i++) {
            expected[i] = entities.get(i).getDeltaMovement();
            entities.get(i).setDeltaMovement(Vec3.ZERO);
        }
        var capturedTeam = source.getTeam();
        try (var batch = CollisionAccess.of(source).collectPushable(
            source, capturedTeam, capturedTeam == null ? Team.CollisionRule.ALWAYS : capturedTeam.getCollisionRule())) {
            if (batch.size() != entities.size() - 1 || batch.nonPassengerCount() != batch.size()) {
                throw new AssertionError("Unexpected pushable counts in " + group.level().dimension().identifier());
            }
            int index = 0;
            for (Zombie target : entities) {
                if (target == source) continue;
                if (batch.target(index) != target || !batch.usesBatchPush(index)) {
                    throw new AssertionError("Unexpected target or dispatch at " + index);
                }
                index++;
            }
            batch.applyPushRun(source, 0, batch.size());
        }
        for (int i = 0; i < entities.size(); i++) {
            if (entities.get(i).getDeltaMovement().distanceToSqr(expected[i]) > 1.0E-24) {
                throw new AssertionError("Concurrent batched impulse buffer contamination in "
                        + group.level().dimension().identifier());
            }
        }
    }

    private record LevelQueryGroup(ServerLevel level, List<Zombie> entities) {
    }

    /** Avoids touching chunks from the worker threads used by the isolation test. */
    private static final class WorldlessPushableZombie extends Zombie {
        private WorldlessPushableZombie(ServerLevel level) {
            super(level);
        }

        @Override
        public boolean isPushable() {
            return true;
        }
    }
}
