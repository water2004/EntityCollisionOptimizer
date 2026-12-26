package org.edtp.entitycollisionoptimizer.collision;

import org.edtp.entitycollisionoptimizer.collision.entity.IndexedEntity;

/** Entity-local invalidation and the current level index entry. */
public interface CollisionCacheState {
    int PUSHABLE = 1;
    int VEHICLE = 2;
    int PASSENGER = 4;
    int SLEEPING = 8;
    int NO_PHYSICS = 16;

    long eco$collisionRevision();

    /** Null until the entity enters an accessible section. */
    IndexedEntity eco$indexEntry();

    void eco$setIndexEntry(IndexedEntity entry);

    void eco$invalidateCollisionCache();
}
