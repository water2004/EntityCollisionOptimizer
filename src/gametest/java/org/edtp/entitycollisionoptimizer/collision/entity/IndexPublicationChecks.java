package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;

import java.lang.reflect.Field;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Construction and bounds publication must not wait for chunks or the level's index lock. */
public final class IndexPublicationChecks {
    private IndexPublicationChecks() { }

    public static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        var collisions = new LevelCollisions();
        try {
            FutureTask<Zombie> construction = new FutureTask<>(() -> {
                Zombie entity = new Zombie(EntityTypes.ZOMBIE, level);
                entity.setPos(1, 200, 1);
                return entity;
            });
            Thread worker = Thread.ofPlatform().daemon().name("eco-worldgen-construction-test").unstarted(construction);
            Zombie entity;
            Field contextField = LevelCollisions.class.getDeclaredField("spatialIndex");
            contextField.setAccessible(true);
            var context = (SpatialIndex) contextField.get(collisions);
            synchronized (context) {
                worker.start();
                // A chunk worker must finish construction even while the level holds its collisions lock.
                entity = construction.get(3, TimeUnit.SECONDS);
            }
            var state = (CollisionCacheState) entity;
            helper.assertTrue(state.eco$indexEntry() == null, "construction must not enter the index");
            collisions.addEntity(entity);
            try {
                helper.assertTrue(state.eco$indexEntry() != null, "insertion must publish membership");
                int remoteX = 1_000_000;
                int remoteZ = 1_000_000;
                int chunkX = SectionPos.blockToSectionCoord(remoteX);
                int chunkZ = SectionPos.blockToSectionCoord(remoteZ);
                helper.assertTrue(!level.getChunkSource().hasChunk(chunkX, chunkZ), "fixture requires an unloaded chunk");
                entity.setPos(remoteX, 200, remoteZ);
                helper.assertTrue(!level.getChunkSource().hasChunk(chunkX, chunkZ),
                        "publishing indexed bounds must not load a chunk to evaluate pushability");
            } finally {
                collisions.removeEntity(entity);
            }
            helper.assertTrue(state.eco$indexEntry() == null, "removal must clear membership");
            collisions.addEntity(entity);
            helper.assertTrue(state.eco$indexEntry() != null, "reinsertion must publish membership");
            collisions.close();
            helper.assertTrue(state.eco$indexEntry() == null, "level close must clear membership");
        } catch (Exception failure) {
            throw new AssertionError("Index publication contract failed", failure);
        }
    }
}
