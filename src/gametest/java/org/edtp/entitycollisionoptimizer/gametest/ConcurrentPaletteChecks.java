package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.edtp.entitycollisionoptimizer.collision.blocks.CollisionBlockMask;
import org.edtp.entitycollisionoptimizer.collision.blocks.CollisionRows;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

final class ConcurrentPaletteChecks {
    static void verify(GameTestHelper helper, PalettedContainer<BlockState> liveStates) {
        var states = liveStates.copy();
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            states.set(x, y, z, Blocks.AIR.defaultBlockState());
        }
        var mask = (CollisionBlockMask) states;
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<CollisionRows> published = new AtomicReference<>();
        var workers = new ArrayList<Thread>();
        for (int worker = 0; worker < 4; worker++) {
            int minY = worker * 4;
            workers.add(worker(start, failure, () -> {
                var rows = mask.eco$collisionRows(minY, minY + 3, 0, 15);
                published.compareAndSet(null, rows);
                if (published.get() != rows) throw new AssertionError("Cold readers published different row caches");
                BlockState moving = Blocks.MOVING_PISTON.defaultBlockState();
                long movingBits = 1L | (moving.hasLargeCollisionShape() ? 1L << 16 : 0) | (1L << 32);
                for (int repeat = 0; repeat < 1000; repeat++) {
                    long bits = rows.masks(0);
                    if (bits != 0 && bits != movingBits) throw new AssertionError("Torn halo-mask planes");
                }
            }));
        }
        workers.add(worker(start, failure, () -> {
            for (int repeat = 0; repeat < 1000; repeat++) states.set(0, 0, 0,
                    ((repeat & 1) == 0 ? Blocks.AIR : Blocks.MOVING_PISTON).defaultBlockState());
        }));
        workers.forEach(Thread::start);
        start.countDown();
        for (Thread worker : workers) {
            try { worker.join(5000); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new AssertionError(error);
            }
            if (worker.isAlive()) throw new AssertionError("Palette worker did not finish");
        }
        if (failure.get() != null) throw new AssertionError("Palette worker failed", failure.get());
        helper.assertTrue(published.get().knownRectangle(0, 15, 0, 15), "concurrent cold decoding retains every row");
        for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) BlockMaskParity.checkRow(helper, states, y, z);
    }

    private static Thread worker(CountDownLatch start, AtomicReference<Throwable> failure, Runnable action) {
        return Thread.ofPlatform().daemon().name("eco-palette-contract").unstarted(() -> {
            try {
                if (!start.await(5, TimeUnit.SECONDS)) throw new AssertionError("Palette worker start timed out");
                action.run();
            } catch (Throwable error) { failure.compareAndSet(null, error); }
        });
    }
}
