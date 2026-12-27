package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.LivingEntity;
import org.edtp.entitycollisionoptimizer.gametest.VanillaReference;
import org.edtp.entitycollisionoptimizer.gametest.mixin.LivingEntityTestInvoker;

import java.util.function.Consumer;

public final class PushQueryObservation implements AutoCloseable {
    private static final ThreadLocal<PushQueryObservation> CURRENT = new ThreadLocal<>();
    private int calls;
    private Consumer<PushBatch> firstRun;

    /** Inspect the first real run without executing a second query before the push. */
    public static void checkBatch(GameTestHelper helper, LivingEntity source, Consumer<PushBatch> check) {
        try (var probe = new PushQueryObservation()) {
            probe.firstRun = check;
            ((LivingEntityTestInvoker) source).eco$invokePushEntities();
            if (VanillaReference.active()) {
                helper.assertValueEqual(probe.calls, 0, "reference push must bypass the index");
            } else {
                helper.assertTrue(probe.firstRun == null, "expected a batched push");
            }
        }
    }

    public static void onRun(PushBatch batch) {
        var probe = CURRENT.get();
        if (probe == null || probe.firstRun == null) return;
        var check = probe.firstRun;
        probe.firstRun = null;
        check.accept(batch);
    }

    public PushQueryObservation() { CURRENT.set(this); }
    public int calls() { return calls; }
    public static void observe() {
        var probe = CURRENT.get();
        if (probe != null) probe.calls++;
    }

    @Override public void close() { CURRENT.remove(); }
}
