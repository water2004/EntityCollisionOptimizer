package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.Team.CollisionRule;

import java.util.ArrayList;
import java.util.List;

/** Shared publication contract; expectations are explicit index operations, not another ECO query. */
public final class IndexUpdateChecks {
    private static final AABB BOX = new AABB(0, 0, 0, 1, 1, 1);
    private static final AABB SCAN = new AABB(-1, -1, -1, 40, 2, 2);

    public static void verify(GameTestHelper helper) {
        try (var context = new SpatialIndex(); var other = new SpatialIndex()) {
            context.insertEntity(0, BOX, SectionPos.asLong(0, 0, 0), SectionMembers.BATCH_PUSH);
            context.insertEntity(1, BOX, SectionPos.asLong(0, 0, 0), SectionMembers.HARD | SectionMembers.BATCH_PUSH);
            other.insertEntity(0, BOX, SectionPos.asLong(0, 0, 0), SectionMembers.BATCH_PUSH);
            metadata(context, 0, true);
            metadata(context, 1, true);
            expect(helper, IndexUpdateFixture.intersections(context, SCAN, -1, true), 1);

            // Bounds and metadata must not be reordered: moving an excluded entity
            // makes it queryable again, but a subsequent resolved state can exclude it.
            metadata(context, 1, false);
            context.updateEntityBounds(1, BOX.move(2, 0, 0));
            helper.assertTrue(needsMetadata(context), "bounds after state must invalidate state");
            metadata(context, 1, true);
            expect(helper, push(context), 0, 1);
            context.updateEntityBounds(1, BOX);
            metadata(context, 1, false);
            expect(helper, push(context), 0);
            expect(helper, IndexUpdateFixture.intersections(context, SCAN, -1, true), 1);

            // Section moves preserve their order even if no query separates them.
            context.updateEntitySection(0, SectionPos.asLong(1, 0, 0));
            context.updateEntitySection(0, SectionPos.asLong(0, 0, 0));
            expect(helper, IndexUpdateFixture.intersections(context, SCAN, -1, false), 1, 0);
            context.blockRevisionAtQuery++;
            context.teamRevisionAtQuery++;
            helper.assertTrue(needsMetadata(context), "global invalidation is visible to the next query");
            metadata(context, 0, true);
            metadata(context, 1, true);
            context.invalidatePushState(1);
            helper.assertTrue(needsMetadata(context), "entity invalidation follows resolved state");
            metadata(context, 1, true);
            expect(helper, push(context), 1, 0);

            context.updateEntitySection(1, SectionPos.asLong(1, 0, 0));
            context.updateEntitySection(1, SectionPos.asLong(0, 0, 0));
            helper.assertTrue(context.hasHardColliders(), "section changes preserve hard collider membership");
            expect(helper, IndexUpdateFixture.intersections(context, SCAN, -1, true), 1);

            // A lifecycle boundary consumes the old incarnation before reusing its ID.
            metadata(context, 1, false);
            context.updateEntityBounds(1, BOX.move(100, 0, 0));
            context.removeEntity(1);
            helper.assertTrue(!context.hasHardColliders(), "removing the last hard collider clears the fast path");
            context.insertEntity(1, BOX, SectionPos.asLong(0, 0, 0), SectionMembers.BATCH_PUSH);
            expect(helper, IndexUpdateFixture.intersections(context, SCAN, -1, true));
            helper.assertTrue(needsMetadata(context), "reused ID starts with unresolved metadata");
            metadata(context, 1, true);
            expect(helper, push(context), 0, 1);

            // Repeated bounds updates must publish the last value independently per level.
            for (int index = 0; index < 513; index++) {
                context.updateEntityBounds(0, BOX.move(2 + index * .001, 0, 0));
            }
            other.updateEntityBounds(0, BOX.move(8, 0, 0));
            expect(helper, IndexUpdateFixture.intersections(context, BOX.move(2.512, 0, 0), -1, false), 0);
            expect(helper, IndexUpdateFixture.intersections(other, BOX.move(8, 0, 0), -1, false), 0);

            context.updateEntityBounds(0, BOX);
            context.insertEntity(2, BOX, SectionPos.asLong(0, 0, 0), SectionMembers.BATCH_PUSH);
            expect(helper, IndexUpdateFixture.intersections(context, SCAN, -1, false), 0, 1, 2);
        }
    }

    private static void metadata(SpatialIndex context, int id, boolean selectable) {
        IndexUpdateFixture.metadata(context, id, selectable, false, null, CollisionRule.ALWAYS);
    }

    private static boolean needsMetadata(SpatialIndex context) {
        return context.queryPushable(SCAN, -1, null, CollisionRule.ALWAYS, true, 0, (id, fields, epoch) -> false) == null;
    }

    private static List<Integer> push(SpatialIndex context) {
        var result = context.queryPushable(SCAN, -1, null, CollisionRule.ALWAYS, true, 0, IndexUpdateFixture.RESOLVED);
        List<Integer> actual = new ArrayList<>();
        for (int index = 0; index < result.size(); index++) actual.add(result.get(index));
        return actual;
    }

    private static void expect(GameTestHelper helper, List<Integer> actual, Integer... ids) {
        helper.assertValueEqual(actual, List.of(ids), "ordered candidates after shared publications");
    }
}
