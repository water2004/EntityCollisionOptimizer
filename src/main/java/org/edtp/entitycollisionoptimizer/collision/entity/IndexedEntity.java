package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.phys.AABB;

/** Coalesces changes until the next query. Re-adding the entity creates a fresh entry. */
public final class IndexedEntity {
    final SpatialIndex index;
    final int slot;
    IndexedEntity next;
    private AABB bounds;
    private boolean pushStateDirty;
    private boolean bindingChanged;
    private boolean queued;
    private boolean closed;

    IndexedEntity(SpatialIndex index, int slot) {
        this.index = index;
        this.slot = slot;
    }

    public synchronized void updateBounds(AABB bounds) {
        if (closed) return;
        this.bounds = bounds;
        enqueue();
    }

    public synchronized void invalidatePushState() {
        if (closed) return;
        pushStateDirty = true;
        enqueue();
    }

    synchronized void onBodyTransfer() {
        if (closed) return;
        bindingChanged = true;
        enqueue();
    }

    private void enqueue() {
        if (queued) return;
        queued = true;
        index.enqueue(this);
    }

    synchronized void publish() {
        // The caller holds the index lock. No entity callbacks run inside this monitor.
        if (!closed) {
            if (bindingChanged) index.setBodyBound(slot, false);
            if (bounds != null) index.updateEntityBounds(slot, bounds);
            else if (pushStateDirty) index.invalidatePushState(slot);
        }
        bounds = null;
        pushStateDirty = bindingChanged = false;
        queued = false;
    }

    synchronized void close() {
        closed = true;
        bounds = null;
        pushStateDirty = bindingChanged = false;
    }
}
