package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/** A callback sees the bounds at its turn, even if an earlier callback moved the entity. */
abstract class EntityQuery implements SpatialIndex.SectionVisitor {
    private final CollisionStateTable bodies;
    private final AABB box;
    private final boolean hardOnly;
    private EntityQuery previous;
    private int position, limit;
    private Entity[] remaining;

    EntityQuery(CollisionStateTable bodies, AABB box, boolean hardOnly) {
        this.bodies = bodies;
        this.box = box;
        this.hardOnly = hardOnly;
    }

    abstract boolean accept(Entity entity);

    final void run() {
        bodies.index.publishPending();
        bodies.index.visitSections(box, this);
    }

    @Override
    public final boolean visit(SectionMembers section) {
        limit = section.memberCount(hardOnly);
        if (limit == 0) return true;
        previous = section.reader;
        section.reader = this;
        try {
            for (position = 0; position < limit;) {
                int member = section.memberAt(position++, hardOnly);
                if (!section.intersects(member, box)) continue;
                if (!accept(bodies.trackedEntity(section.bodySlots[member]))) return false;
                bodies.index.publishPending();
                if (remaining != null) {
                    for (Entity entity : remaining) {
                        if (entity.getBoundingBox().intersects(box) && !accept(entity)) return false;
                    }
                    bodies.index.publishPending();
                    break;
                }
            }
            return true;
        } finally {
            section.reader = previous;
            remaining = null;
        }
    }

    // Only removal or transfer shifts existing members. Pin identities before slots can be reused.
    final void beforeCompaction(SectionMembers section) {
        for (EntityQuery query = this; query != null; query = query.previous) {
            if (query.remaining != null || query.position == query.limit) continue;
            query.remaining = new Entity[query.limit - query.position];
            for (int i = query.position; i < query.limit; i++) {
                int member = section.memberAt(i, query.hardOnly);
                query.remaining[i - query.position] = query.bodies.trackedEntity(section.bodySlots[member]);
            }
        }
    }
}
