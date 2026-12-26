package org.edtp.entitycollisionoptimizer.collision.entity;

import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.collision.CollisionBodyAccess;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;

import java.util.Arrays;

/**
 * A level slot names the same entity in spatial queries and push runs.
 * Tracking ends immediately, but open batches keep their slots until the last close.
 */
public final class CollisionStateTable implements AutoCloseable {
    // Lock order is spatial index, then body access. Field access never takes
    // an index lock; transfers therefore cannot invert two levels' locks.
    public static final Object ACCESS_LOCK = new Object();
    final SpatialIndex index;
    final BodyColumns columns = new BodyColumns();
    private final Reference2IntOpenHashMap<Entity> slots = new Reference2IntOpenHashMap<>();
    private final IntArrayFIFOQueue freeSlots = new IntArrayFIFOQueue();
    private IndexedEntity[] tracking = new IndexedEntity[0];
    private boolean[] bound = new boolean[0];
    final CollisionPushStates pushStates = new CollisionPushStates(this);
    private int size, borrowers;
    private volatile long ownershipTransferRevision;
    private final IntOpenHashSet retiredSlots = new IntOpenHashSet();

    /** One atomic publication of an entity's current row location. */
    public record Binding(CollisionStateTable table, int slot) {}

    CollisionStateTable(SpatialIndex index) {
        this.index = index;
        slots.defaultReturnValue(-1);
    }

    /** Returns the newly tracked slot, or -1 if tracking was already active. */
    int startTracking(Entity entity) {
        synchronized (ACCESS_LOCK) {
            int slot = slots.getInt(entity);
            if (slot < 0) {
                slot = freeSlots.isEmpty() ? size++ : freeSlots.dequeueInt();
                ensureCapacity(size);
                columns.entities[slot] = entity;
                pushStates.reset(slot);
                slots.put(entity, slot);
            } else if (tracking[slot] != null) {
                return -1;
            } else {
                // A nested callback can re-add the same entity before the last batch closes.
                retiredSlots.remove(slot);
            }
            IndexedEntity entry = new IndexedEntity(index, slot);
            tracking[slot] = entry;
            ((CollisionCacheState) entity).eco$setIndexEntry(entry);
            return slot;
        }
    }

    int trackedSlot(Entity entity) {
        IndexedEntity entry = ((CollisionCacheState) entity).eco$indexEntry();
        if (entry != null && entry.index == index) return entry.slot;
        // A dimension transfer can publish the new index before the former one untracks.
        synchronized (ACCESS_LOCK) {
            int slot = slots.getInt(entity);
            return slot >= 0 && tracking[slot] != null ? slot : -1;
        }
    }

    private void untrack(int slot) {
        IndexedEntity entry = tracking[slot];
        if (entry == null) return;
        entry.close();
        CollisionCacheState state = (CollisionCacheState) columns.entities[slot];
        if (state.eco$indexEntry() == entry) state.eco$setIndexEntry(null);
        tracking[slot] = null;
    }

    // Called under ACCESS_LOCK. Registration alone does not redirect velocity fields.
    void ensureBound(int slot) {
        if (!bound[slot]) ((CollisionBodyAccess) columns.entities[slot]).eco$bindBody(this, slot);
    }

    // The spatial index monitor protects tracked rows throughout a query.
    Entity trackedEntity(int slot) {
        return columns.entities[slot];
    }

    Entity borrowedEntity(int slot) {
        synchronized (ACCESS_LOCK) {
            if (slot < 0 || slot >= size || columns.entities[slot] == null) {
                throw new IllegalStateException("Unknown collision body slot " + slot);
            }
            return columns.entities[slot];
        }
    }

    void borrow() {
        synchronized (ACCESS_LOCK) {
            borrowers++;
        }
    }

    void release() {
        synchronized (ACCESS_LOCK) {
            if (--borrowers < 0) throw new IllegalStateException("Unbalanced collision table lease");
            if (borrowers != 0 || retiredSlots.isEmpty()) return;
            var slotsToFree = retiredSlots.iterator();
            while (slotsToFree.hasNext()) freeSlot(slotsToFree.nextInt());
            retiredSlots.clear();
        }
    }

    void retire(int slot) {
        synchronized (ACCESS_LOCK) {
            untrack(slot);
            if (borrowers == 0) freeSlot(slot);
            else retiredSlots.add(slot);
        }
    }

    private void freeSlot(int slot) {
        Entity entity = columns.entities[slot];
        if (bound[slot]) ((CollisionBodyAccess) entity).eco$detachBody(this, slot);
        slots.removeInt(entity);
        columns.entities[slot] = null;
        columns.velocities[slot] = null;
        columns.root[slot] = null;
        freeSlots.enqueue(slot);
    }

    public void position(int slot, Vec3 position) {
        columns.x[slot] = position.x;
        columns.z[slot] = position.z;
    }

    public void velocity(int slot, Vec3 velocity) { columns.velocity(slot, velocity); }
    public Vec3 velocity(int slot) { return columns.velocity(slot); }

    public void bind(int slot) {
        bound[slot] = true;
        pushStates.invalidate(slot);
    }

    public void unbind(int slot) {
        bound[slot] = false;
    }

    /** Open batches must reacquire any slots transferred across dimensions. */
    public void transferBodyOut(int slot) {
        unbind(slot);
        // Never acquire the former level's index lock from another level.
        if (tracking[slot] != null) tracking[slot].onBodyTransfer();
        ownershipTransferRevision++;
    }

    long ownershipTransferRevision() {
        return ownershipTransferRevision;
    }

    boolean bound(int slot) {
        return bound[slot];
    }

    int size() {
        return size;
    }

    public void invalidatePushState(int slot) {
        pushStates.invalidate(slot);
    }

    /** Returns a persistent source row when its lifetime is covered by the current batch lease. */
    int sourceSlot(Entity entity) {
        return ((CollisionBodyAccess) entity).eco$boundBodySlot(this);
    }

    /** Materializes a source that was already removed before the batch began. */
    void snapshotDetachedSource(Entity entity, BodyColumns local) {
        CollisionBodyAccess access = (CollisionBodyAccess) entity;
        Vec3 position = entity.position();
        local.x[0] = position.x;
        local.z[0] = position.z;
        local.velocity(0, access.eco$readVelocity());
        local.state[0] = CollisionPushStates.readFlags(entity)
                | (entity.noPhysics ? CollisionCacheState.NO_PHYSICS : 0);
        local.root[0] = entity.getRootVehicle();
        local.entities[0] = entity;
    }

    void publishDetachedSource(Entity entity, BodyColumns local) {
        CollisionBodyAccess access = (CollisionBodyAccess) entity;
        if (local.velocities[0] == null) access.eco$writeVelocity(local.velocity(0));
    }

    private void ensureCapacity(int required) {
        if (required <= columns.entities.length) return;
        int capacity = Math.max(required, columns.entities.length + (columns.entities.length >> 1) + 256);
        columns.grow(capacity);
        pushStates.grow(capacity);
        bound = Arrays.copyOf(bound, capacity);
        tracking = Arrays.copyOf(tracking, capacity);
    }

    @Override
    public void close() {
        synchronized (ACCESS_LOCK) {
            if (borrowers != 0) throw new IllegalStateException("Clearing a borrowed collision table");
            for (int slot = 0; slot < size; slot++) {
                untrack(slot);
                if (bound[slot]) ((CollisionBodyAccess) columns.entities[slot]).eco$detachBody(this, slot);
            }
            slots.clear();
            retiredSlots.clear();
            freeSlots.clear();
            Arrays.fill(columns.entities, 0, size, null);
            Arrays.fill(columns.velocities, 0, size, null);
            Arrays.fill(columns.root, 0, size, null);
            size = 0;
            pushStates.clear();
        }
    }
}
