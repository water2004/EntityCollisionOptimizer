package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team.CollisionRule;

import java.util.ArrayList;
import java.util.List;

/** Test-only geometry source for query fixtures without live Minecraft entities. */
final class IndexUpdateFixture {
    static final SpatialIndex.MetadataResolver RESOLVED = (id, fields, epoch) -> {
        throw new AssertionError("Unexpected metadata request for " + id + " fields=" + fields);
    };

    static void insert(SpatialIndex context, int id, AABB box,
                       int sectionX, int sectionY, int sectionZ) {
        context.insertEntity(id, box, SectionPos.asLong(sectionX, sectionY, sectionZ), SectionMembers.BATCH_PUSH);
    }

    static void metadata(SpatialIndex context, int id, boolean selectable, boolean passenger,
            PlayerTeam team, CollisionRule rule) {
        context.updatePushState(id, selectable, passenger);
        context.updateEntityTeam(id, team, rule, 0);
    }

    static List<Integer> intersections(SpatialIndex index, AABB box, int excluded, boolean hardOnly) {
        List<Integer> slots = new ArrayList<>();
        index.visitSections(box, section -> {
            for (int i = 0; i < section.memberCount(hardOnly); i++) {
                int member = section.memberAt(i, hardOnly);
                int slot = section.bodySlots[member];
                if (slot != excluded && section.intersects(member, box)) slots.add(slot);
            }
            return true;
        });
        return slots;
    }
}
