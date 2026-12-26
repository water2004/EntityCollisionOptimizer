package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Protect the serial table's memory lifetime without a second concurrent storage design. */
final class SerialBodyAccessChecks {
    static void verify(GameTestHelper helper) {
        growthWaitsForReaders(helper);
        concurrentTransfer(helper);
        independentSyncReads(helper);
    }

    private static void growthWaitsForReaders(GameTestHelper helper) {
        try (var table = new CollisionStateTable(new SpatialIndex())) {
            Zombie entity = new Zombie(EntityTypes.ZOMBIE, helper.getLevel());
            entity.setDeltaMovement(new Vec3(1, 2, 3));
            BodyFixture.bind(table, entity);
            var failure = new AtomicReference<Throwable>();
            Thread reader = worker(() -> {
                if (!entity.getDeltaMovement().equals(new Vec3(1, 2, 3))) {
                    throw new AssertionError("Growth lost the bound velocity");
                }
            }, failure);
            synchronized (CollisionStateTable.ACCESS_LOCK) {
                reader.start();
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (reader.getState() != Thread.State.BLOCKED && reader.isAlive()
                        && System.nanoTime() < deadline) Thread.onSpinWait();
                helper.assertTrue(reader.getState() == Thread.State.BLOCKED,
                        "bound readers wait at the memory lifetime boundary");
                int capacity = table.columns.entities.length;
                for (int index = 0; index <= capacity; index++) {
                    BodyFixture.bind(table, new Zombie(EntityTypes.ZOMBIE, helper.getLevel()));
                }
                helper.assertTrue(table.columns.entities.length > capacity, "fixture grew the table while the reader waited");
            }
            join(reader, failure);
        }
    }

    private static void concurrentTransfer(GameTestHelper helper) {
        try (var first = new CollisionStateTable(new SpatialIndex()); var second = new CollisionStateTable(new SpatialIndex())) {
            Zombie entity = new Zombie(EntityTypes.ZOMBIE, helper.getLevel());
            var failure = new AtomicReference<Throwable>();
            Thread writer = worker(() -> {
                for (int index = 1; index <= 1000; index++) entity.setDeltaMovement(new Vec3(index, index, index));
            }, failure);
            Thread transfer = worker(() -> {
                for (int index = 0; index < 300; index++) {
                    BodyFixture.bind(first, entity);
                    BodyFixture.bind(second, entity);
                    Vec3 velocity = entity.getDeltaMovement();
                    if (velocity.x != velocity.y || velocity.y != velocity.z) {
                        throw new AssertionError("A getter mixed fields or binding slots across a transfer");
                    }
                }
            }, failure);
            writer.start();
            transfer.start();
            join(writer, failure);
            join(transfer, failure);
            helper.assertValueEqual(entity.getDeltaMovement(), new Vec3(1000, 1000, 1000),
                    "raw writes, first attachment and transfers preserve the last store");
        }
    }

    private static void independentSyncReads(GameTestHelper helper) {
        try (var table = new CollisionStateTable(new SpatialIndex())) {
            Zombie entity = new Zombie(EntityTypes.ZOMBIE, helper.getLevel());
            BodyFixture.bind(table, entity);
            entity.needsSync = true;
            var failure = new AtomicReference<Throwable>();
            var started = new CountDownLatch(1);
            var finished = new CountDownLatch(1);
            Thread reader = worker(() -> {
                started.countDown();
                try {
                    for (int index = 0; index < 100_000; index++) {
                        if (!entity.needsSync) throw new AssertionError("Reader observed a reused entity's sync word");
                    }
                } finally { finished.countDown(); }
            }, failure);
            synchronized (CollisionStateTable.ACCESS_LOCK) {
                reader.start();
                try {
                    if (!started.await(3, TimeUnit.SECONDS)) throw new AssertionError("Sync reader did not start");
                    int capacity = table.columns.entities.length;
                    for (int index = 0; index <= capacity; index++) {
                        BodyFixture.bind(table, new Zombie(EntityTypes.ZOMBIE, helper.getLevel()));
                    }
                    table.close();
                    BodyFixture.bind(table, new Zombie(EntityTypes.ZOMBIE, helper.getLevel()));
                    if (!finished.await(3, TimeUnit.SECONDS)) throw new AssertionError("Independent sync reads took the arithmetic lock");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(error);
                }
            }
            join(reader, failure);
        }
    }

    private static Thread worker(Runnable action, AtomicReference<Throwable> failure) {
        return Thread.ofPlatform().daemon().name("eco-serial-body-access").unstarted(() -> {
            try { action.run(); } catch (Throwable error) { failure.compareAndSet(null, error); }
        });
    }

    private static void join(Thread worker, AtomicReference<Throwable> failure) {
        try { worker.join(5000); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
        if (worker.isAlive()) throw new AssertionError("Body access worker did not finish");
        if (failure.get() != null) throw new AssertionError("Body access worker failed", failure.get());
    }
}
