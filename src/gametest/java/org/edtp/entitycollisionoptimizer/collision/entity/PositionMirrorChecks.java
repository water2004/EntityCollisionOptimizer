package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.EntityCollisionOptimizer;
import org.edtp.entitycollisionoptimizer.gametest.mixin.EntityBodyTestAccess;


/** Read the shared row immediately after writes, without querying, binding again or running a push. */
public final class PositionMirrorChecks {
    public static void verify(GameTestHelper helper) {
        Entity entity = new Zombie(helper.getLevel());
        EntityBodyTestAccess fields = (EntityBodyTestAccess) entity;
        entity.setPos(1, 2, 3);
        try (var table = new CollisionStateTable(new SpatialIndex()); var next = new CollisionStateTable(new SpatialIndex())) {
            int slot = BodyFixture.bind(table, entity);
            check(helper, table, slot, entity, "initial binding");
            entity.setPosRaw(-0.0, 67.5, -13);
            helper.assertValueEqual(Double.doubleToRawLongBits(entity.getX()), Long.MIN_VALUE, "Java X preserves negative zero");
            helper.assertTrue(entity.getY() == 67.5 && entity.getZ() == -13, "all position getters read Java authority");
            helper.assertTrue(entity.position() == fields.eco$rawPosition(), "merged field reader returns the Java field");
            check(helper, table, slot, entity, "one-way publication");
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("fuji")) {
                helper.assertTrue(fujiPosition(entity) == entity.position(),
                        "Fuji's direct position reader uses Java authority");
            }
            entity.setPosRaw(4, 5, 6);
            check(helper, table, slot, entity, "raw position write");
            for (Vec3 position : new Vec3[]{new Vec3(-0.0, 0, -0.0), new Vec3(-29_999_999, 64, 29_999_999),
                    new Vec3(Math.nextDown(1.0), -64, Math.nextUp(-1.0))}) {
                fields.eco$rawPosition(position);
                helper.assertTrue(fields.eco$rawPosition() == position && entity.position() == position,
                        "raw position write preserves Java reference identity");
                check(helper, table, slot, entity, "merged accessor write");
            }
            // Bounding boxes are not position: changing one must not overwrite the other.
            entity.setBoundingBox(entity.getBoundingBox().move(100, 10, 100));
            check(helper, table, slot, entity, "independent bounding box");
            table.borrow();
            try {
                int capacity = table.columns.entities.length;
                for (int i = 0; i <= capacity; i++) BodyFixture.bind(table, new Zombie(helper.getLevel()));
                helper.assertTrue(table.columns.entities.length > capacity && table.borrowedEntity(slot) == entity, "borrowed row survives growth");
                entity.setPosRaw(7, 8, 9);
                check(helper, table, slot, entity, "write after table growth");
            } finally { table.release(); }
            int nextSlot = BodyFixture.bind(next, entity); // Transfers ownership, including its current position.
            helper.assertTrue(!table.bound(slot) && next.bound(nextSlot), "one table owns the binding");
            entity.setPosRaw(10, 11, 12);
            check(helper, next, nextSlot, entity, "write after table transfer");
            helper.assertValueEqual(table.columns.x[slot], 7.0,
                    "former table no longer receives position writes");
            table.close();
            entity.setPosRaw(13, 14, 15);
            check(helper, next, nextSlot, entity, "former clear cannot detach current owner");
            next.retire(nextSlot);
            entity.setPosRaw(16, 17, 18);
            helper.assertTrue(!next.bound(nextSlot), "retired entity stays detached");
            int reused = BodyFixture.bind(next, entity);
            helper.assertValueEqual(reused, nextSlot, "fixture reuses retired row");
            check(helper, next, reused, entity, "reused slot initializes latest position");
            next.close();
            entity.setPosRaw(19, 20, 21);
            check(helper, next, BodyFixture.bind(next, entity), entity, "disable/re-enable binding");
        }
        entity.setPosRaw(22, 23, 24);
        helper.assertTrue(entity.getX() == 22 && entity.getZ() == 24, "closed table receives no writes");
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_POSITION_MIRROR_CHECKS immediate_writes=true accessor=true growth=true transfer=true retirement=true result=passed");
    }

    private static void check(GameTestHelper helper, CollisionStateTable table, int slot, Entity entity, String label) {
        helper.assertValueEqual(Double.doubleToRawLongBits(table.columns.x[slot]),
                Double.doubleToRawLongBits(entity.getX()), "shared X " + label);
        helper.assertValueEqual(Double.doubleToRawLongBits(table.columns.z[slot]),
                Double.doubleToRawLongBits(entity.getZ()), "shared Z " + label);
    }

    private static Vec3 fujiPosition(Entity entity) {
        try {
            Class<?> helper = Class.forName("mod.fuji.core.auxiliary.minecraft.EntityHelper");
            return (Vec3) helper.getMethod("getPos", Entity.class).invoke(null, entity);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Cannot call Fuji's position reader", failure);
        }
    }
}
