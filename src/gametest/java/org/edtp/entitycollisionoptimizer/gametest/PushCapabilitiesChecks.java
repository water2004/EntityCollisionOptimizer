package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionBehavior;

/** Explicit fixture expectations: each override changes only its corresponding capability. */
final class PushCapabilitiesChecks {
    static void verify(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Zombie ordinary = new Zombie(EntityTypes.ZOMBIE, level);
        expect(helper, ordinary, true, true);
        expect(helper, new EntityPushOverride(level), false, true);
        expect(helper, new InheritedPushOverride(level), false, true);
        expect(helper, new VectorPushOverride(level), false, false);
        expect(helper, new AddComponentsOverride(level), false, false);
        expect(helper, new AddVectorOverride(level), false, false);
        expect(helper, new VelocityGetterOverride(level), false, false);
        expect(helper, new VelocitySetterOverride(level), false, false);
        expect(helper, new DoPushOverride(level), true, false);

        var capabilities = CollisionBehavior.of(ordinary);
        ordinary.setHealth(1);
        ordinary.noPhysics = true;
        helper.assertTrue(capabilities == CollisionBehavior.of(ordinary), "state does not recreate capabilities");
        helper.assertTrue(capabilities == CollisionBehavior.of(new Zombie(EntityTypes.ZOMBIE, level)),
                "capabilities are shared by class, not allocated per entity");
    }

    private static void expect(GameTestHelper helper, Entity entity, boolean target, boolean source) {
        var capabilities = CollisionBehavior.of(entity);
        helper.assertTrue(capabilities.batchPushTarget() == target && capabilities.batchPushSource() == source,
                "push capabilities for " + entity.getClass().getSimpleName());
    }

    private static class EntityPushOverride extends Zombie {
        EntityPushOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public void push(Entity entity) { super.push(entity); }
    }
    private static final class InheritedPushOverride extends EntityPushOverride {
        InheritedPushOverride(ServerLevel level) { super(level); }
    }
    private static final class VectorPushOverride extends Zombie {
        VectorPushOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public void push(double x, double y, double z) { super.push(x, y, z); }
    }
    private static final class AddComponentsOverride extends Zombie {
        AddComponentsOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public void addDeltaMovement(double x, double y, double z) { super.addDeltaMovement(x, y, z); }
    }
    private static final class AddVectorOverride extends Zombie {
        AddVectorOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public void addDeltaMovement(Vec3 velocity) { super.addDeltaMovement(velocity); }
    }
    private static final class VelocityGetterOverride extends Zombie {
        VelocityGetterOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public Vec3 getDeltaMovement() { return super.getDeltaMovement(); }
    }
    private static final class VelocitySetterOverride extends Zombie {
        VelocitySetterOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public void setDeltaMovement(Vec3 velocity) { super.setDeltaMovement(velocity); }
    }
    private static final class DoPushOverride extends Zombie {
        DoPushOverride(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override protected void doPush(Entity entity) { super.doPush(entity); }
    }
}
