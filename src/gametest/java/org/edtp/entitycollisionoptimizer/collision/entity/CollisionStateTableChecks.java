package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.collision.CollisionBodyAccess;


/** Table lifetime checks complement end-to-end vanilla oracles; no production diagnostic counters. */
public final class CollisionStateTableChecks {
    public static void verify(GameTestHelper helper) {
        SerialBodyAccessChecks.verify(helper);
        try (var table = new CollisionStateTable(new SpatialIndex())) {
            Entity first = new Zombie(helper.getLevel()), second = new Zombie(helper.getLevel());
            first.setPos(1, 2, 3);
            second.setPos(4, 5, 6);
            first.setDeltaMovement(new Vec3(.125, -.0, -.25));
            helper.assertValueEqual(((CollisionBodyAccess) first).eco$boundBodySlot(table), -1, "unbound body has no slot");
            int firstSlot = BodyFixture.bind(table, first), secondSlot = BodyFixture.bind(table, second);
            helper.assertTrue(firstSlot != secondSlot && BodyFixture.bind(table, first) == firstSlot, "persistent entity slots");
            ((CollisionBodyAccess) first).eco$bindBody(table, firstSlot);
            // The bound row is authoritative. synchronizing an already-bound body must not overwrite it.
            table.columns.vx[firstSlot] = 17.0;
            markVelocityChanged(table, firstSlot);
            helper.assertTrue(first.needsSync, "bound sync is visible before any velocity getter");
            first.needsSync = false;
            helper.assertValueEqual(BodyFixture.bind(table, first), firstSlot, "binding hit keeps the current slot");
            helper.assertTrue(table.columns.vx[firstSlot] == 17, "unchanged body reused");
            helper.assertTrue(first.getDeltaMovement().x == 17, "bound value visible without eager publication");
            first.setDeltaMovement(new Vec3(.125, -.0, -.25));
            ((CollisionBodyAccess) first).eco$bindBody(table, firstSlot);
            helper.assertTrue(table.columns.vx[firstSlot] == .125, "new reference refreshes body");
            Entity deferred = new Zombie(helper.getLevel());
            int deferredSlot = BodyFixture.bind(table, deferred);
            table.borrow();
            try {
                table.retire(deferredSlot);
                helper.assertTrue(table.borrowedEntity(deferredSlot) == deferred, "borrowed slot is not released or reused");
                table.borrow();
                try {
                    table.retire(firstSlot);
                    helper.assertValueEqual(BodyFixture.bind(table, first), firstSlot,
                            "binding an owned body cancels its deferred retirement");
                } finally { table.release(); }
                int oldCapacity = table.columns.entities.length;
                for (int i = 0; i <= oldCapacity; i++) BodyFixture.bind(table, new Zombie(helper.getLevel()));
                helper.assertTrue(table.columns.entities.length > oldCapacity, "table actually grows");
                helper.assertTrue(table.columns.vx[firstSlot] == .125, "growth preserves body contents");
                helper.assertTrue(BodyFixture.bind(table, first) == firstSlot, "growth preserves IDs");
                helper.assertTrue(!first.needsSync, "growth preserves consumed sync");
            } finally { table.release(); }
            helper.assertTrue(!table.bound(deferredSlot), "release applies the deferred retirement");
            helper.assertTrue(table.bound(firstSlot), "cancelled retirement survives the outer lease release");
            helper.assertValueEqual(((CollisionBodyAccess) deferred).eco$boundBodySlot(table), -1,
                    "retirement clears the entity binding");
            Entity reused = new Zombie(helper.getLevel());
            helper.assertValueEqual(BodyFixture.bind(table, reused), deferredSlot, "retired slot reused by another entity");
            int rebound = BodyFixture.bind(table, deferred);
            helper.assertTrue(rebound != deferredSlot && table.borrowedEntity(deferredSlot) == reused,
                    "rebound body never returns another entity's recycled slot");
            table.columns.vx[firstSlot] = 19.0;
            markVelocityChanged(table, firstSlot);
            table.retire(firstSlot);
            helper.assertTrue(first.getDeltaMovement().x == 19, "retire preserves an unobserved bound velocity");
            helper.assertTrue(first.needsSync, "retire preserves pending bound sync");
            int replacement = BodyFixture.bind(table, first);
            ((CollisionBodyAccess) first).eco$bindBody(table, replacement);
            helper.assertTrue(table.columns.x[replacement] == first.getX(), "reused slot refreshed");
            helper.assertTrue(table.borrowedEntity(secondSlot) == second, "retire leaves other slots untouched");
        }
        verifyOwnershipTransfer(helper);
        verifyTracking(helper);
    }

    private static void verifyTracking(GameTestHelper helper) {
        try (var table = new CollisionStateTable(new SpatialIndex())) {
            Entity original = new Zombie(helper.getLevel()), replacement = new Zombie(helper.getLevel());
            int slot = table.startTracking(original);
            helper.assertTrue(!table.bound(slot), "registration leaves push state lazy");
            helper.assertValueEqual(BodyFixture.bind(table, original), slot, "query and push use one slot");
            table.borrow();
            try {
                table.retire(slot);
                helper.assertValueEqual(table.trackedSlot(original), -1, "retired membership ends immediately");
                helper.assertTrue(table.startTracking(replacement) != slot, "held slot cannot be reused");
                helper.assertTrue(table.borrowedEntity(slot) == original, "batch retains original entity");
                helper.assertValueEqual(table.startTracking(original), slot, "same entity retains its row on reentry");
                for (int i = 0; i < 300; i++) table.startTracking(new Zombie(helper.getLevel()));
            } finally { table.release(); }
            helper.assertValueEqual(table.trackedSlot(original), slot, "reentry cancels retirement across growth");
            table.retire(slot);
            helper.assertValueEqual(table.startTracking(new Zombie(helper.getLevel())), slot, "released slot is reusable");
            helper.assertTrue(!table.bound(slot), "reused slot starts unbound");
        }
    }

    private static void verifyOwnershipTransfer(GameTestHelper helper) {
        Entity entity = new Zombie(helper.getLevel());
        var access = (CollisionBodyAccess) entity;
        try (var former = new CollisionStateTable(new SpatialIndex()); var current = new CollisionStateTable(new SpatialIndex())) {
            int oldSlot = BodyFixture.bind(former, entity), slot = BodyFixture.bind(current, entity);
            helper.assertValueEqual(oldSlot, slot, "fixture uses equal numeric slots in different tables");
            helper.assertValueEqual(access.eco$boundBodySlot(former), -1, "slot lookup is owner-qualified");
            helper.assertValueEqual(access.eco$boundBodySlot(current), slot, "current owner exposes its slot");
            helper.assertValueEqual(BodyFixture.bind(former, entity), oldSlot, "transfer reuses the former table's retained slot");
            former.columns.vx[oldSlot] = 23.0;
            markVelocityChanged(former, oldSlot);
            helper.assertValueEqual(BodyFixture.bind(current, entity), slot, "transfer back restores the current table's slot");
            helper.assertTrue(current.velocity(slot).x == 23, "rebind reads the former table owner");
            helper.assertTrue(entity.needsSync, "rebind preserves pending sync");
            current.columns.vx[slot] = 29.0;
            markVelocityChanged(current, slot);
            entity.needsSync = false;
            former.retire(oldSlot);
            helper.assertTrue(entity.getDeltaMovement().x == 29, "former owner cannot detach current owner");
            helper.assertTrue(!entity.needsSync, "former owner cannot republish consumed sync");
            current.columns.vx[slot] = 31.0;
            markVelocityChanged(current, slot);
        }
        helper.assertTrue(entity.getDeltaMovement().x == 31, "closing table preserves unobserved bound velocity");
        helper.assertTrue(entity.needsSync, "closing table preserves unobserved bound sync");
        entity.setDeltaMovement(new Vec3(37, 0, 0));
        helper.assertTrue(entity.getDeltaMovement().x == 37, "detached writes do not touch freed memory");
    }

    private static void markVelocityChanged(CollisionStateTable table, int slot) {
        table.columns.velocities[slot] = null;
        table.borrowedEntity(slot).needsSync = true;
    }
}
