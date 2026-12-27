package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Construction and bounds publication must not wait for chunks or the level's index lock. */
public final class IndexPublicationChecks {
    private IndexPublicationChecks() { }

    public static void verify(GameTestHelper helper) {
        var level = helper.getLevel();
        Zombie entity;
        try {
            FutureTask<Zombie> construction = new FutureTask<>(() -> {
                Zombie created = new Zombie(EntityTypes.ZOMBIE, level);
                created.setPos(1, 200, 1);
                return created;
            });
            Thread worker = Thread.ofPlatform().daemon().name("eco-worldgen-construction-test").unstarted(construction);
            // Lock the actual level index that a construction callback would enter.
            synchronized (BodyFixture.bodies(CollisionAccess.of(level)).index) {
                worker.start();
                entity = construction.get(3, TimeUnit.SECONDS);
            }
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for entity construction", failure);
        } catch (ExecutionException | TimeoutException failure) {
            throw new AssertionError("Entity construction must complete without the level lock", failure);
        }
        var state = (CollisionCacheState) entity;
        helper.assertTrue(state.eco$indexEntry() == null, "construction must not enter the index");
        try (var collisions = new LevelCollisions(level)) {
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
        }
        helper.assertTrue(state.eco$indexEntry() == null, "level close must clear membership");
    }
}
