package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;

public final class ImpulseFixture {
    private final BodyColumns bodies = new BodyColumns();

    public ImpulseFixture() { bodies.grow(5); }

    public void push(Entity source, Entity target) {
        load(3, source);
        load(1, target);
        bodies.pushRun(bodies, 3, new int[]{-1, 1, -1}, 1, 2);
        publish(3, source);
        publish(1, target);
    }

    private void load(int slot, Entity entity) {
        bodies.x[slot] = entity.getX();
        bodies.z[slot] = entity.getZ();
        bodies.state[slot] = 1;
        bodies.root[slot] = entity;
        bodies.velocity(slot, entity.getDeltaMovement());
        bodies.entities[slot] = entity;
    }

    private void publish(int slot, Entity entity) {
        if (bodies.velocities[slot] == null) entity.setDeltaMovement(bodies.velocity(slot));
    }
}
