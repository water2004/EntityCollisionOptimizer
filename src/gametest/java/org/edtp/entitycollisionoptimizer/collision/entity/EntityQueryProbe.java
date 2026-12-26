package org.edtp.entitycollisionoptimizer.collision.entity;

import java.util.ArrayList;
import java.util.List;

public final class EntityQueryProbe implements AutoCloseable {
    public enum Fault { EMPTY, OMIT_FIRST, REVERSE }

    private static final ThreadLocal<EntityQueryProbe> CURRENT = new ThreadLocal<>();
    private final Fault fault;
    private final List<Integer> resultSizes = new ArrayList<>();

    public EntityQueryProbe() { this(null); }
    public EntityQueryProbe(Fault fault) {
        this.fault = fault;
        CURRENT.set(this);
    }

    public int calls() { return resultSizes.size(); }
    public List<Integer> resultSizes() { return List.copyOf(resultSizes); }

    public static void observe(Object value) {
        var probe = CURRENT.get();
        if (probe == null) return;
        QueryResult result = (QueryResult) value;
        int size = result.size();
        probe.resultSizes.add(size);
        if (size == 0 || probe.fault == null) return;
        try {
            var count = QueryResult.class.getDeclaredField("count");
            var candidates = QueryResult.class.getDeclaredField("candidates");
            count.setAccessible(true);
            candidates.setAccessible(true);
            int[] ids = (int[]) candidates.get(result);
            switch (probe.fault) {
                case EMPTY -> count.setInt(result, 0);
                case OMIT_FIRST -> {
                    System.arraycopy(ids, 1, ids, 0, size - 1);
                    count.setInt(result, size - 1);
                }
                case REVERSE -> {
                    for (int left = 0, right = size - 1; left < right; left++, right--) {
                        int id = ids[left];
                        ids[left] = ids[right];
                        ids[right] = id;
                    }
                }
            }
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    @Override public void close() { CURRENT.remove(); }
}
