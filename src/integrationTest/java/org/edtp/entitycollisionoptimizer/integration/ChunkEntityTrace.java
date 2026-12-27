package org.edtp.entitycollisionoptimizer.integration;

import com.google.common.io.ByteArrayDataOutput;
import com.google.common.io.ByteStreams;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** Only observable state goes into the trace. IDs and UUIDs differ across servers. */
final class ChunkEntityTrace {
    private final ByteArrayDataOutput data = ByteStreams.newDataOutput();

    void recordTransfer(Entity before, Entity after) {
        record(after);
        data.writeBoolean(before == after);
        data.writeBoolean(before.isRemoved());
        data.writeBoolean(before.getUUID().equals(after.getUUID()));
        data.writeFloat(after.getYRot());
        data.writeFloat(after.getXRot());
    }

    void record(Entity... entities) {
        for (Entity entity : entities) {
            write(entity.position());
            write(entity.getDeltaMovement());
            write(entity.getBoundingBox().getMinPosition());
            write(entity.getBoundingBox().getMaxPosition());
            data.writeInt(entity.tickCount);
            data.writeBoolean(entity.onGround());
            data.writeBoolean(entity.horizontalCollision);
            data.writeBoolean(entity.verticalCollision);
            data.writeBoolean(entity.isRemoved());
        }
    }

    private void write(Vec3 vector) {
        data.writeDouble(vector.x);
        data.writeDouble(vector.y);
        data.writeDouble(vector.z);
    }

    byte[] bytes() { return data.toByteArray(); }
}
