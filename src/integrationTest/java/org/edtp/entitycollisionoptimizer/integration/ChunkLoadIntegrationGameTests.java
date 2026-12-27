package org.edtp.entitycollisionoptimizer.integration;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** The same radius-two ticket produces entity-ticking, block-ticking and loaded-only rings. */
public final class ChunkLoadIntegrationGameTests {
    private static final int WAIT = 24;
    private static final int RADIUS = 2;
    private static final Vec3 PORTAL_VELOCITY = new Vec3(0.35, 0.15, -0.22);

    @GameTest(maxTicks = 800, padding = 48, environment = "entity_collision_optimizer:chunk_load")
    public void chunkLoadBoundaries(GameTestHelper helper) {
        Trial trial = new Trial(helper);
        var sequence = helper.startSequence()
                .thenExecute(() -> trial.guard(trial::begin))
                .thenWaitUntil(trial::ready)
                .thenExecute(() -> trial.guard(trial::populate));
        for (int step = 0; step < WAIT; step++) {
            int tick = step;
            sequence.thenIdle(1).thenExecute(() -> trial.observe(tick));
        }
        sequence.thenExecute(() -> trial.guard(trial::finish));
        helper.runBeforeTestEnd(trial::close);
    }

    private static final class Trial {
        private final GameTestHelper helper;
        private final ServerLevel overworld;
        private final List<Runnable> cleanup = new ArrayList<>();
        private final ChunkEntityTrace trace = new ChunkEntityTrace();
        private final ChunkFixtureBlocks blocks = new ChunkFixtureBlocks();
        private final ChunkPos strong = new ChunkPos(80, 80);
        private final ChunkPos weak = new ChunkPos(81, 80);
        private final ChunkPos loaded = new ChunkPos(82, 80);
        private final ChunkPos netherDest = new ChunkPos(80, 84);
        private final ChunkPos portalSource = new ChunkPos(80, 88);
        private int nextItemId = 3_000_000;
        private boolean finished;
        private ItemEntity weakItem;
        private ItemEntity strongItem;
        private ItemEntity boundaryItem;
        private ItemEntity unloadItem;
        private ItemEntity returningItem;
        private ItemEntity loadedItem;
        private ItemEntity wallItem;
        private ItemEntity boatItem;
        private Entity weakBoat;
        private Entity portalEntity;
        private BlockPos lamp;
        private BlockPos idleLamp;

        private Trial(GameTestHelper helper) {
            this.helper = helper;
            this.overworld = helper.getLevel();
        }

        private void begin() {
            force(overworld, strong);
            force(overworld, portalSource);
            force(nether(), netherDest);
        }

        private void guard(Runnable action) {
            if (finished) return;
            try { action.run(); }
            catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        private void force(ServerLevel level, ChunkPos chunk) {
            ServerChunkCache chunks = level.getChunkSource();
            CompletableFuture<?> loaded = chunks.addTicketAndLoadWithRadius(TicketType.FORCED, chunk, RADIUS);
            cleanup.add(() -> chunks.removeTicketWithRadius(TicketType.FORCED, chunk, RADIUS));
            level.getServer().managedBlock(loaded::isDone);
            loaded.join();
        }

        private ServerLevel nether() {
            ServerLevel nether = overworld.getServer().getLevel(Level.NETHER);
            helper.assertTrue(nether != null, "nether");
            return nether;
        }

        private void ready() {
            if (finished) return;
            helper.assertTrue(overworld.getChunkSource().getChunkNow(strong.x(), strong.z()) != null, "strong chunk");
            helper.assertTrue(overworld.getChunkSource().getChunkNow(weak.x(), weak.z()) != null, "weak chunk");
            helper.assertTrue(overworld.getChunkSource().getChunkNow(loaded.x(), loaded.z()) != null, "loaded chunk");
            helper.assertTrue(nether().getChunkSource().getChunkNow(netherDest.x(), netherDest.z()) != null,
                    "nether dest");
            helper.assertTrue(nether().isPositionEntityTicking(netherDest.getWorldPosition()),
                    "nether destination entity ticking ready");
            helper.assertTrue(overworld.isPositionEntityTicking(portalSource.getWorldPosition()),
                    "portal source ready");
            BlockPos strongPos = strong.getWorldPosition().offset(8, 70, 8);
            BlockPos weakPos = weak.getWorldPosition().offset(8, 70, 8);
            BlockPos loadedPos = loaded.getWorldPosition().offset(8, 70, 8);
            helper.assertTrue(overworld.shouldTickBlocksAt(weakPos), "weak chunk must block-tick");
            helper.assertTrue(!overworld.isPositionEntityTicking(weakPos), "weak chunk must not entity-tick");
            helper.assertTrue(overworld.isPositionEntityTicking(strongPos), "strong chunk must entity-tick");
            helper.assertTrue(!overworld.shouldTickBlocksAt(loadedPos),
                    "loaded-without-tick chunk must not block-tick");
        }

        private void populate() {
            cleanup.add(blocks::close);
            lamp = platform(overworld, weak, 4, 4);
            idleLamp = platform(overworld, loaded, 4, 4);
            powerRepeater(lamp);
            powerRepeater(idleLamp);
            strongItem = item(strong, 8.5, 8.0, 8.5, Vec3.ZERO);
            weakItem = item(weak, 8.5, 8.0, 8.5, Vec3.ZERO);
            boundaryItem = item(strong, 15.4, 3.0, 8.5, new Vec3(0.45, 0.0, 0.0));
            unloadItem = item(weak, 15.8, 3.0, 8.5, new Vec3(0.45, 0.0, 0.0));
            returningItem = item(weak, 0.1, 5.0, 12.5, new Vec3(-0.3, 0.0, 0.0));
            loadedItem = item(loaded, 8.5, 8.0, 8.5, new Vec3(0.2, 0.1, 0.0));
            blocks.set(overworld, weak.getWorldPosition().offset(0, 73, 3), Blocks.STONE.defaultBlockState(), 3);
            wallItem = item(strong, 15.4, 3.2, 3.5, new Vec3(0.45, 0, 0));
            wallItem.setNoGravity(true);
            weakBoat = EntityTypes.OAK_BOAT.create(overworld, EntitySpawnReason.COMMAND);
            helper.assertTrue(weakBoat != null, "weak boat fixture");
            weakBoat.setPos(block(weak, 0.5, 3, 10.5));
            weakBoat.setNoGravity(true);
            helper.assertTrue(overworld.addFreshEntity(weakBoat), "spawn weak boat");
            cleanup.add(weakBoat::discard);
            boatItem = item(strong, 15.2, 3.2, 10.5, new Vec3(0.45, 0, 0));
            boatItem.setNoGravity(true);
            portal();
        }

        private void observe(int tick) {
            guard(() -> {
                ready();
                if (tick == 8) {
                    // Piston displacement may move an entity that is not autonomously
                    // ticking. Exercise reactivation and entry into the level-33 ring.
                    returningItem.move(MoverType.PISTON, new Vec3(-0.5, 0, 0));
                    unloadItem.move(MoverType.PISTON, new Vec3(0.5, 0, 0));
                }
                trace.record(strongItem, weakItem, boundaryItem, unloadItem, returningItem,
                        loadedItem, wallItem, boatItem, weakBoat, portalEntity);
            });
        }

        private void portal() {
            ServerLevel nether = nether();
            Vec3 destination = block(netherDest, 8.5, 4.0, 8.5);
            blocks.room(nether, netherDest);
            // A return teleport adds destination tickets. Keep those tickets away
            // from the strong/weak/loaded rings whose levels are under test.
            blocks.room(overworld, portalSource);
            DimensionTransfers.record(helper, trace, overworld, nether,
                    block(portalSource, 8.5, 0, 8.5), block(netherDest, 8.5, 0, 8.5));
            ItemEntity projectile = item(strong, 4.5, 4.0, 4.5, PORTAL_VELOCITY);
            Entity teleported = projectile.teleport(new TeleportTransition(
                    nether, destination, PORTAL_VELOCITY, 0.0F, 0.0F, Set.of(), TeleportTransition.DO_NOTHING));
            helper.assertTrue(teleported != null, "portal teleport");
            portalEntity = teleported;
            if (teleported != projectile) cleanup.add(teleported::discard);
            helper.assertTrue(teleported.getDeltaMovement().distanceToSqr(PORTAL_VELOCITY) <= 1e-24,
                    "portal must preserve momentum");
            trace.recordTransfer(projectile, teleported);
        }

        private void finish() {
            double edge = weak.getWorldPosition().getX();
            helper.assertTrue(powered(lamp), "weak-load redstone must run");
            helper.assertTrue(!powered(idleLamp), "loaded-without-tick redstone must not run");
            helper.assertTrue(weakItem.getY() > strongItem.getY() + 1.0,
                    "weak item stays frozen while strong item falls");
            helper.assertTrue(boundaryItem.getX() >= edge
                            && boundaryItem.tickCount > 0 && boundaryItem.tickCount < WAIT,
                    "entity must stop ticking after entering the weak chunk");
            helper.assertTrue(returningItem.getX() < edge && returningItem.tickCount > 0,
                    "weak-to-strong piston displacement must reactivate entity ticking");
            helper.assertTrue(unloadItem.getX() >= edge + 16 && unloadItem.tickCount == 0,
                    "weak-to-loaded displacement must cross the boundary without ticking");
            helper.assertValueEqual(loadedItem.tickCount, 0, "loaded-only entity remains frozen");
            helper.assertTrue(wallItem.getX() > edge - 0.6 && wallItem.getX() < edge,
                    "strong entity must collide with weak chunk block");
            helper.assertTrue(boatItem.getX() > edge - 0.8 && boatItem.getX() < edge,
                    "strong entity must collide with non-ticking boat");
            helper.assertValueEqual(weakBoat.tickCount, 0, "weak collision target must not tick");
            CrossProcessTrace.verify(helper, "chunk-load", trace.bytes());
            close();
            helper.succeed();
        }

        private BlockPos platform(ServerLevel level, ChunkPos chunk, int localX, int localZ) {
            BlockPos origin = chunk.getWorldPosition().offset(localX, 70, localZ);
            for (int dx = -1; dx <= 2; dx++) {
                for (int dz = -1; dz <= 4; dz++) {
                    blocks.set(level, origin.offset(dx, -1, dz), Blocks.STONE.defaultBlockState(), 3);
                    blocks.set(level, origin.offset(dx, 0, dz), Blocks.AIR.defaultBlockState(), 3);
                    blocks.set(level, origin.offset(dx, 1, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
            return origin;
        }

        private void powerRepeater(BlockPos origin) {
            blocks.set(overworld, origin, Blocks.REDSTONE_BLOCK.defaultBlockState(), 3);
            blocks.set(overworld, origin.relative(Direction.SOUTH), Blocks.REPEATER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                    .setValue(BlockStateProperties.DELAY, 4), 3);
            blocks.set(overworld, origin.relative(Direction.SOUTH, 2), Blocks.REPEATER.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                    .setValue(BlockStateProperties.DELAY, 4), 3);
            BlockPos lampPos = origin.relative(Direction.SOUTH, 3);
            blocks.set(overworld, lampPos, Blocks.REDSTONE_LAMP.defaultBlockState(), 3);
        }

        private boolean powered(BlockPos origin) {
            BlockState lampState = overworld.getBlockState(origin.relative(Direction.SOUTH, 3));
            return lampState.is(Blocks.REDSTONE_LAMP) && lampState.getValue(BlockStateProperties.LIT);
        }

        private ItemEntity item(ChunkPos chunk, double localX, double localY, double localZ, Vec3 velocity) {
            Vec3 position = block(chunk, localX, localY, localZ);
            ItemEntity entity = new ItemEntity(overworld, position.x, position.y, position.z,
                    new ItemStack(Items.STONE));
            // Grounded items stagger low-speed movement by (tickCount + id) % 4.
            entity.setId(nextItemId++);
            entity.setNeverPickUp();
            entity.setUnlimitedLifetime();
            entity.setNoGravity(false);
            entity.setDeltaMovement(velocity);
            entity.setPos(position);
            entity.setOldPosAndRot();
            helper.assertTrue(overworld.addFreshEntity(entity), "spawn item");
            cleanup.add(entity::discard);
            return entity;
        }

        private static Vec3 block(ChunkPos chunk, double localX, double localY, double localZ) {
            BlockPos origin = chunk.getWorldPosition();
            return new Vec3(origin.getX() + localX, 70 + localY, origin.getZ() + localZ);
        }

        private void close() {
            finished = true;
            cleanup.reversed().forEach(Runnable::run);
            cleanup.clear();
        }
    }
}
