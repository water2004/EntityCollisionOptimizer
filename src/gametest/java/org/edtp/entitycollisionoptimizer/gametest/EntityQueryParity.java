package org.edtp.entitycollisionoptimizer.gametest;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team.CollisionRule;
import org.edtp.entitycollisionoptimizer.EntityCollisionOptimizer;
import org.edtp.entitycollisionoptimizer.collision.entity.CollisionAccess;
import org.edtp.entitycollisionoptimizer.collision.entity.EntityQueryProbe;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import static org.edtp.entitycollisionoptimizer.gametest.CollisionTestSupport.identitySet;
import static org.edtp.entitycollisionoptimizer.gametest.CollisionTestSupport.spawnEntity;
import static org.edtp.entitycollisionoptimizer.gametest.CollisionTestSupport.spawnZombie;

/** Independent untyped-query oracle and contracts for the index query path. */
final class EntityQueryParity {
    private static final EntityTypeTest<Entity, Entity> ALL = EntityTypeTest.forClass(Entity.class);
    private static final EntityTypeTest<Entity, Zombie> ZOMBIES = EntityTypeTest.forClass(Zombie.class);

    private EntityQueryParity() {
    }

    static void verify(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<Entity> fixtures = List.of(
                spawnEntity(helper, EntityTypes.HUSK, new Vec3(34.25, 2.0, 3.25)),
                spawnZombie(helper, new Vec3(2.25, 2.0, 3.25)),
                spawnEntity(helper, EntityTypes.ARMOR_STAND, new Vec3(18.25, 2.0, 3.25)),
                spawnZombie(helper, new Vec3(18.75, 2.0, 3.25)),
                spawnZombie(helper, new Vec3(2.75, 2.0, 3.25)),
                spawnZombie(helper, new Vec3(4.25, 2.0, 3.25)),
                spawnEntity(helper, EntityTypes.ARMOR_STAND, new Vec3(5.25, 2.0, 3.25)),
                spawnZombie(helper, new Vec3(6.25, 2.0, 3.25)),
                spawnZombie(helper, new Vec3(7.25, 2.0, 3.25))
        );
        AABB query = fixtures.stream().map(Entity::getBoundingBox)
                .reduce(AABB::minmax).orElseThrow().inflate(0.25);
        List<Entity> padding = new ArrayList<>();

        try {
            verifyUnboundStorage(helper, fixtures.getFirst());
            QueryTrace expected = VanillaReference.call(() -> trace(level, query, fixtures.getFirst()));
            helper.assertTrue(expected.all.size() == fixtures.size()
                            && identitySet(expected.all).equals(identitySet(fixtures)),
                    "reference query must find every fixture exactly once");
            helper.assertValueEqual(expected.nested, List.of(fixtures.getFirst()),
                    "reference nested query must have fewer spatial hits than the outer query");

            try (var observation = new EntityQueryProbe()) {
                assertMatches(helper, trace(level, query, fixtures.getFirst()), expected);
                helper.assertValueEqual(observation.calls(), 0, "sparse untyped queries retain Java traversal");
            }
            padding.addAll(CollisionTestSupport.fillSectionOutsideQuery(helper, fixtures.get(1), query));
            TypedEntityQueryChecks.verify(helper, query, expected.all);
            QueryTrace actual = trace(level, query, fixtures.getFirst());

            assertMatches(helper, actual, expected);
            verifyFaultDetection(helper, level, query, fixtures.getFirst(), expected);
            // The fault probe and reference scope must both be restored before other tests run.
            helper.assertTrue(!VanillaReference.active(), "reference query scope must not leak");
            assertMatches(helper, trace(level, query, fixtures.getFirst()), expected);
            // Keep both movers in the first group, away from the other fixtures.
            Entity first = fixtures.get(1), later = fixtures.get(4);
            var section = SectionPos.of(first);
            int z = section.minBlockZ() + (first.getZ() < section.minBlockZ() + 8 ? 12 : 4);
            first.setPos(section.minBlockX() + 8, section.minBlockY() + 8, z);
            verifyLiveBounds(helper, first, later, false);
            verifyMaskBoundary(helper, fixtures, padding);
            verifyLiveBounds(helper, first, later, true);
            verifyNestedAbort(helper, padding);
            EntityCollisionOptimizer.LOGGER.info(
                    "ECO_ENTITY_QUERY_PARITY entities={} typed_hybrid=true reentrant=true mutations=6 result=passed",
                    actual.all.size()
            );
        } finally {
            padding.forEach(Entity::discard);
            for (Entity fixture : fixtures) fixture.discard();
        }
    }

    private static void verifyMaskBoundary(GameTestHelper helper, List<Entity> fixtures, List<Entity> padding) {
        var level = helper.getLevel();
        AABB box = padding.getFirst().getBoundingBox();
        var pushable = CollisionAccess.of(level).getPushableEntities(null, box, null, CollisionRule.ALWAYS);
        helper.assertTrue(pushable.isEmpty(), "the push query excludes all padding armor stands");
        var expected = VanillaReference.call(() -> level.getEntities(ALL, box, entity -> true));
        assertTraversal(helper, expected, padding, "armor stands retain insertion order");
        assertTraversal(helper, level.getEntities(ALL, box, entity -> true), expected,
                "spatial queries include non-pushable members in both groups");

        // A hit in the interior of all three ranges needs no exact bounds check.
        Entity first = fixtures.get(1);
        AABB wide = first.getBoundingBox().inflate(2);
        List<Entity> one = new ArrayList<>();
        try (var probe = new EntityQueryProbe()) {
            level.getEntities(ALL, wide, entity -> true, one, 1);
            helper.assertValueEqual(one, List.of(first), "stop on the first interior hit");
            helper.assertValueEqual(probe.calls(), 1, "the index serves the interior query");
            helper.assertValueEqual(probe.intersections(), 0, "the mask proves the first intersection");
        }

        // The fixtures precede the stands in this section but lie outside the box.
        var section = SectionPos.of(padding.getFirst());
        int limit = Long.SIZE - (int) fixtures.stream().filter(e -> SectionPos.of(e).equals(section)).count();
        helper.assertTrue(limit > 0 && limit < padding.size(), "the query must span two groups");
        List<Entity> visited = new ArrayList<>(), limited = new ArrayList<>();
        level.getEntities(ALL, box, visited::add, limited, limit);
        assertTraversal(helper, visited, expected.subList(0, limit), "abort before callbacks in the second group");
        assertTraversal(helper, limited, visited, "limited query returns exactly the visited prefix");

        var appended = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.COMMAND);
        appended.setPos(padding.getFirst().position());
        padding.add(appended);
        var original = level.getEntities(ALL, box, entity -> {
            if (entity == padding.getFirst()) level.addFreshEntity(appended);
            return true;
        });
        assertTraversal(helper, original, expected, "a new member in the last group waits for the next query");
        assertTraversal(helper, level.getEntities(ALL, box, entity -> true), padding, "next query includes the append");
    }

    private static void verifyLiveBounds(GameTestHelper helper, Entity first, Entity later, boolean masked) {
        Vec3 inside = first.position();
        Vec3 outside = inside.add(3, 0, 0);
        AABB box = first.getBoundingBox().inflate(.05);
        Vec3 center = first.getBoundingBox().getCenter();
        var level = helper.getLevel();
        for (boolean typed : new boolean[]{false, true}) {
            later.setPos(outside);
            Vec3 face = new Vec3(first.getBoundingBox().maxX, center.y, center.z);
            helper.assertTrue(query(level, typed, new AABB(face, face), entity -> true).isEmpty(),
                    "a point touching the entity face does not intersect");
            for (AABB thin : List.of(new AABB(center, center),
                    new AABB(center.add(0, -.1, -.1), center.add(0, .1, .1)),
                    new AABB(center.add(0, 0, -.1), center.add(0, 0, .1)))) {
                var expected = VanillaReference.call(() -> query(level, typed, thin, entity -> true));
                helper.assertValueEqual(expected, List.of(first), "a point inside the entity intersects its bounds");
                try (var probe = new EntityQueryProbe()) {
                    helper.assertValueEqual(query(level, typed, thin, entity -> true), expected, "zero-width scan");
                    helper.assertValueEqual(probe.calls(), 1, "zero-width scan must reach the dense index");
                }
            }
            for (boolean enter : new boolean[]{false, true}) {
                Vec3 start = enter ? outside : inside;
                Vec3 end = enter ? inside : outside;
                boolean nested = masked && typed && enter;
                Predicate<Entity> moveLater = entity -> {
                    if (entity == first) {
                        later.setPos(end);
                        if (nested) {
                            var current = level.getEntities(ALL, box, candidate -> true);
                            helper.assertValueEqual(current, List.of(first, later),
                                    "nested query sees the new bounds before the outer query resumes");
                        }
                    }
                    return true;
                };
                later.setPos(start);
                var expected = VanillaReference.call(() -> query(level, typed, box, moveLater));
                helper.assertValueEqual(expected, enter ? List.of(first, later) : List.of(first),
                        "vanilla checks bounds after the preceding callback");
                later.setPos(start);
                try (var probe = new EntityQueryProbe()) {
                    helper.assertValueEqual(query(level, typed, box, moveLater), expected,
                            "callback moves a later member, typed=" + typed + " enter=" + enter + " masked=" + masked);
                    helper.assertValueEqual(probe.calls(), nested ? 2 : 1, "callback scans must reach the dense index");
                }
            }
        }
    }

    private static void verifyNestedAbort(GameTestHelper helper, List<Entity> padding) {
        var level = helper.getLevel();
        Entity first = padding.getFirst(), second = padding.get(1);
        Entity retired = padding.get(2), entering = padding.get(3);
        AABB box = first.getBoundingBox();
        entering.setPos(first.position().add(3, 0, 0));

        // ECO retains both readers' unvisited identities on compaction, but checks bounds at each turn.
        List<Entity> outer = new ArrayList<>(), inner = new ArrayList<>();
        CollisionAccess.of(level).getEntities(box, AbortableIterationConsumer.forConsumer(entity -> {
            outer.add(entity);
            if (entity != first) return;
            level.getEntities(ALL, box, candidate -> {
                if (candidate == second) retired.discard();
                if (candidate == retired) entering.setPos(first.position());
                return true;
            }, inner, 4);
        }));
        assertTraversal(helper, inner, padding.subList(0, 4), "nested query stops at the newly arrived member");
        assertTraversal(helper, outer, padding, "inner abort preserves the outer traversal after compaction");

        padding.remove(retired);
        assertTraversal(helper, level.getEntities(ALL, box, entity -> true), padding,
                "the next query sees current membership and bounds");
    }

    private static List<Entity> query(ServerLevel level, boolean typed, AABB box, Predicate<Entity> predicate) {
        return typed ? level.getEntities(ALL, box, predicate) : level.getEntities((Entity) null, box, predicate);
    }

    /** Client and other non-server stores share this class but must retain their own query path. */
    private static void verifyUnboundStorage(GameTestHelper helper, Entity fixture) {
        EntitySectionStorage<Entity> storage = new EntitySectionStorage<>(Entity.class, ignored -> Visibility.TRACKED);
        storage.getOrCreateSection(SectionPos.of(fixture).asLong()).add(fixture);

        List<Entity> all = new ArrayList<>();
        storage.getEntities(fixture.getBoundingBox().inflate(0.25),
                AbortableIterationConsumer.forConsumer(all::add));
        helper.assertTrue(all.equals(List.of(fixture)), "unbound untyped storage must use its local query");

        List<Zombie> typed = new ArrayList<>();
        storage.getEntities(ZOMBIES, fixture.getBoundingBox().inflate(0.25),
                AbortableIterationConsumer.forConsumer(typed::add));
        helper.assertTrue(typed.equals(List.of(fixture)), "unbound typed storage must use its local query");
    }

    private static QueryTrace trace(ServerLevel level, AABB query, Entity nestedAnchor) {
        List<Entity> all = level.getEntities((Entity) null, query, entity -> true);
        List<Entity> nested = new ArrayList<>();
        boolean[] queried = {false};
        List<Entity> outer = level.getEntities((Entity) null, query, entity -> {
            if (!queried[0]) {
                queried[0] = true;
                nested.addAll(level.getEntities((Entity) null, nestedAnchor.getBoundingBox(), candidate -> true));
            }
            return true;
        });
        return new QueryTrace(all, outer, nested);
    }

    private static void assertMatches(GameTestHelper helper, QueryTrace actual, QueryTrace expected) {
        assertTraversal(helper, actual.all, expected.all, "untyped traversal");
        assertTraversal(helper, actual.outer, expected.outer, "reentrant outer traversal");
        assertTraversal(helper, actual.nested, expected.nested, "reentrant nested traversal");
    }

    private static void verifyFaultDetection(GameTestHelper helper, ServerLevel level, AABB query,
                                             Entity nestedAnchor, QueryTrace expected) {
        for (var fault : EntityQueryProbe.Fault.values()) {
            try (var injection = new EntityQueryProbe(fault)) {
                QueryTrace reference = VanillaReference.call(() -> trace(level, query, nestedAnchor));
                helper.assertValueEqual(injection.calls(), 0, "reference must never invoke indexed entity query");
                assertMatches(helper, reference, expected);

                QueryTrace corrupted = trace(level, query, nestedAnchor);
                helper.assertTrue(injection.calls() > 0, "actual query must reach injected index probe");
                boolean rejected = false;
                try {
                    assertMatches(helper, corrupted, reference);
                } catch (GameTestAssertException mismatch) {
                    rejected = true;
                }
                helper.assertTrue(rejected, "parity assertion must reject index query fault " + fault);
                EntityCollisionOptimizer.LOGGER.info("ECO_ENTITY_QUERY_MUTATION fault={} detected=true", fault);
            }
        }
    }

    private static void assertTraversal(
            GameTestHelper helper, List<? extends Entity> actual, List<? extends Entity> expected, String label
    ) {
        boolean matches = actual.equals(expected);
        helper.assertTrue(matches, label + ": expected=" + ids(expected) + ", actual=" + ids(actual));
    }

    private static List<Integer> ids(List<? extends Entity> entities) {
        return entities.stream().map(Entity::getId).toList();
    }

    private record QueryTrace(
            List<Entity> all,
            List<Entity> outer,
            List<Entity> nested
    ) {
    }
}
