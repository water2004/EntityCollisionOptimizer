package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team.CollisionRule;

/** Test-only geometry source for query fixtures without live Minecraft entities. */
final class IndexUpdateFixture {
    private static final AABB EMPTY = new AABB(0, 0, 0, 0, 0, 0);

    static final SpatialIndex.MetadataResolver RESOLVED = (id, fields, epoch) -> {
        throw new AssertionError("Unexpected metadata request for " + id + " fields=" + fields);
    };

    static void initialize(SpatialIndex context, int count) {
        for (int id = 0; id < count; id++) {
            insert(context, id, EMPTY, 0, 0, 0);
        }
    }

    static void insert(SpatialIndex context, int id, AABB box,
                       int sectionX, int sectionY, int sectionZ) {
        context.insertEntity(id, box, SectionPos.asLong(sectionX, sectionY, sectionZ), false, false);
    }

    static void update(SpatialIndex context, int id, AABB box,
                       int sectionX, int sectionY, int sectionZ,
                       boolean selectable, boolean passenger,
                       boolean vanillaEntityPush, boolean allowsDeferredVelocityWrites,
                       PlayerTeam team, CollisionRule rule,
                       boolean hardCollidable) {
        context.updateEntityBounds(id, box);
        context.updateEntityState(id, selectable, passenger,
                vanillaEntityPush && allowsDeferredVelocityWrites, hardCollidable);
        context.updateEntityTeam(id, team, rule, 0);
        context.updateEntitySection(id, SectionPos.asLong(sectionX, sectionY, sectionZ));
    }

    static void metadata(SpatialIndex context, int id,
                         boolean selectable, boolean passenger,
                         boolean vanillaEntityPush, boolean allowsDeferredVelocityWrites,
                         PlayerTeam team, CollisionRule rule,
                         boolean hardCollidable) {
        context.updateEntityState(id, selectable, passenger,
                vanillaEntityPush && allowsDeferredVelocityWrites, hardCollidable);
        context.updateEntityTeam(id, team, rule, 0);
    }
}
