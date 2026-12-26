package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySectionStorage;

/** A level and its section storage share one collision index for their entire lifetime. */
public interface CollisionAccess {
    LevelCollisions eco$collisions();

    static LevelCollisions of(ServerLevel level) {
        return ((CollisionAccess) level).eco$collisions();
    }

    static LevelCollisions of(Entity entity) {
        return of((ServerLevel) entity.level());
    }

    interface Storage {
        void eco$bindCollisions(LevelCollisions collisions);
    }

    static void bind(EntitySectionStorage<Entity> storage, LevelCollisions collisions) {
        ((Storage) storage).eco$bindCollisions(collisions);
        // Include sections already accessible during construction. Tracking callbacks own later changes.
        for (long chunk : storage.getAllChunksWithExistingSections()) {
            storage.getExistingSectionsInChunk(chunk)
                .filter(section -> section.getStatus().isAccessible())
                .forEach(section -> section.getEntities().forEach(collisions::addEntity));
        }
    }
}
