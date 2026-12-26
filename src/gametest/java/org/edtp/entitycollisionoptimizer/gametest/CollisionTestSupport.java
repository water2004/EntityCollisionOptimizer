package org.edtp.entitycollisionoptimizer.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class CollisionTestSupport {
    private CollisionTestSupport() {
    }

    static void assertEntityOutcomeMatches(
            GameTestHelper helper,
            Entity vanilla,
            Entity accelerated,
            String scenario
    ) {
        assertVectorEqual(
                helper,
                accelerated.getDeltaMovement(),
                vanilla.getDeltaMovement(),
                scenario + " delta movement"
        );
        helper.assertValueEqual(accelerated.isAlive(), vanilla.isAlive(), scenario + " alive state");
        if (vanilla instanceof LivingEntity vanillaLiving
                && accelerated instanceof LivingEntity acceleratedLiving) {
            helper.assertValueEqual(
                    acceleratedLiving.getHealth(),
                    vanillaLiving.getHealth(),
                    scenario + " health"
            );
        }
    }

    static void assertVectorEqual(
            GameTestHelper helper,
            Vec3 actual,
            Vec3 expected,
            String scenario
    ) {
        helper.assertTrue(
                expected.distanceToSqr(actual) <= 1.0E-24,
                scenario + ": expected=" + expected + ", actual=" + actual
        );
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    static Entity spawnEntity(
            GameTestHelper helper,
            EntityType<? extends Entity> type,
            Vec3 position
    ) {
        ensureEntityTicks(helper, position);
        Entity entity = helper.spawn((EntityType) type, position);
        entity.setNoGravity(true);
        entity.setPermanentlyInvulnerable(false);
        entity.setSilent(true);
        if (entity instanceof Mob mob) {
            mob.setNoAi(true);
            mob.setPersistenceRequired();
        }
        return entity;
    }

    static Zombie spawnZombie(GameTestHelper helper, Vec3 position) {
        ensureEntityTicks(helper, position);
        Zombie zombie = helper.spawnWithNoFreeWill(EntityTypes.ZOMBIE, position);
        zombie.setNoGravity(true);
        zombie.setPermanentlyInvulnerable(true);
        zombie.setSilent(true);
        zombie.setPersistenceRequired();
        return zombie;
    }

    static List<Entity> fillSectionOutsideQuery(GameTestHelper helper, Entity anchor, AABB query) {
        SectionPos section = SectionPos.of(anchor);
        Vec3 outside = null;
        for (double y : new double[]{.5, 15.5}) {
            Vec3 point = new Vec3(section.minBlockX() + .5, section.minBlockY() + y, section.minBlockZ() + .5);
            if (!new AABB(point.x - .5, point.y, point.z - .5, point.x + .5, point.y + 2, point.z + .5).intersects(query)) {
                outside = point;
                break;
            }
        }
        helper.assertTrue(outside != null, "dense routing fixture needs space outside the query");
        List<Entity> padding = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            Entity entity = spawnEntity(helper, EntityTypes.ARMOR_STAND, new Vec3(2, 2, 2));
            entity.setPos(outside);
            padding.add(entity);
        }
        return padding;
    }

    static void ensureEntityTicks(GameTestHelper helper, Vec3 position) {
        ensureEntityTicks(helper, BlockPos.containing(helper.absoluteVec(position)));
    }

    static void ensureEntityTicks(GameTestHelper helper, BlockPos block) {
        // 26.3 living entities are unpushable outside entity-ticking chunks. Some
        // fixtures extend beyond the empty structure's automatically forced area.
        var level = helper.getLevel();
        if (level.isPositionEntityTicking(block)) return;
        level.setChunkForced(block.getX() >> 4, block.getZ() >> 4, true);
        level.getChunkAt(block);
        long deadline = System.nanoTime() + 30_000_000_000L;
        level.getServer().managedBlock(() -> level.isPositionEntityTicking(block) || System.nanoTime() >= deadline);
        helper.assertTrue(level.isPositionEntityTicking(block), "collision fixture chunk must tick entities");
    }

    @SuppressWarnings("removal")
    static ServerPlayer spawnPlayer(GameTestHelper helper, Vec3 position) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        Vec3 absolutePosition = helper.absoluteVec(position);
        player.teleportTo(absolutePosition.x, absolutePosition.y, absolutePosition.z);
        return player;
    }

    static ServerPlayer spawnMockServerPlayer(
            GameTestHelper helper,
            Vec3 position,
            GameType gameType
    ) {
        UUID playerId = UUID.randomUUID();
        ServerPlayer player = new ServerPlayer(
                helper.getLevel().getServer(),
                helper.getLevel(),
                new GameProfile(playerId, "ar-test-" + playerId.toString().substring(0, 8)),
                ClientInformation.createDefault()
        );
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(player.getGameProfile(), false);
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        helper.getLevel().getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.connection.handleAcceptPlayerLoad(new net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket());
        player.setGameMode(gameType);
        Vec3 absolutePosition = helper.absoluteVec(position);
        player.teleportTo(absolutePosition.x, absolutePosition.y, absolutePosition.z);
        return player;
    }

    static void zeroVelocities(List<? extends Entity> entities) {
        for (Entity entity : entities) {
            entity.setDeltaMovement(Vec3.ZERO);
        }
    }

    static List<Vec3> velocities(List<? extends Entity> entities) {
        List<Vec3> result = new ArrayList<>(entities.size());
        for (Entity entity : entities) {
            result.add(entity.getDeltaMovement());
        }
        return result;
    }

    static Set<Entity> identitySet(List<? extends Entity> entities) {
        Set<Entity> result = Collections.newSetFromMap(new IdentityHashMap<>());
        result.addAll(entities);
        return result;
    }

    static long seedWhoseNextIntSucceeds(LivingEntity entity, int bound) {
        for (long seed = 0; seed < 10_000; seed++) {
            entity.getRandom().setSeed(seed);
            if (entity.getRandom().nextInt(bound) == 0) {
                return seed;
            }
        }
        throw new IllegalStateException("Could not find a deterministic random seed for bound " + bound);
    }

    static long seedWhoseNextIntFails(LivingEntity entity, int bound) {
        for (long seed = 0; seed < 10_000; seed++) {
            entity.getRandom().setSeed(seed);
            if (entity.getRandom().nextInt(bound) != 0) {
                return seed;
            }
        }
        throw new IllegalStateException("Could not find a deterministic failing random seed for bound " + bound);
    }
}
