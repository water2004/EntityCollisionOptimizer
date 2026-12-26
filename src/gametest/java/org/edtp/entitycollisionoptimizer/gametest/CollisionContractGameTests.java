package org.edtp.entitycollisionoptimizer.gametest;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.edtp.entitycollisionoptimizer.EntityCollisionOptimizer;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionStateTableChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.HardQueryChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.IndexPublicationChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.IndexUpdateChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.MetadataRefreshChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.MovementBoundsChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.MovementPublicationChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.MovementReentryChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.PositionMirrorChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.PushBatchLeaseChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.PushQueryChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.PushRootChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.SectionOrderChecks;
import org.edtp.entitycollisionoptimizer.collision.entity.VerticalIndexChecks;

/** Deterministic component and contract checks that may inspect optimizer internals. */
public final class CollisionContractGameTests {
    @GameTest(maxTicks = 100)
    public void indexPublicationDoesNotLoadChunks(GameTestHelper helper) {
        IndexPublicationChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void piglinConversionLifecycle(GameTestHelper helper) {
        Piglin piglin = helper.spawn(EntityTypes.PIGLIN, new Vec3(1.5, 2.0, 1.5));
        piglin.setTimeInOverworld(300);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(piglin.isRemoved(), "piglin must complete its overworld conversion");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 20)
    public void zombieDrownedConversionLifecycle(GameTestHelper helper) {
        helper.setBlock(1, 2, 1, Blocks.WATER);
        helper.setBlock(1, 3, 1, Blocks.WATER);
        Zombie zombie = helper.spawn(EntityTypes.ZOMBIE, new Vec3(1.5, 2.0, 1.5));
        zombie.setNoGravity(true);
        zombie.setInWaterTime(600);
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(zombie.isUnderWaterConverting(), "submerged zombie must start conversion");
            zombie.setConversionTime(0);
        });
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(zombie.isRemoved(), "zombie must complete its drowned conversion");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 20)
    public void hoglinConversionLifecycle(GameTestHelper helper) {
        Hoglin hoglin = helper.spawn(EntityTypes.HOGLIN, new Vec3(1.5, 2.0, 1.5));
        hoglin.setTimeInOverworld(300);
        helper.runAfterDelay(5, () -> {
            helper.assertTrue(hoglin.isRemoved(), "hoglin must complete its overworld conversion");
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void emptyWorldSpawnQuery(GameTestHelper helper) {
        HardQueryChecks.emptyWorld(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void movementContract(GameTestHelper helper) {
        MovementShortCircuitChecks.verify(helper);
        MovementClippingParity.edges(helper);
        SingleCellParity.verify(helper);
        MovementPublicationChecks.verify(helper);
        MovementBoundsChecks.verify(helper);
        org.edtp.entitycollisionoptimizer.collision.blocks.BlockMaskScanChecks.verify(helper);
        MovementReentryChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void positionWriteParity(GameTestHelper helper) {
        PositionWriteParity.verify(helper);
        PositionMirrorChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void pushQueryContract(GameTestHelper helper) {
        PushQueryChecks.verify(helper);
        VerticalIndexChecks.verify(helper);
        HardQueryChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void sharedIndexPublicationContract(GameTestHelper helper) {
        IndexUpdateChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void orderedIndexParity(GameTestHelper helper) {
        OrderedCandidateParity.verify(helper);
        SectionOrderChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void sharedBodyStateParity(GameTestHelper helper) {
        BodyFieldConsumerCoverage.verify();
        SyncStateParity.verify(helper);
        PushStateParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void pushRunParity(GameTestHelper helper) {
        PushRunParity.verify(helper);
        PushRunBoundaryParity.verify(helper);
        PersistentBodyParity.verify(helper);
        AuthoritativeVelocityParity.verify(helper);
        CollisionStateTableChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void pushBatchReleaseOwnership(GameTestHelper helper) throws ReflectiveOperationException {
        PushBatchLeaseChecks.release(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void pushBatchOwnership(GameTestHelper helper) throws ReflectiveOperationException {
        PushBatchLeaseChecks.pushRun(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void playerInteractions(GameTestHelper helper) {
        PlayerInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void mixedEntityInteractions(GameTestHelper helper) {
        MixedEntityInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void thrownProjectiles(GameTestHelper helper) {
        ProjectileInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void explosionInteractions(GameTestHelper helper) {
        ExplosionInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void tntCannonInteractions(GameTestHelper helper) {
        TntCannonParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void machineClearances(GameTestHelper helper) {
        MachineClearanceParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void fluidInteractions(GameTestHelper helper) {
        FluidInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void irregularInteractions(GameTestHelper helper) {
        IrregularMovementParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void surfaceInteractions(GameTestHelper helper) {
        SurfaceInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void pistonInteractions(GameTestHelper helper) {
        PistonInteractionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void liveTeamContract(GameTestHelper helper) {
        CollisionContractParity.teams(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void metadataReentryContract(GameTestHelper helper) {
        MetadataRefreshChecks.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void orderedEntityContract(GameTestHelper helper) {
        CollisionContractParity.order(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void entitySectionQueryContract(GameTestHelper helper) {
        EntityQueryParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void lithiumPushableQueryContract(GameTestHelper helper) {
        LithiumPushableQueryParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void canonicalVelocityContract(GameTestHelper helper) {
        CollisionContractParity.visibility(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void orderedBlockShapes(GameTestHelper helper) {
        BlockShapeParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void blockIntersectionContract(GameTestHelper helper) {
        BlockIntersectionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void blockMovementParity(GameTestHelper helper) {
        BlockMovementParity.verify(helper);
        StepEntityCollisionParity.verify(helper);
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void impulseObservationParity(GameTestHelper helper) {
        PushCapabilitiesChecks.verify(helper);
        PushRootChecks.verify(helper);
        CollisionImpulseParity.verify(helper);
        ImpulseParity.verify(helper);
        PushBatchParity.verify(helper);
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_PARITY_RESULT velocity_observations=5 kernel_bitwise_pairs=225 arithmetic_sequences=4 nested_batches=2 sleep_phases=3 result=passed"
        );
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void lowDensityVanillaParity(GameTestHelper helper) {
        CollisionParity.verifyLowDensity(helper);
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_PARITY_RESULT density=low dispatch_pairs=34 state_transitions=11 repeated_frames=4 result=passed"
        );
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void mediumDensityVanillaParity(GameTestHelper helper) {
        CollisionParity.verifyMediumDensity(helper);
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_PARITY_RESULT density=medium groups=2 entity_counts=20,24 result=passed"
        );
        helper.succeed();
    }

    @GameTest(maxTicks = 200, padding = 48)
    public void concurrentLevelIsolation(GameTestHelper helper) {
        CollisionParity.verifyConcurrentLevelIsolation(helper);
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_PARITY_RESULT dimensions=3 concurrent_queries=13500 push_batches=4500 result=passed"
        );
        helper.succeed();
    }

    @GameTest(maxTicks = 800, padding = 48, environment = "entity_collision_optimizer:chunk_load")
    public void chunkLoadBoundaries(GameTestHelper helper) {
        ChunkLoadParity.verify(helper);
    }

    @GameTest(maxTicks = 400, padding = 48, environment = "entity_collision_optimizer:chunk_load")
    public void entityTickingPushability(GameTestHelper helper) {
        EntityTickingPushabilityParity.verify(helper);
    }
}
