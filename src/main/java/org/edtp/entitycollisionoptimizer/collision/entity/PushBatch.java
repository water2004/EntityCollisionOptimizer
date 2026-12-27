package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/** Pins the body slots for a push even when callbacks start nested queries. */
public final class PushBatch implements AutoCloseable {
    private final LevelCollisions owner;
    private final CollisionStateTable bodies;
    private BodyColumns detachedSourceBody;
    private int[] bodySlots = new int[0];
    private int size;
    private int nonPassengerCount;
    private boolean singleRun;
    private boolean borrowed;
    private long ownershipRevision;

    PushBatch(LevelCollisions owner, CollisionStateTable bodies) {
        this.owner = owner;
        this.bodies = bodies;
    }

    void prepare(QueryResult result, LivingEntity source, long revisionBeforeQuery) {
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            size = result.size();
            nonPassengerCount = result.nonPassengerCount();
            singleRun = result.singleRun;
            if (size > 0) {
                int sourceSlot = bodies.trackedSlot(source);
                if (sourceSlot >= 0) bodies.ensureBound(sourceSlot);
                bodySlots = result.takeCandidates(bodySlots);
                // A transfer during the scan can precede its pending index update.
                if (result.needsBinding || revisionBeforeQuery != bodies.ownershipTransferRevision()) {
                    for (int i = 0; i < size; i++) {
                        int slot = bodySlots[i] & Integer.MAX_VALUE;
                        bodies.ensureBound(slot);
                        bodies.index.setBodyBound(slot, true);
                    }
                }
            }
            ownershipRevision = bodies.ownershipTransferRevision();
            // Both monitors protect the slots during binding. The lease starts at handoff.
            bodies.borrow();
            borrowed = true;
        }
    }

    public Entity target(int index) { return bodies.borrowedEntity(bodySlots[index] & Integer.MAX_VALUE); }
    public int size() { return size; }
    public int nonPassengerCount() { return nonPassengerCount; }
    public boolean isSingleRun() { return singleRun; }
    public boolean usesBatchPush(int index) { return bodySlots[index] < 0; }

    /** Positions/velocities are live before entry; only changed semantic guards need refreshing. */
    public void applyPushRun(LivingEntity source, int from, int to) {
        if (from < 0 || to < from || to > size) throw new IndexOutOfBoundsException("Invalid push run range");
        if (from == to) return;
        // Resolve guards without the body lock, then exclude Java field writes
        // and column replacement for the complete run.
        synchronized (bodies.index) {
            while (true) {
                bodies.pushStates.refresh();
                int sourceSlot = bodies.sourceSlot(source);
                if (sourceSlot < 0) {
                    if (detachedSourceBody == null) {
                        detachedSourceBody = new BodyColumns();
                        detachedSourceBody.grow(1);
                    }
                    bodies.snapshotDetachedSource(source, detachedSourceBody);
                }
                synchronized (CollisionStateTable.ACCESS_LOCK) {
                    if (ownershipRevision != bodies.ownershipTransferRevision()) {
                        // A later segment can own transferred slots too.
                        for (int i = 0; i < size; i++) bodies.ensureBound(bodySlots[i] & Integer.MAX_VALUE);
                        ownershipRevision = bodies.ownershipTransferRevision();
                        continue;
                    }
                    if (bodies.sourceSlot(source) != sourceSlot) continue;
                    if (sourceSlot >= 0) {
                        bodies.columns.pushRun(bodies.columns, sourceSlot, bodySlots, from, to);
                    } else {
                        bodies.columns.pushRun(detachedSourceBody, 0, bodySlots, from, to);
                        bodies.publishDetachedSource(source, detachedSourceBody);
                    }
                    return;
                }
            }
        }
    }

    @Override
    public void close() {
        // Keep lease release, deferred retirement and pool return under the same index lock.
        synchronized (bodies.index) {
            if (borrowed) {
                bodies.release();
                if (detachedSourceBody != null) {
                    detachedSourceBody.entities[0] = null;
                    detachedSourceBody.root[0] = null;
                }
                size = 0;
                borrowed = false;
                owner.recycle(this);
            }
        }
    }
}
