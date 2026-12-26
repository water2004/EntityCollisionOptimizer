package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import org.edtp.entitycollisionoptimizer.collision.CollisionBodyAccess;

import java.lang.reflect.Field;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/** Exercises real batch ownership without depending on a parallel-ticking mod. */
public final class PushBatchLeaseChecks {
    private PushBatchLeaseChecks() {}

    public static void release(GameTestHelper helper) throws ReflectiveOperationException {
        try (var fixture = new Fixture(helper); var batch = fixture.collect()) {
            helper.assertValueEqual(batch.size(), 1, "lease fixture has one target");
            int slot = ((CollisionBodyAccess) (Object) fixture.target).eco$boundBodySlot(fixture.bodies);
            fixture.collisions.removeEntity(fixture.target);
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread closer = worker("eco-lease-close", batch::close, failure);
            int during;
            boolean retained;
            try {
                synchronized (fixture.context) {
                    closer.start();
                    awaitBlocked(closer);
                    during = fixture.borrowers();
                    retained = fixture.bodies.bound(slot);
                }
            } finally {
                finish(closer, failure);
            }
            helper.assertValueEqual(during, 1, "lease release must wait for its owning index");
            helper.assertTrue(retained, "retired rows remain pinned while release waits");
            helper.assertValueEqual(fixture.borrowers(), 0, "close releases exactly one lease");
            helper.assertTrue(!fixture.bodies.bound(slot), "last release retires the target row");
            batch.close();
            helper.assertValueEqual(fixture.borrowers(), 0, "closing twice does not release twice");
            try (var reused = fixture.collect()) {
                helper.assertTrue(reused == batch, "released batch returns to its owner's pool");
                helper.assertValueEqual(fixture.borrowers(), 1, "reused batch borrows again");
                try {
                    fixture.bodies.close();
                    throw new AssertionError("A borrowed table must not be cleared");
                } catch (IllegalStateException expected) {
                    helper.assertValueEqual(expected.getMessage(), "Clearing a borrowed collision table",
                            "borrowed-table lifetime guard is preserved");
                }
            }
        }
    }

    public static void pushRun(GameTestHelper helper) throws ReflectiveOperationException {
        try (var fixture = new Fixture(helper); var other = new CollisionStateTable(new SpatialIndex())) {
            try (var first = fixture.collect()) {
                helper.assertTrue(first.isSingleRun(), "ordinary targets form one run");
                BodyFixture.bind(other, fixture.target);
                try (var nested = fixture.collect()) {
                    helper.assertTrue(((CollisionBodyAccess) (Object) fixture.target).eco$boundBodySlot(fixture.bodies) >= 0,
                            "nested batch rebinds a target transferred after a previous query");
                    BodyFixture.bind(other, fixture.target);
                    first.applyPushRun(fixture.source, 0, 1);
                    helper.assertTrue(fixture.target.getDeltaMovement().lengthSqr() > 0, "open batch reacquires its target");
                }
            }
        }
        try (var fixture = new Fixture(helper); var batch = fixture.collect()) {
            helper.assertValueEqual(batch.size(), 1, "batch lease fixture has one target");
            helper.assertTrue(batch.isSingleRun(), "ordinary targets form one run");
            helper.assertTrue(batch.usesBatchPush(0), "fixture exercises batched pushing");
            AtomicReference<Throwable> failure = new AtomicReference<>();
            Thread runner = worker("eco-lease-push", () -> batch.applyPushRun(fixture.source, 0, 1), failure);
            try {
                synchronized (fixture.context) {
                    runner.start();
                    awaitBlocked(runner);
                    int capacity = fixture.bodies.columns.entities.length;
                    for (int index = 0; index < capacity; index++) fixture.addTarget();
                    try (var expanded = fixture.collect()) {
                        helper.assertTrue(fixture.bodies.columns.entities.length > capacity, "another lease grows the table");
                    }
                }
            } finally {
                finish(runner, failure);
            }
            helper.assertTrue(fixture.source.getDeltaMovement().horizontalDistanceSqr() > 0,
                    "the original batch still pushes after table growth");
            helper.assertValueEqual(fixture.borrowers(), 1, "batch execution retains the original lease");
        }
    }

    private static Thread worker(String name, Runnable action, AtomicReference<Throwable> failure) {
        return Thread.ofPlatform().daemon().name(name).unstarted(() -> {
            try { action.run(); } catch (Throwable error) { failure.set(error); }
        });
    }

    private static void awaitBlocked(Thread worker) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (worker.isAlive() && worker.getState() != Thread.State.BLOCKED && System.nanoTime() < deadline) {
            LockSupport.parkNanos(100_000);
        }
        if (worker.getState() != Thread.State.BLOCKED) throw new AssertionError("Batch did not wait for its index");
    }

    private static void finish(Thread worker, AtomicReference<Throwable> failure) {
        try {
            worker.join(3000);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for batch worker", error);
        }
        if (worker.isAlive()) throw new AssertionError("Batch worker did not finish");
        if (failure.get() != null) throw new AssertionError("Batch worker failed", failure.get());
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class Fixture implements AutoCloseable {
        final LevelCollisions collisions = new LevelCollisions();
        final CollisionStateTable bodies;
        final SpatialIndex context;
        final Probe source, target;

        Fixture(GameTestHelper helper) throws ReflectiveOperationException {
            bodies = (CollisionStateTable) field(LevelCollisions.class, "bodies").get(collisions);
            context = (SpatialIndex) field(LevelCollisions.class, "spatialIndex").get(collisions);
            source = new Probe(helper.getLevel());
            source.setPos(helper.absoluteVec(new Vec3(2, 2, 2)));
            collisions.addEntity(source);
            target = addTarget();
        }

        Probe addTarget() {
            Probe entity = new Probe((ServerLevel) source.level());
            entity.setPos(source.position().add(.1, 0, .1));
            collisions.addEntity(entity);
            return entity;
        }

        PushBatch collect() { return collisions.collectPushable(source, null, Team.CollisionRule.ALWAYS); }
        int borrowers() throws IllegalAccessException, NoSuchFieldException {
            return field(CollisionStateTable.class, "borrowers").getInt(bodies);
        }
        @Override public void close() { collisions.close(); }
    }

    private static final class Probe extends Zombie {
        Probe(ServerLevel level) { super(level); }
        @Override public boolean isPushable() { return true; }
    }
}
