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
            context.insertEntity(0, BOX, SectionPos.asLong(0, 0, 0), false, false);
            context.insertEntity(1, BOX, SectionPos.asLong(0, 0, 0), false, false);
            other.insertEntity(0, BOX, SectionPos.asLong(0, 0, 0), false, false);
            metadata(context, 0, true, false);
            metadata(context, 1, true, true);
            expect(helper, context.queryHard(SCAN, -1, true), 1);

            // Bounds and metadata must not be reordered: moving an excluded entity
            // makes it queryable again, but a subsequent resolved state can exclude it.
            metadata(context, 1, false, true);
            context.updateEntityBounds(1, BOX.move(2, 0, 0));
            helper.assertTrue(needsMetadata(context), "bounds after state must invalidate state");
            metadata(context, 1, true, true);
            expect(helper, push(context), 0, 1);
            context.updateEntityBounds(1, BOX);
            metadata(context, 1, false, false);
            expect(helper, push(context), 0);
            expect(helper, context.queryHard(SCAN, -1, true));

            // Section moves preserve their order even if no query separates them.
            context.updateEntitySection(0, SectionPos.asLong(1, 0, 0));
            context.updateEntitySection(0, SectionPos.asLong(0, 0, 0));
            expect(helper, context.queryEntities(SCAN), 1, 0);
            context.blockRevisionAtQuery++;
            context.teamRevisionAtQuery++;
            helper.assertTrue(needsMetadata(context), "global invalidation is visible to the next query");
            metadata(context, 0, true, false);
            metadata(context, 1, true, false);
            context.invalidatePushState(1);
            helper.assertTrue(needsMetadata(context), "entity invalidation follows resolved state");
            metadata(context, 1, true, false);
            expect(helper, push(context), 1, 0);

            // A lifecycle boundary consumes the old incarnation before reusing its ID.
            metadata(context, 1, false, true);
            context.updateEntityBounds(1, BOX.move(100, 0, 0));
            context.removeEntity(1);
            context.insertEntity(1, BOX, SectionPos.asLong(0, 0, 0), false, false);
            helper.assertTrue(needsMetadata(context), "reused ID starts with unresolved metadata");
            metadata(context, 1, true, false);
            expect(helper, push(context), 0, 1);

            // Repeated bounds updates must publish the last value independently per level.
            for (int index = 0; index < 513; index++) {
                context.updateEntityBounds(0, BOX.move(2 + index * .001, 0, 0));
            }
            other.updateEntityBounds(0, BOX.move(8, 0, 0));
            expect(helper, context.queryEntities(BOX.move(2.512, 0, 0)), 0);
            expect(helper, other.queryEntities(BOX.move(8, 0, 0)), 0);

            context.updateEntityBounds(0, BOX);
            context.insertEntity(2, BOX, SectionPos.asLong(0, 0, 0), false, false);
            expect(helper, context.queryEntities(SCAN), 0, 1, 2);
        }
    }

    private static void metadata(SpatialIndex context, int id, boolean selectable, boolean hard) {
        IndexUpdateFixture.metadata(context, id, selectable, false, true, true, null, CollisionRule.ALWAYS, hard);
    }

    private static boolean needsMetadata(SpatialIndex context) {
        return context.queryPushable(SCAN, -1, null, CollisionRule.ALWAYS, true, 0, (id, fields, epoch) -> false) == null;
    }

    private static QueryResult push(SpatialIndex context) {
        return context.queryPushable(SCAN, -1, null, CollisionRule.ALWAYS, true, 0, IndexUpdateFixture.RESOLVED);
    }

    private static void expect(GameTestHelper helper, QueryResult result, Integer... ids) {
        List<Integer> actual = new ArrayList<>();
        for (int index = 0; index < result.size(); index++) actual.add(result.get(index));
        helper.assertValueEqual(actual, List.of(ids), "ordered candidates after shared publications");
    }
}
