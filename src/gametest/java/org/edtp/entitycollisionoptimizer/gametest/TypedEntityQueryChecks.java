package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryPlan;
import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryProbe;

import java.util.ArrayList;
import java.util.List;

/** Expectations come from fixture classes and independent untyped section order, not a second typed query. */
final class TypedEntityQueryChecks {
    static void verify(GameTestHelper helper, AABB query, List<Entity> sectionOrder) {
        var level = helper.getLevel();
        List<Zombie> zombies = sectionOrder.stream().filter(Zombie.class::isInstance).map(Zombie.class::cast).toList();
        helper.assertValueEqual(zombies.size(), 7, "typed fixture contains six zombies and one subclass");
        List<Zombie> exact = zombies.stream().filter(entity -> entity.getClass() == Zombie.class).toList();
        helper.assertValueEqual(exact.size(), 6, "exact-class fixture must exclude the husk");

        try (var observation = new EntityQueryProbe()) {
            helper.assertValueEqual(level.getEntities(EntityTypeTest.forClass(Zombie.class), query, entity -> true),
                    zombies, "typed traversal retains subclass membership and section order");
            helper.assertTrue(observation.calls() <= 1, "a typed query does not scan the index per section");
        }
        // Exact and custom type tests retain Java filtering, regardless of index results.
        try (var injection = new EntityQueryProbe(EntityQueryProbe.Fault.EMPTY)) {
            helper.assertValueEqual(level.getEntities(EntityTypeTest.forExactClass(Zombie.class), query, entity -> true),
                    exact, "exact-class traversal must still apply tryCast");

            List<Entity> inspected = new ArrayList<>();
            Zombie selected = zombies.getLast();
            EntityTypeTest<Entity, Zombie> selective = new EntityTypeTest<>() {
                @Override public Class<? extends Entity> getBaseClass() { return Zombie.class; }
                @Override public Zombie tryCast(Entity entity) {
                    helper.assertTrue(entity instanceof Zombie, "unrelated classes must not reach typed filtering");
                    inspected.add(entity);
                    return entity == selected ? selected : null;
                }
            };
            helper.assertValueEqual(level.getEntities(selective, query, entity -> true), List.of(selected),
                    "custom type filtering must not be replaced by the base-class collection");
            helper.assertValueEqual(inspected, zombies, "only the typed collection is inspected, in section order");

            verifyAbort(helper, query, zombies);
            helper.assertValueEqual(injection.calls(), 0, "custom and exact-class queries must not reach the index");
        }

        try (var observation = new EntityQueryProbe()) {
            AABB narrow = zombies.getFirst().getBoundingBox();
            helper.assertValueEqual(level.getEntities(EntityTypeTest.forClass(Zombie.class), narrow, entity -> true),
                    zombies.stream().filter(entity -> entity.getBoundingBox().intersects(narrow)).toList(),
                    "the typed collection must still be filtered by the query bounds");
            List<Zombie> nested = new ArrayList<>();
            Zombie anchor = zombies.getLast();
            List<Zombie> outer = level.getEntities(EntityTypeTest.forClass(Zombie.class), query, entity -> {
                if (nested.isEmpty()) {
                    nested.addAll(level.getEntities(EntityTypeTest.forClass(Zombie.class),
                            anchor.getBoundingBox(), candidate -> true));
                }
                return true;
            });
            helper.assertValueEqual(outer, zombies, "nested typed query must not disturb the outer traversal");
            helper.assertValueEqual(nested, List.of(anchor), "nested query retains its own spatial bounds");
            helper.assertTrue(observation.calls() <= 3, "three queries use at most three index batches");
        }
        verifySelectivePlan(helper, query, sectionOrder);
        verifyIndexAbort(helper, query, sectionOrder);
        for (var fault : EntityQueryProbe.Fault.values()) {
            try (var injection = new EntityQueryProbe(fault)) {
                List<Entity> corrupted = level.getEntities(EntityTypeTest.forClass(Entity.class), query, entity -> true);
                helper.assertTrue(injection.calls() > 0 && !corrupted.equals(sectionOrder),
                        "independent fixture order must detect dense index query fault " + fault);
            }
        }
    }

    private static void verifyAbort(GameTestHelper helper, AABB query, List<Zombie> zombies) {
        long firstSection = SectionPos.of(zombies.getFirst()).asLong();
        int firstSectionSize = (int) zombies.stream()
                .takeWhile(entity -> SectionPos.of(entity).asLong() == firstSection).count();
        int limit = firstSectionSize + 1;
        helper.assertTrue(limit < zombies.size(), "abort fixture must leave a later section unvisited");
        List<Zombie> inspected = new ArrayList<>();
        EntityTypeTest<Entity, Zombie> observed = new EntityTypeTest<>() {
            @Override public Class<? extends Entity> getBaseClass() { return Zombie.class; }
            @Override public Zombie tryCast(Entity entity) {
                helper.assertTrue(entity instanceof Zombie, "abort query uses the typed collection");
                inspected.add((Zombie) entity);
                return (Zombie) entity;
            }
        };
        List<Zombie> limited = new ArrayList<>();
        helper.getLevel().getEntities(observed, query, entity -> true, limited, limit);
        List<Zombie> prefix = zombies.subList(0, limit);
        helper.assertValueEqual(limited, prefix, "limited query returns the section-order prefix");
        helper.assertValueEqual(inspected, prefix, "abort stops filtering as well as callbacks across sections");
    }

    private static void verifyIndexAbort(GameTestHelper helper, AABB query, List<Entity> sectionOrder) {
        List<Entity> limited = new ArrayList<>();
        try (var observation = new EntityQueryProbe()) {
            helper.getLevel().getEntities(EntityTypeTest.forClass(Entity.class), query, entity -> true, limited, 1);
            helper.assertValueEqual(limited, sectionOrder.subList(0, 1), "indexed typed abort retains order");
            helper.assertValueEqual(observation.calls(), 1, "a dense query uses one index batch");
            helper.assertValueEqual(observation.resultSizes(), List.of(sectionOrder.size()),
                    "dense indexed queries preserve the existing batch-before-callback behavior");
        }
    }

    private static void verifySelectivePlan(GameTestHelper helper, AABB query, List<Entity> sectionOrder) {
        var storage = new EntitySectionStorage<Entity>(Entity.class, ignored -> Visibility.TRACKED);
        var section = storage.getOrCreateSection(SectionPos.of(sectionOrder.getFirst()).asLong());
        Entity zombie = sectionOrder.stream().filter(Zombie.class::isInstance).findFirst().orElseThrow();
        Entity stand = sectionOrder.stream().filter(entity -> !(entity instanceof Zombie)).findFirst().orElseThrow();
        section.add(zombie);
        section.add(stand);
        try (var observation = new EntityQueryProbe()) {
            var type = EntityTypeTest.<Entity, Zombie>forClass(Zombie.class);
            helper.assertValueEqual(EntityQueryPlan.typed(storage, type, query), EntityQueryPlan.VANILLA,
                "a selective class collection retains the original method");
            section.remove(zombie);
            helper.assertValueEqual(EntityQueryPlan.typed(storage, type, query), EntityQueryPlan.EMPTY,
                "an empty class query needs no index scan");
            helper.assertValueEqual(observation.calls(), 0, "selective and empty plans do not invoke the index");
        }
    }

    private TypedEntityQueryChecks() {}
}
