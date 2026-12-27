package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;

/** Root callback and identity checks, independent of query metadata. */
public final class PushRootChecks {
    private PushRootChecks() {}

    public static void verify(GameTestHelper helper) {
        independentRidingBranches(helper);
        RootProbe source = new RootProbe(helper.getLevel());
        RootProbe vehicle = new RootProbe(helper.getLevel());
        try (var bodies = new CollisionStateTable(new SpatialIndex())) {
            int sourceSlot = BodyFixture.bind(bodies, source);
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[sourceSlot] == source, "self root");
            helper.assertValueEqual(source.rootReads, 1, "self root callback is preserved");

            source.root = vehicle;
            bodies.invalidatePushState(sourceSlot);
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[sourceSlot] == vehicle, "custom root without a passenger flag");
            helper.assertValueEqual(source.rootReads, 2, "custom root callback is preserved");
            helper.assertValueEqual(bodies.size(), 1, "root identity requires no additional slot");

            source.root = source;
            bodies.invalidatePushState(sourceSlot);
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[sourceSlot] == source, "return to self clears the previous root");

            source.onRoot = () -> {
                source.root = vehicle;
                bodies.index.blocksChanged();
                bodies.pushStates.refresh();
            };
            bodies.invalidatePushState(sourceSlot);
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[sourceSlot] == vehicle,
                    "an outer callback cannot overwrite the root published by a nested refresh");
        }
    }

    private static void independentRidingBranches(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        RootProbe unrelated = new RootProbe(level);
        Zombie rider = new Zombie(EntityTypes.ZOMBIE, level);
        Zombie vehicle = new Zombie(EntityTypes.ZOMBIE, level);
        Zombie root = new Zombie(EntityTypes.ZOMBIE, level);
        try (var bodies = new CollisionStateTable(new SpatialIndex())) {
            BodyFixture.bind(bodies, unrelated);
            int slot = BodyFixture.bind(bodies, rider);
            bodies.pushStates.refresh();
            int reads = unrelated.rootReads;
            helper.assertTrue(rider.startRiding(vehicle, true, true), "mount rider");
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[slot] == vehicle, "direct mount changes the root");
            helper.assertTrue(vehicle.startRiding(root, true, true), "mount ancestor");
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[slot] == root, "an ancestor change reaches the rider");
            vehicle.stopRiding();
            bodies.pushStates.refresh();
            helper.assertTrue(bodies.columns.root[slot] == vehicle, "detaching the ancestor restores the root");
            helper.assertValueEqual(unrelated.rootReads, reads, "unrelated roots remain cached");
        } finally {
            rider.stopRiding();
            vehicle.stopRiding();
        }
    }

    private static final class RootProbe extends Zombie {
        Entity root;
        int rootReads;
        Runnable onRoot;
        RootProbe(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public Entity getRootVehicle() {
            rootReads++;
            Entity result = root == null ? this : root;
            Runnable callback = onRoot;
            onRoot = null;
            if (callback != null) callback.run();
            return result;
        }
    }
}
