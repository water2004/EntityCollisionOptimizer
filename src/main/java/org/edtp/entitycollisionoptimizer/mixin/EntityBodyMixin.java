package org.edtp.entitycollisionoptimizer.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.collision.CollisionBodyAccess;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionStateTable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Only bound velocities have deferred writes. Position and sync stay on the entity. */
@Mixin(Entity.class)
public abstract class EntityBodyMixin implements CollisionBodyAccess {
    @Shadow private Vec3 position;
    @Shadow private Vec3 deltaMovement;
    @Shadow public boolean noPhysics;
    @Unique private volatile CollisionStateTable.Binding eco$bodyBinding;

    @Override public final Vec3 eco$readVelocity() {
        if (eco$bodyBinding == null) return deltaMovement;
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            var binding = eco$bodyBinding;
            return binding == null ? deltaMovement : binding.table().velocity(binding.slot());
        }
    }

    @Override public final void eco$writeVelocity(Vec3 value) {
        // Hook the field store so vanilla still checks for finite velocity.
        if (eco$bodyBinding == null) {
            synchronized (this) {
                if (eco$bodyBinding == null) {
                    deltaMovement = value;
                    return;
                }
            }
        }
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            var binding = eco$bodyBinding;
            if (binding == null) deltaMovement = value;
            else binding.table().velocity(binding.slot(), value);
        }
    }

    @Override public final void eco$writeNoPhysics(boolean value) {
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            var binding = eco$bodyBinding;
            noPhysics = value;
            if (binding != null) binding.table().invalidatePushState(binding.slot());
        }
    }

    @Override public final void eco$writePosition(Vec3 value) {
        // Publish at the original field store, before section/world callbacks, never during a query.
        if (eco$bodyBinding == null) {
            synchronized (this) {
                if (eco$bodyBinding == null) {
                    position = value;
                    return;
                }
            }
        }
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            var binding = eco$bodyBinding;
            position = value;
            if (binding != null) binding.table().position(binding.slot(), value);
        }
    }

    @Override public final void eco$invalidatePushState() {
        if (eco$bodyBinding == null) return;
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            var binding = eco$bodyBinding;
            if (binding != null) binding.table().invalidatePushState(binding.slot());
        }
    }

    @Override public final int eco$boundBodySlot(CollisionStateTable table) {
        CollisionStateTable.Binding binding = eco$bodyBinding;
        return binding != null && binding.table() == table ? binding.slot() : -1;
    }

    @Override public final void eco$bindBody(CollisionStateTable table, int slot) {
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            // Raw writers take only the entity monitor, and release it before
            // entering body access. First attachment cannot lose their stores.
            synchronized (this) {
                var previous = eco$bodyBinding;
                if (previous != null && previous.table() == table && previous.slot() == slot) return;
                // Copy velocity from the old owner before transferring the binding.
                table.velocity(slot, eco$readVelocity());
                table.position(slot, position);
                if (previous != null) previous.table().transferBodyOut(previous.slot());
                table.bind(slot);
                eco$bodyBinding = new CollisionStateTable.Binding(table, slot);
            }
        }
    }

    @Override public final void eco$detachBody(CollisionStateTable table, int slot) {
        synchronized (CollisionStateTable.ACCESS_LOCK) {
            var binding = eco$bodyBinding;
            if (binding != null && binding.table() == table && binding.slot() == slot) {
                deltaMovement = table.velocity(slot);
                table.unbind(slot);
                eco$bodyBinding = null;
            }
        }
    }
}
