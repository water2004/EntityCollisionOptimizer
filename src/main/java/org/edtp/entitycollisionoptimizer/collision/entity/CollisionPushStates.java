package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.edtp.entitycollisionoptimizer.collision.CollisionRevisions;

import java.util.Arrays;

import static org.edtp.entitycollisionoptimizer.collision.entity.CollisionStateTable.*;

/** Refresh derived guards only for changed bodies or a new world revision. */
final class CollisionPushStates {
    private final CollisionStateTable table;
    private boolean[] marked = new boolean[0];
    private int[] dirty = new int[0];
    private int count;
    // Only the level's index monitor resolves predicates. Both selection and execution
    // read the same row, including before the first velocity binding.
    private long[] entityRevisions = new long[0];
    private long[] blockRevisions = new long[0];
    private long blocks = Long.MIN_VALUE, vehicles = Long.MIN_VALUE;

    CollisionPushStates(CollisionStateTable table) { this.table = table; }

    void grow(int capacity) {
        entityRevisions = Arrays.copyOf(entityRevisions, capacity);
        blockRevisions = Arrays.copyOf(blockRevisions, capacity);
        marked = Arrays.copyOf(marked, capacity);
        dirty = Arrays.copyOf(dirty, capacity);
    }

    void reset(int slot) {
        entityRevisions[slot] = Long.MIN_VALUE;
    }

    static int readFlags(Entity entity) {
        return (entity.isPushable() ? CollisionCacheState.PUSHABLE : 0)
                | (entity.isVehicle() ? CollisionCacheState.VEHICLE : 0)
                | (entity.isPassenger() ? CollisionCacheState.PASSENGER : 0)
                | (entity instanceof LivingEntity living && living.isSleeping() ? CollisionCacheState.SLEEPING : 0);
    }

    int resolve(int slot, Entity entity, long revision, long blockRevision) {
        if (entityRevisions[slot] == revision && blockRevisions[slot] == blockRevision) {
            return table.columns.state[slot];
        }
        int flags = readFlags(entity);
        // A predicate may remove this entity, reuse its slot or resolve it in a nested query.
        if (table.columns.entities[slot] == entity
                && revision == ((CollisionCacheState) entity).eco$collisionRevision()
                && blockRevision == table.index.blockRevision()) {
            table.columns.state[slot] = flags | (entity.noPhysics ? CollisionCacheState.NO_PHYSICS : 0);
            entityRevisions[slot] = revision;
            blockRevisions[slot] = blockRevision;
        }
        return flags;
    }

    void invalidate(int slot) {
        synchronized (ACCESS_LOCK) {
            mark(slot);
        }
    }

    private void mark(int slot) {
        if (!marked[slot]) {
            marked[slot] = true;
            dirty[count++] = slot;
        }
    }

    void refresh() {
        long blockRevision = table.index.blockRevision();
        long vehicleRevision = CollisionRevisions.vehicleRevision();
        if (blocks != blockRevision || vehicles != vehicleRevision) {
            synchronized (ACCESS_LOCK) {
                blocks = blockRevision;
                vehicles = vehicleRevision;
                for (int i = 0; i < table.size(); i++) if (table.bound(i)) mark(i);
            }
        }
        while (true) {
            int slot;
            Entity entity;
            synchronized (ACCESS_LOCK) {
                if (count == 0 || blocks != blockRevision || vehicles != vehicleRevision) return;
                slot = dirty[--count];
                marked[slot] = false;
                if (!table.bound(slot)) continue;
                entity = table.trackedEntity(slot);
            }
            // Both callbacks can tick the world and trigger a nested refresh.
            CollisionCacheState state = (CollisionCacheState) entity;
            long revision = state.eco$collisionRevision();
            int flags = resolve(slot, entity, revision, blockRevision);
            Entity root = entity.getRootVehicle();
            synchronized (ACCESS_LOCK) {
                if (blocks != blockRevision || vehicles != vehicleRevision
                        || revision != state.eco$collisionRevision()
                        || !table.bound(slot) || table.trackedEntity(slot) != entity) continue;
                table.columns.state[slot] = (flags & ~CollisionCacheState.NO_PHYSICS)
                        | (entity.noPhysics ? CollisionCacheState.NO_PHYSICS : 0);
                table.columns.root[slot] = root;
            }
        }
    }

    void clear() {
        Arrays.fill(marked, false);
        count = 0;
        blocks = vehicles = Long.MIN_VALUE;
    }
}
