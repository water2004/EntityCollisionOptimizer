package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.edtp.entitycollisionoptimizer.mixin.EntitySectionAccessor;

/** Choose a traversal without invoking predicates or building a second class index. */
public enum EntityQueryPlan {
    VANILLA, INDEX, EMPTY;

    private static final Class<?> CLASS_TEST = EntityTypeTest.forClass(Entity.class).getClass();
    private static final int DENSE_SECTION_SIZE = 64;
    private static final ThreadLocal<DensityProbe> PROBES = ThreadLocal.withInitial(DensityProbe::new);

    public static boolean preferIndex(EntitySectionStorage<Entity> storage, AABB box) {
        DensityProbe probe = PROBES.get();
        probe.dense = false;
        // The first accessible section is an estimate, not a second full box scan.
        // No entity predicates run while the per-thread probe is in use.
        storage.forEachAccessibleNonEmptySection(box, probe);
        return probe.dense;
    }

    private static final class DensityProbe implements AbortableIterationConsumer<EntitySection<Entity>> {
        private boolean dense;

        @Override
        public Continuation accept(EntitySection<Entity> section) {
            dense = section.size() >= DENSE_SECTION_SIZE;
            return Continuation.ABORT;
        }
    }

    public static EntityQueryPlan typed(EntitySectionStorage<Entity> storage,
        EntityTypeTest<Entity, ?> type, AABB box) {
        // Custom and exact-class tests may reject members or have observable callbacks.
        if (type.getClass() != CLASS_TEST) return VANILLA;
        ClassProbe probe = new ClassProbe(type.getBaseClass());
        storage.forEachAccessibleNonEmptySection(box, probe);
        return probe.plan;
    }

    private static final class ClassProbe implements AbortableIterationConsumer<EntitySection<Entity>> {
        private final Class<? extends Entity> entityClass;
        private EntityQueryPlan plan = EMPTY;

        private ClassProbe(Class<? extends Entity> entityClass) {
            this.entityClass = entityClass;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Continuation accept(EntitySection<Entity> section) {
            var candidates = ((EntitySectionAccessor<Entity>) (Object) section).eco$entities().find(entityClass);
            if (candidates.isEmpty()) return Continuation.CONTINUE;
            // The first matching section estimates selectivity. Stop before scanning the rest of the box.
            plan = candidates.size() == section.size() ? INDEX : VANILLA;
            return Continuation.ABORT;
        }
    }
}
