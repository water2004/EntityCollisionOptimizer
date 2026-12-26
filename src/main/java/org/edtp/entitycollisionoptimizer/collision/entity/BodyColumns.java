package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

import static org.edtp.entitycollisionoptimizer.collision.CollisionCacheState.*;

/** Compact arithmetic state. Entity identity and the sync flag stay with Minecraft. */
final class BodyColumns {
    Entity[] entities = new Entity[0];
    double[] x = new double[0], z = new double[0];
    double[] vx = new double[0], vy = new double[0], vz = new double[0];
    int[] state = new int[0];
    Entity[] root = new Entity[0];
    Vec3[] velocities = new Vec3[0];

    void grow(int size) {
        x = Arrays.copyOf(x, size);
        z = Arrays.copyOf(z, size);
        vx = Arrays.copyOf(vx, size);
        vy = Arrays.copyOf(vy, size);
        vz = Arrays.copyOf(vz, size);
        state = Arrays.copyOf(state, size);
        root = Arrays.copyOf(root, size);
        velocities = Arrays.copyOf(velocities, size);
        entities = Arrays.copyOf(entities, size);
    }

    void velocity(int slot, Vec3 value) {
        vx[slot] = value.x;
        vy[slot] = value.y;
        vz[slot] = value.z;
        velocities[slot] = value;
    }

    Vec3 velocity(int slot) {
        Vec3 cached = velocities[slot];
        if (cached == null) velocities[slot] = cached = new Vec3(vx[slot], vy[slot], vz[slot]);
        return cached;
    }

    private static boolean accepts(int state) {
        return (state & (PUSHABLE | VEHICLE)) == PUSHABLE;
    }

    private void push(int slot, double dx, double dz) {
        double nextX = vx[slot] + dx;
        double nextY = vy[slot] + 0.0;
        double nextZ = vz[slot] + dz;
        entities[slot].needsSync = true;
        if (!Double.isFinite(nextX) || !Double.isFinite(nextY) || !Double.isFinite(nextZ)) return;
        vx[slot] = nextX;
        vy[slot] = nextY;
        vz[slot] = nextZ;
        velocities[slot] = null;
    }

    /** Caller has split the ordered batch at all custom push callbacks. */
    void pushRun(BodyColumns source, int slot, int[] targets, int from, int to) {
        int sourceState = source.state[slot];
        if ((sourceState & NO_PHYSICS) != 0) return;
        boolean pushSource = accepts(sourceState);
        double sx = source.x[slot], sz = source.z[slot];
        Entity sourceRoot = source.root[slot];
        for (int i = from; i < to; i++) {
            int target = targets[i] & Integer.MAX_VALUE;
            double dx = sx - x[target], dz = sz - z[target];
            double distance = Math.max(Math.abs(dx), Math.abs(dz));
            if (!(distance >= (double) 0.01F)) continue;
            int flags = state[target];
            if ((flags & (NO_PHYSICS | SLEEPING)) != 0) continue;
            if (((sourceState | flags) & PASSENGER) != 0 && sourceRoot == root[target]) continue;
            boolean pushTarget = accepts(flags);
            if (!pushTarget && !pushSource) continue;
            double sqrt = Math.sqrt(distance);
            double inverse = Math.min(1.0, 1.0 / sqrt);
            dx = dx / sqrt * inverse * (double) 0.05F;
            dz = dz / sqrt * inverse * (double) 0.05F;
            if (!Double.isFinite(dx) || !Double.isFinite(dz)) continue;
            if (pushTarget) push(target, -dx, -dz);
            // Round after each pair, including the signed-zero addition to Y.
            if (pushSource) source.push(slot, dx, dz);
        }
    }
}
