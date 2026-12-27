package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team.CollisionRule;
import org.edtp.entitycollisionoptimizer.EntityCollisionOptimizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/** Source-boundary and output-layout contract, independent of the index query implementation. */
public final class PushQueryChecks {
    public static void verify(GameTestHelper helper) {
        maskedSections(helper);
        refreshAcrossMaskBoundary(helper);
        denseSectionChanges(helper);
        var scoreboard = helper.getLevel().getScoreboard();
        PlayerTeam[] teams = {null, new PlayerTeam(scoreboard, "first"), new PlayerTeam(scoreboard, "second")};
        teamRulesAcrossMaskBoundary(helper, teams);
        int queries = 0;
        for (int count : new int[]{2, 8, 20}) {
            try (var context = new SpatialIndex()) {
                for (int phase = 0; phase < 90; phase++) {
                    Body[] bodies = bodies(count, phase, teams);
                    if (phase > 0) {
                        for (int id = 0; id < count; id++) context.removeEntity(id);
                    }
                    insertAll(context, bodies);
                    for (CollisionRule rule : CollisionRule.values()) for (boolean sourceUsesBatch : new boolean[]{false, true}) {
                        if ((phase & 1) == 0) {
                            context.blockRevisionAtQuery++;
                            context.teamRevisionAtQuery++;
                        }
                        metadata(context, 0, bodies[0]);
                        compare(helper, context, bodies, rule, sourceUsesBatch, phase);
                        queries++;
                    }
                }
                // A disjoint scan after a populated one must not expose stale counts or slots.
                var outside = new AABB(0, 256, 0, 1, 257, 1);
                var empty = context.queryPushable(outside, 0, null, CollisionRule.ALWAYS, true, 0,
                        IndexUpdateFixture.RESOLVED);
                helper.assertTrue(empty.size() == 0
                        && empty.nonPassengerCount() == 0, "empty source result");
            }
        }
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_INDEX_QUERY_CHECKS entities=2,8,20 queries={} section_faces=6 ulp_offsets=3 team_rules=16 output_growth=true result=passed",
                queries);
    }

    private static void teamRulesAcrossMaskBoundary(GameTestHelper helper, PlayerTeam[] teams) {
        AABB box = new AABB(0, 0, 0, 1, 1, 1);
        CollisionRule[] rules = CollisionRule.values();
        for (PlayerTeam sourceTeam : teams) {
            try (var context = new SpatialIndex()) {
                Body[] bodies = new Body[65];
                for (int id = 0; id < bodies.length; id++) {
                    PlayerTeam team = id == 0 ? sourceTeam : teams[id % teams.length];
                    bodies[id] = new Body(box, 0, 0, 0, team, rules[id % rules.length],
                        true, false, true, true, id);
                    IndexUpdateFixture.insert(context, id, box, 0, 0, 0);
                }
                // Resolve inside the masked scan, then reuse the same metadata for other source rules.
                for (CollisionRule rule : rules) compare(helper, context, bodies, rule, true, 0);
            }
        }
    }

    private static void maskedSections(GameTestHelper helper) {
        AABB box = new AABB(0, 0, 0, 1, 1, 1);
        try (var context = new SpatialIndex()) {
            for (int id = 0; id < 321; id++) {
                IndexUpdateFixture.insert(context, id, box, 0, 0, 0);
                IndexUpdateFixture.metadata(context, id, false, false, null, CollisionRule.ALWAYS);
            }
            helper.assertValueEqual(context.queryPushable(box, -1, null, CollisionRule.ALWAYS, true, 0, IndexUpdateFixture.RESOLVED).size(),
                    0, "fully masked section");
            // Reactivate one member at different offsets while all others remain excluded.
            for (int selected : new int[]{320, 319, 256, 255, 128, 127, 64, 63, 9, 0}) {
                context.invalidatePushState(selected);
                List<Integer> refreshed = new ArrayList<>();
                var ready = context.queryPushable(box, -1, null, CollisionRule.ALWAYS, true, 0, (id, fields, epoch) -> {
                    refreshed.add(id);
                    helper.assertValueEqual(fields, 1, "masked lane needs state only");
                    IndexUpdateFixture.metadata(context, id, true, false, null, CollisionRule.ALWAYS);
                    return true;
                });
                helper.assertValueEqual(refreshed, List.of(selected), "masked lane reactivated by invalidation");
                helper.assertTrue(ready.size() == 1 && ready.get(0) == selected,
                        "single visible lane " + selected);
                IndexUpdateFixture.metadata(context, selected, false, false, null, CollisionRule.ALWAYS);
            }
            helper.assertValueEqual(IndexUpdateFixture.intersections(context, box, -1, false).size(),
                    321, "push filtering must not hide entities from geometry queries");
        }
    }

    private static void refreshAcrossMaskBoundary(GameTestHelper helper) {
        AABB box = new AABB(0, 0, 0, 1, 1, 1);
        AABB inner = box.move(8, 0, 0);
        for (boolean reenter : new boolean[]{false, true}) {
            try (var context = new SpatialIndex()) {
                for (int id = 0; id <= 66; id++) {
                    IndexUpdateFixture.insert(context, id, id < 62 ? inner : box, 0, 0, 0);
                    IndexUpdateFixture.metadata(context, id, true, false, null, CollisionRule.ALWAYS);
                }
                // Leave 62 and 66 ready. Member 63 must be skipped despite its cached ALWAYS rule.
                for (int id = 63; id <= 65; id++) context.invalidatePushState(id);
                List<Integer> refreshed = new ArrayList<>();
                SpatialIndex.MetadataResolver resolve = (id, fields, epoch) -> {
                    refreshed.add(id);
                    helper.assertValueEqual(fields, SectionMembers.STATE_MISSING, "only push state is stale");
                    if (reenter && id == 64) {
                        var nested = context.queryPushable(inner, -1, null, CollisionRule.ALWAYS, false, 2,
                                IndexUpdateFixture.RESOLVED);
                        helper.assertTrue(nested != null && nested.size() == 62, "nested push targets");
                    }
                    context.updatePushState(id, id != 63, id == 64);
                    return true;
                };
                var result = context.queryPushable(box, -1, null, CollisionRule.ALWAYS, true, 1, resolve);
                if (reenter) {
                    helper.assertTrue(result == null, "nested push invalidates the suspended scan");
                    helper.assertValueEqual(refreshed, List.of(63, 64), "stop before refreshing the suffix");
                    result = context.queryPushable(box, -1, null, CollisionRule.ALWAYS, true, 1, resolve);
                }
                helper.assertValueEqual(refreshed, List.of(63, 64, 65), "refresh each stale member once");
                helper.assertTrue(result != null, "masked push scan completes");
                List<Integer> actual = new ArrayList<>();
                for (int i = 0; i < result.size(); i++) actual.add(result.get(i));
                helper.assertValueEqual(actual, List.of(62, 64, 65, 66), "masked push order, reenter=" + reenter);
                helper.assertValueEqual(result.nonPassengerCount(), 3, "only member 64 is a passenger");
            }
        }
    }

    private static void denseSectionChanges(GameTestHelper helper) {
        var boxes = new LinkedHashMap<Integer, AABB>();
        AABB whole = new AABB(-17, -1, -17, 1, 17, 1);
        AABB slice = new AABB(-12, 3, -8, -6, 12, -1);
        try (var context = new SpatialIndex()) {
            for (int id = 0; id < 513; id++) {
                double x = (id % 16) - 16, y = (id / 16) % 16, z = (id * 7 % 15) - 15;
                AABB box = new AABB(x - 0.25, y, z - 0.5, x + 0.75, y + 2, z + 0.5);
                IndexUpdateFixture.insert(context, id, box, -1, 0, -1);
                boxes.put(id, box);
                if (boxes.size() == 63 || boxes.size() == 64 || boxes.size() == 256) {
                    compareDense(helper, context, boxes, whole);
                }
            }
            compareDense(helper, context, boxes, slice);
            for (int id : new int[]{63, 64, 127, 128, 256, 512}) {
                double x = id % 2 == 0 ? slice.maxX : Math.nextDown(slice.maxX);
                AABB moved = new AABB(x, 4, -7, 1, 5, -6);
                context.updateEntityBounds(id, moved);
                boxes.put(id, moved);
            }
            compareDense(helper, context, boxes, slice);
            context.updateEntitySection(64, SectionPos.asLong(0, 0, -1));
            context.updateEntitySection(64, SectionPos.asLong(-1, 0, -1));
            boxes.putLast(64, boxes.get(64));
            context.blockRevisionAtQuery++;
            context.teamRevisionAtQuery++;
            compareDense(helper, context, boxes, whole);
            // Shrink past the last full group and the mask disposal threshold.
            for (int id = 0; boxes.size() > 31; id++) {
                context.removeEntity(id);
                boxes.remove(id);
                int tail = boxes.size() % 64;
                if (tail <= 1 || tail == 63 || boxes.size() <= 32) {
                    compareDense(helper, context, boxes, slice);
                    compareDense(helper, context, boxes, whole);
                }
            }
        }
    }

    private static void compareDense(GameTestHelper helper, SpatialIndex context,
                                     LinkedHashMap<Integer, AABB> boxes, AABB query) {
        List<Integer> expected = new ArrayList<>();
        boxes.forEach((id, box) -> {
            if (id != 77 && id % 5 != 0 && query.intersects(box)) expected.add(id);
        });
        var result = context.queryPushable(query, 77, null, CollisionRule.ALWAYS, true, 0, (id, fields, epoch) -> {
            helper.assertTrue(id != 77 && query.intersects(boxes.get(id)), "only refresh exact spatial hits");
            IndexUpdateFixture.metadata(context, id, id % 5 != 0, false, null, CollisionRule.ALWAYS);
            return true;
        });
        List<Integer> actual = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) actual.add(result.get(i));
        helper.assertValueEqual(actual, expected, "dense section order at size " + boxes.size());
    }

    private static Body[] bodies(int count, int phase, PlayerTeam[] teams) {
        double anchor = new double[]{-32, -16, 0, 16, 29_999_968}[phase / 18];
        int face = (phase / 3) % 6;
        int offset = phase % 3 - 1;
        double[] edges = {anchor + 2, anchor + 4, anchor + 2, anchor + 14, anchor + 16, anchor + 14};
        edges[face] = offset < 0 ? Math.nextDown(edges[face]) : offset > 0 ? Math.nextUp(edges[face]) : edges[face];
        AABB source = new AABB(edges[0], edges[1], edges[2], edges[3], edges[4], edges[5]);
        int[] lower = {section(source.minX - 2), section(source.minY - 4), section(source.minZ - 2)};
        int[] upper = {section(source.maxX + 2), section(source.maxY), section(source.maxZ + 2)};
        Body[] bodies = new Body[count];
        for (int id = 0; id < count; id++) {
            int[] location = lower.clone();
            int axis = face % 3;
            // Both sides of every lookup face, while target boxes still overlap the source.
            location[axis] = (face < 3 ? lower[axis] : upper[axis]) + (id + phase) % 3 - 1;
            AABB box = source;
            if (id != 0 && id % 5 == 0) {
                double x = switch (phase % 3) {
                    case 0 -> Math.nextDown(source.maxX);
                    case 1 -> source.maxX;
                    default -> Math.nextUp(source.maxX);
                };
                box = new AABB(x, source.minY, source.minZ, x + 1, source.maxY, source.maxZ);
            }
            // Cycle no team / same team / different team as well as all target collision rules.
            bodies[id] = new Body(box, location[0], location[1], location[2], teams[(id + phase) % 3],
                    CollisionRule.values()[(id + phase) % 4], (id + phase) % 7 != 0, (id + phase) % 3 == 0,
                    (id + phase) % 4 != 0, (id + phase) % 5 != 0, count - id);
        }
        return bodies;
    }

    private static void compare(GameTestHelper helper, SpatialIndex context, Body[] bodies,
                                CollisionRule rule, boolean sourceUsesBatch, int phase) {
        boolean batchEligible = sourceUsesBatch && bodies[0].allowsDeferredVelocityWrites;
        var result = context.queryPushable(bodies[0].box, 0, bodies[0].team, rule, batchEligible, 0,
                (id, fields, epoch) -> {
                    metadata(context, id, bodies[id]);
                    return true;
                });
        Body source = bodies[0];
        List<Integer> expected = new ArrayList<>();
        for (int id = 1; id < bodies.length; id++) {
            Body b = bodies[id];
            boolean allied = source.team != null && source.team == b.team;
            boolean blocked = rule == CollisionRule.NEVER || b.rule == CollisionRule.NEVER
                || (allied && (rule == CollisionRule.PUSH_OWN_TEAM || b.rule == CollisionRule.PUSH_OWN_TEAM))
                || (!allied && (rule == CollisionRule.PUSH_OTHER_TEAMS || b.rule == CollisionRule.PUSH_OTHER_TEAMS));
            if (b.selectable && !blocked && source.box.intersects(b.box)
                    && b.x >= section(source.box.minX - 2) && b.x <= section(source.box.maxX + 2)
                    && b.y >= section(source.box.minY - 4) && b.y <= section(source.box.maxY)
                    && b.z >= section(source.box.minZ - 2) && b.z <= section(source.box.maxZ + 2)) expected.add(id);
        }
        expected.sort(Comparator.<Integer>comparingLong(id -> SectionPos.asLong(bodies[id].x, bodies[id].y, bodies[id].z))
                .thenComparingLong(id -> bodies[id].order));
        List<Integer> actual = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) actual.add(result.get(i));
        String label = "phase=" + phase + " rule=" + rule + " batch=" + sourceUsesBatch;
        helper.assertValueEqual(actual, expected, "query IDs " + label);
        helper.assertValueEqual(result.size(), expected.size(), "pushable count " + label);
        helper.assertValueEqual(result.nonPassengerCount(), (int) expected.stream().filter(id -> !bodies[id].passenger).count(),
                "non-passenger count " + label);
        int[] slots = result.takeCandidates(new int[0]);
        for (int i = 0; i < expected.size(); i++) {
            int id = expected.get(i);
            boolean batchPush = sourceUsesBatch && source.allowsDeferredVelocityWrites
                    && bodies[id].vanillaEntityPush && bodies[id].allowsDeferredVelocityWrites;
            helper.assertValueEqual((slots[i] < 0), batchPush, "dispatch flag " + label);
        }
    }

    private static int section(double coordinate) { return SectionPos.posToSectionCoord(coordinate); }

    private static void insertAll(SpatialIndex context, Body[] bodies) {
        List<Integer> insertionOrder = new ArrayList<>();
        for (int id = 0; id < bodies.length; id++) insertionOrder.add(id);
        insertionOrder.sort(Comparator.comparingLong(id -> bodies[id].order));
        for (int id : insertionOrder) {
            Body body = bodies[id];
            boolean batchTarget = body.vanillaEntityPush && body.allowsDeferredVelocityWrites;
            context.insertEntity(id, body.box, SectionPos.asLong(body.x, body.y, body.z),
                    batchTarget ? SectionMembers.BATCH_PUSH : 0);
            metadata(context, id, body);
        }
    }

    private static void metadata(SpatialIndex context, int id, Body body) {
        IndexUpdateFixture.metadata(context, id, body.selectable, body.passenger, body.team, body.rule);
    }

    private record Body(AABB box, int x, int y, int z, PlayerTeam team, CollisionRule rule, boolean selectable,
                        boolean passenger, boolean vanillaEntityPush, boolean allowsDeferredVelocityWrites, long order) {}
}
