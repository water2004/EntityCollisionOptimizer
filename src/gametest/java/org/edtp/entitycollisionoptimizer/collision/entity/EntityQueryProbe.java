package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Faults affect only the indexed stream, never the independent section oracle. */
public final class EntityQueryProbe implements AutoCloseable {
    public enum Fault { EMPTY, OMIT_FIRST, REVERSE }

    private static final ThreadLocal<EntityQueryProbe> CURRENT = new ThreadLocal<>();
    private final Fault fault;
    private int calls;
    private int intersections;

    public EntityQueryProbe() { this(null); }

    public EntityQueryProbe(Fault fault) {
        this.fault = fault;
        CURRENT.set(this);
    }

    public int calls() { return calls; }
    public int intersections() { return intersections; }

    public static void onIntersection() {
        var probe = CURRENT.get();
        if (probe != null) probe.intersections++;
    }

    public static <T extends Entity> void observe(AbortableIterationConsumer<? super T> consumer,
            Consumer<AbortableIterationConsumer<? super T>> traverse) {
        var probe = CURRENT.get();
        if (probe == null) {
            traverse.accept(consumer);
            return;
        }
        probe.calls++;
        if (probe.fault == null) {
            traverse.accept(consumer);
            return;
        }
        if (probe.fault == Fault.EMPTY) return;
        List<T> candidates = new ArrayList<>();
        traverse.accept(AbortableIterationConsumer.<T>forConsumer(candidates::add));
        if (probe.fault == Fault.OMIT_FIRST && !candidates.isEmpty()) candidates.removeFirst();
        for (T entity : probe.fault == Fault.REVERSE ? candidates.reversed() : candidates) {
            if (consumer.accept(entity).shouldAbort()) break;
        }
    }

    @Override public void close() { CURRENT.remove(); }
}
