package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.Team.CollisionRule;
import org.edtp.entitycollisionoptimizer.EntityCollisionOptimizer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Vertical cell crossings, half-open faces and multi-cell deduplication against Java AABB math. */
public final class VerticalIndexChecks {
    public static void verify(GameTestHelper helper) {
        int queries = 0;
        for (int count : new int[]{2, 8, 20}) {
            try (var context = new SpatialIndex()) {
                for (int anchor : new int[]{-17, -4, -1, 0, 1, 15, 16}) {
                    for (int phase = 0; phase < 9; phase++) {
                        AABB[] boxes = new AABB[count];
                        for (int id = 0; id < count; id++) {
                            double y = anchor + ((id + phase) % 3) * 3;
                            if (id % 4 == 0) {
                                y = phase % 3 == 0 ? Math.nextDown(y)
                                        : phase % 3 == 1 ? y : Math.nextUp(y);
                            }
                            // Tall targets span multiple floors; small targets touch exact integer faces.
                            double height = id % 5 == 0 ? 5.0 : id % 2 == 0 ? 1.0 : 1.95;
                            // Vary horizontal overlap independently of height.
                            double x = -0.3 + (id % 3) * 0.2;
                            double z = -0.3 + (id / 3 % 3) * 0.2;
                            boxes[id] = new AABB(x, y, z, x + 0.6, y + height, z + 0.6);
                        }
                        for (int id = count - 1; id >= 0; id--) {
                            double y = boxes[id].minY;
                            context.insertEntity(id, boxes[id], SectionPos.asLong(0, section(y), 0),
                                    id % 2 == 0 ? SectionMembers.HARD : 0);
                            IndexUpdateFixture.metadata(context, id, true, false, null, CollisionRule.ALWAYS);
                        }
                        for (int source = 0; source < count; source++) {
                            AABB box = boxes[source];
                            List<Integer> overlaps = new ArrayList<>();
                            List<Integer> pushable = new ArrayList<>();
                            for (int id = 0; id < count; id++) {
                                if (!box.intersects(boxes[id])) continue;
                                overlaps.add(id);
                                if (id == source) continue;
                                int y = section(boxes[id].minY);
                                if (y >= section(box.minY - 4) && y <= section(box.maxY)) pushable.add(id);
                            }
                            pushable.sort(Comparator.<Integer>comparingLong(id ->
                                            SectionPos.asLong(0, section(boxes[id].minY), 0))
                                    .thenComparingInt(id -> count - id));
                            String label = "anchor=" + anchor
                                    + " phase=" + phase + " source=" + source;
                            equalSet(helper, IndexUpdateFixture.intersections(context, box, -1, false),
                                    overlaps, label);
                            helper.assertValueEqual(ids(context.queryPushable(box, source, null, CollisionRule.ALWAYS, true, 0, IndexUpdateFixture.RESOLVED)),
                                    pushable, "ordered vertical push " + label);
                            for (boolean hardOnly : new boolean[]{false, true}) {
                                AABB scan = box.expandTowards(0, phase % 2 == 0 ? 4 : -4, 0);
                                List<Integer> expected = new ArrayList<>();
                                for (int id = 0; id < count; id++) {
                                    if (id != source && (!hardOnly || id % 2 == 0)
                                            && scan.intersects(boxes[id])) expected.add(id);
                                }
                                equalSet(helper, IndexUpdateFixture.intersections(context, scan, source, hardOnly),
                                        expected, "vertical hard sweep " + label);
                            }
                            queries += 4;
                        }
                        for (int id = 0; id < count; id++) context.removeEntity(id);
                    }
                }
            }
        }
        EntityCollisionOptimizer.LOGGER.info(
                "ECO_VERTICAL_INDEX_CHECKS entities=2,8,20 queries={} ordered=true result=passed",
                queries);
    }

    private static int section(double y) { return SectionPos.posToSectionCoord(y); }

    private static List<Integer> ids(PushQuery result) {
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < result.size(); i++) ids.add(result.get(i));
        return ids;
    }

    private static void equalSet(GameTestHelper helper, List<Integer> actual,
                                 List<Integer> expected, String label) {
        helper.assertTrue(actual.size() == expected.size() && new HashSet<>(actual).equals(new HashSet<>(expected)),
                label + " expected=" + expected + " actual=" + actual);
    }
}
