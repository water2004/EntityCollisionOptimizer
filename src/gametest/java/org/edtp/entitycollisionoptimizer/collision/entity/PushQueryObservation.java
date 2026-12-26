package org.edtp.entitycollisionoptimizer.collision.entity;

public final class PushQueryObservation implements AutoCloseable {
    private static final ThreadLocal<PushQueryObservation> CURRENT = new ThreadLocal<>();
    private int calls;

    public PushQueryObservation() { CURRENT.set(this); }
    public int calls() { return calls; }
    public static void observe() {
        var probe = CURRENT.get();
        if (probe != null) probe.calls++;
    }

    @Override public void close() { CURRENT.remove(); }
}
