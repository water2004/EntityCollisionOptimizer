package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;
import org.edtp.entitycollisionoptimizer.gametest.mixin.LevelCollisionTestAccess;

/** Isolated table tests exercise the same registration and lazy binding as a real batch. */
final class BodyFixture {
    static CollisionStateTable bodies(LevelCollisions collisions) {
        return ((LevelCollisionTestAccess) (Object) collisions).eco$bodies();
    }

    static int bind(CollisionStateTable table, Entity entity) {
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            int slot = table.trackedSlot(entity);
            if (slot < 0) slot = table.startTracking(entity);
            table.ensureBound(slot);
            return slot;
        }
    }
}
