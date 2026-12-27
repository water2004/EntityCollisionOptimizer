package org.edtp.entitycollisionoptimizer.collision.entity;

import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team.CollisionRule;
import org.edtp.entitycollisionoptimizer.collision.CollisionCacheState;
import org.edtp.entitycollisionoptimizer.collision.CollisionTeams;
import org.edtp.entitycollisionoptimizer.collision.blocks.BlockCollisionQuery;
import org.edtp.entitycollisionoptimizer.collision.blocks.MovementColliders;
import org.edtp.entitycollisionoptimizer.gametest.mixin.EntityBodyTestAccess;
import org.edtp.entitycollisionoptimizer.gametest.mixin.EntityCollisionInvoker;

import java.util.ArrayList;
import java.util.List;

/** Contract checks for lazy metadata publication and reentrant world callbacks. */
public final class MetadataRefreshChecks {
    private MetadataRefreshChecks() { }

    public static void verify(GameTestHelper helper) {
        retainedCallbackCandidates(helper);
        nestedRemoval(helper);
        hardTypeFilter(helper);
        hardCallbackMovement(helper);
        lazyBodyBindings(helper);
        retainedHardCandidates(helper);
        metadataRequests(helper);
        spatialTeams(helper);
        independentLevels(helper);
        independentScoreboards(helper);
        staleSectionTransfer(helper);
        nestedQuery(helper);
        movementDuringRefresh(helper);
        retirementAndOutputGrowth(helper);
        restartedTeamEpoch(helper);
        predicateRevision(helper);
    }

    private static void lazyBodyBindings(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0);
            Probe target = fixture.add(0.1);
            Probe remote = fixture.add(64);
            target.pushable = false;
            try (var batch = fixture.collisions.collectPushable(source, null, CollisionRule.ALWAYS)) {
                helper.assertValueEqual(batch.size(), 0, "unpushable target omitted");
            }
            unbound(helper, source, target, remote);
            assertHardBounds(helper, source, target, new Entity[]{target}, "hard collider uses current Java bounds");
            unbound(helper, source, target, remote); // Hard geometry needs no pushing body either.

            target.pushable = true;
            ((CollisionCacheState) (Object) target).eco$invalidateCollisionCache();
            PlayerTeam blocked = new PlayerTeam(helper.getLevel().getScoreboard(), "eco-body-filter-test");
            blocked.setCollisionRule(CollisionRule.NEVER);
            target.team = blocked;
            try (var batch = fixture.collisions.collectPushable(source, null, CollisionRule.ALWAYS)) {
                helper.assertValueEqual(batch.size(), 0, "team-filtered target omitted");
            }
            unbound(helper, source, target, remote);

            target.team = null;
            fixture.expect(source, target);
            unbound(helper, source, target, remote); // Query metadata alone must never bind bodies.
            List<Entity> queryOnly = fixture.collisions.getPushableEntities(
                    source, source.getBoundingBox(), null, CollisionRule.ALWAYS);
            helper.assertValueEqual(queryOnly, List.of(target), "query-only candidates match the push query");
            List<Entity> remoteOnly = fixture.collisions.getPushableEntities(
                    null, remote.getBoundingBox(), null, CollisionRule.ALWAYS);
            helper.assertValueEqual(remoteOnly, List.of(remote), "explicit query bounds and null exclusion");
            unbound(helper, source, target, remote);
            try (var batch = fixture.collisions.collectPushable(source, null, CollisionRule.ALWAYS)) {
                helper.assertTrue(batch.size() == 1 && batch.target(0) == target, "resolved candidate bound");
                helper.assertTrue(((EntityBodyTestAccess) (Object) source).eco$bodyBinding() != null
                        && ((EntityBodyTestAccess) (Object) target).eco$bodyBinding() != null,
                        "nonempty batch binds source and target");
                int reads = target.pushReads;
                batch.applyPushRun(source, 0, 1);
                helper.assertValueEqual(target.pushReads, reads, "execution reuses the selected predicate");
                ((CollisionCacheState) (Object) target).eco$invalidateCollisionCache();
                batch.applyPushRun(source, 0, 1);
                helper.assertValueEqual(target.pushReads, reads + 1, "changed target refreshes before execution");
                int slot = fixture.bodies.trackedSlot(target);
                fixture.collisions.removeEntity(target);
                Probe replacement = fixture.add(0.1);
                helper.assertTrue(fixture.bodies.trackedSlot(replacement) != slot
                        && batch.target(0) == target, "open batch pins the removed target slot");
                fixture.collisions.getPushableEntities(source, source.getBoundingBox(), null, CollisionRule.ALWAYS);
                helper.assertValueEqual(queryOnly, List.of(target),
                        "query list keeps references across removal and nested queries");
                unbound(helper, replacement, remote);
            }
        }
    }

    private static void retainedHardCandidates(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0), target = fixture.add(.1);
            Entity[] candidates = fixture.collisions.hardCollisionEntities(source, source.getBoundingBox());
            helper.assertTrue(candidates.length == 1 && candidates[0] == target,
                    "hard query captures the original entity");
            int formerId = fixture.bodies.trackedSlot(target);
            fixture.collisions.removeEntity(target);
            Probe replacement = fixture.add(64);
            helper.assertValueEqual(fixture.bodies.trackedSlot(replacement), formerId,
                    "fixture reuses the former slot before bounds consumption");
            target.setBoundingBox(target.getBoundingBox().move(.25, 0, 0));
            assertHardBounds(helper, source, target, candidates,
                    "hard candidates retain identity but consume live bounds after slot reuse");
            unbound(helper, source, target, replacement);
        }
    }

    private static void assertHardBounds(GameTestHelper helper, Entity source, Entity target,
            Entity[] candidates, String label) {
        AABB bounds = target.getBoundingBox();
        AABB moving = bounds.move(-1, 0, 0);
        Vec3 requested = new Vec3(1, 0, 0);
        var shapes = new MovementColliders();
        BlockCollisionQuery.collect(helper.getLevel(), CollisionContext.of(source), source, bounds, candidates, shapes);
        Vec3 expected = EntityCollisionInvoker.eco$collideWithShapes(requested, moving, List.of(Shapes.create(bounds)));
        helper.assertValueEqual(shapes.clip(requested, moving), expected, label);
    }

    private static void retainedCallbackCandidates(GameTestHelper helper) {
        for (boolean typed : new boolean[]{false, true}) {
            try (var fixture = new Fixture(helper)) {
                Probe first = fixture.add(0), retired = fixture.add(.1);
                int retiredId = fixture.bodies.trackedSlot(retired);
                List<Entity> visited = new ArrayList<>();
                AbortableIterationConsumer<Entity> consumer = entity -> {
                    visited.add(entity);
                    if (entity == first) {
                        fixture.collisions.removeEntity(retired);
                        Probe replacement = fixture.add(.2);
                        helper.assertValueEqual(fixture.bodies.trackedSlot(replacement), retiredId,
                                "fixture reuses the slot during the outer traversal");
                        List<Entity> nested = new ArrayList<>();
                        fixture.collisions.getEntities(first.getBoundingBox(),
                                AbortableIterationConsumer.forConsumer(nested::add));
                        helper.assertValueEqual(nested, List.of(first, replacement),
                                "nested query sees the replacement");
                        var pushable = fixture.collisions.getPushableEntities(null, replacement.getBoundingBox(),
                                null, CollisionRule.ALWAYS);
                        helper.assertValueEqual(pushable, List.of(first, replacement),
                                "push query sees the replacement");
                    }
                    return Continuation.CONTINUE;
                };
                if (typed) {
                    fixture.collisions.getEntities(
                            EntityTypeTest.forClass(Probe.class), first.getBoundingBox(), consumer);
                } else {
                    fixture.collisions.getEntities(first.getBoundingBox(), consumer);
                }
                helper.assertValueEqual(visited, List.of(first, retired),
                        "suspended traversal retains identity across slot reuse and nested queries");
            }
        }
        try (var fixture = new Fixture(helper)) {
            Probe first = fixture.add(.1), second = fixture.add(.2), remote = fixture.add(64);
            int[] callbacks = {0};
            Zombie source = new Zombie(EntityTypes.ZOMBIE, helper.getLevel()) {
                @Override public boolean canCollideWith(Entity target) {
                    if (callbacks[0]++ == 0) fixture.collisions.getPushableEntities(null,
                            remote.getBoundingBox(), null, CollisionRule.ALWAYS);
                    return true;
                }
            };
            source.setPos(fixture.origin);
            fixture.collisions.addEntity(source);
            helper.assertValueEqual(List.of(fixture.collisions.hardCollisionEntities(source, source.getBoundingBox())),
                    List.of(first, second), "hard predicates retain their candidates across query buffer reuse");
        }
    }

    private static void nestedRemoval(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe first = fixture.add(0), retired = fixture.add(.1);
            AABB box = first.getBoundingBox();
            List<Entity> outer = new ArrayList<>(), inner = new ArrayList<>();
            Probe replacement = new Probe(helper.getLevel());
            replacement.setPos(fixture.origin.add(.2, 0, 0));
            fixture.collisions.getEntities(box, entity -> {
                outer.add(entity);
                if (entity == first) {
                    fixture.collisions.getEntities(box, candidate -> {
                        inner.add(candidate);
                        if (candidate == first) {
                            fixture.collisions.removeEntity(retired);
                            fixture.collisions.addEntity(replacement);
                        }
                        return Continuation.CONTINUE;
                    });
                }
                return Continuation.CONTINUE;
            });
            helper.assertValueEqual(inner, List.of(first, retired), "inner traversal retains its next entity");
            helper.assertValueEqual(outer, inner, "removal preserves every suspended reader of this section");
            List<Entity> current = new ArrayList<>();
            fixture.collisions.getEntities(box, AbortableIterationConsumer.forConsumer(current::add));
            helper.assertValueEqual(current, List.of(first, replacement), "the next traversal sees the new occupant");
        }
    }

    private static void hardCallbackMovement(GameTestHelper helper) {
        for (boolean enter : new boolean[]{false, true}) {
            try (var fixture = new Fixture(helper)) {
                Probe first = fixture.add(.1), later = fixture.add(.2);
                AABB inside = later.getBoundingBox();
                AABB outside = inside.move(3, 0, 0);
                later.setBoundingBox(enter ? outside : inside);
                Zombie source = new Zombie(EntityTypes.ZOMBIE, helper.getLevel()) {
                    @Override public boolean canCollideWith(Entity target) {
                        if (target == first) later.setBoundingBox(enter ? inside : outside);
                        return true;
                    }
                };
                source.setPos(fixture.origin);
                var hits = fixture.collisions.hardCollisionEntities(source, source.getBoundingBox());
                helper.assertValueEqual(List.of(hits), enter ? List.of(first, later) : List.of(first),
                        "hard collision predicates see live bounds of later targets");
            }
        }
    }

    private static void hardTypeFilter(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Zombie source = new Zombie(EntityTypes.ZOMBIE, helper.getLevel());
            source.setPos(fixture.origin);
            fixture.collisions.addEntity(source);
            helper.assertValueEqual(fixture.collisions.hardCollisionEntities(source, source.getBoundingBox()).length,
                    0, "no hard-capable types means no hard candidates");
            HardTypeProbe target = new HardTypeProbe(helper.getLevel());
            target.setPos(fixture.origin.add(.1, 0, 0));
            fixture.collisions.addEntity(target);
            var scan = source.getBoundingBox();
            helper.assertValueEqual(fixture.collisions.hardCollisionEntities(source, scan).length, 0,
                    "an initially spectating collider is filtered");
            target.spectator = false;
            ((CollisionCacheState) (Object) target).eco$invalidateCollisionCache();
            helper.assertValueEqual(List.of(fixture.collisions.hardCollisionEntities(source, scan)), List.of(target),
                    "leaving spectator mode must work before any push query");
            target.spectator = true;
            ((CollisionCacheState) (Object) target).eco$invalidateCollisionCache();
            helper.assertValueEqual(fixture.collisions.getPushableEntities(source, scan, null,
                    CollisionRule.ALWAYS), List.of(), "spectators cannot be pushed");
            target.spectator = false;
            ((CollisionCacheState) (Object) target).eco$invalidateCollisionCache();
            helper.assertValueEqual(List.of(fixture.collisions.hardCollisionEntities(source, scan)), List.of(target),
                    "a push exclusion cannot remove a hard-capable type from the index");
            helper.assertValueEqual(fixture.collisions.getPushableEntities(source, scan, null,
                    CollisionRule.ALWAYS), List.of(target), "push eligibility refreshes independently");

            Zombie untracked = new Zombie(EntityTypes.ZOMBIE, helper.getLevel());
            untracked.setPos(fixture.origin);
            Entity[] nearby = fixture.collisions.hardCollisionEntities(untracked, untracked.getBoundingBox());
            helper.assertValueEqual(List.of(nearby), List.of(target), "untracked source still sees colliders");
            helper.assertTrue(fixture.bodies.trackedSlot(untracked) < 0,
                "a query must not register its source in the level index");
            fixture.collisions.removeEntity(target);
            helper.assertValueEqual(fixture.collisions.hardCollisionEntities(source, source.getBoundingBox()).length,
                    0, "removing the last hard-capable type empties the lookup");
        }
        try (var fixture = new Fixture(helper)) {
            Zombie source = new Zombie(EntityTypes.ZOMBIE, helper.getLevel()) {
                @Override public boolean canCollideWith(Entity other) { return true; }
            };
            Zombie target = new Zombie(EntityTypes.ZOMBIE, helper.getLevel());
            source.setPos(fixture.origin);
            target.setPos(fixture.origin.add(.1, 0, 0));
            fixture.collisions.addEntity(source);
            fixture.collisions.addEntity(target);
            Entity[] hard = fixture.collisions.hardCollisionEntities(source, source.getBoundingBox());
            helper.assertTrue(hard.length == 1 && hard[0] == target,
                    "custom broad collision predicates still inspect non-hard targets");
        }
    }

    private static final class HardTypeProbe extends Zombie {
        boolean spectator = true;
        HardTypeProbe(ServerLevel level) { super(EntityTypes.ZOMBIE, level); }
        @Override public boolean isSpectator() { return spectator; }
        @Override public boolean isPushable() { return true; }
        @Override public boolean canBeCollidedWith(Entity other) { return true; }
    }

    private static void unbound(GameTestHelper helper, Probe... entities) {
        for (Probe entity : entities) {
            helper.assertTrue(((EntityBodyTestAccess) (Object) entity).eco$bodyBinding() == null,
                    "filtered or query-only entity must remain unbound");
        }
    }

    private static void metadataRequests(GameTestHelper helper) {
        AABB near = new AABB(0, 0, 0, 1, 1, 1);
        try (var context = new SpatialIndex()) {
            for (int id = 0; id < 5; id++) {
                boolean remote = id == 2;
                context.insertEntity(id, remote ? near.move(160, 0, 0) : near,
                        SectionPos.asLong(remote ? 10 : 0, 0, 0), SectionMembers.BATCH_PUSH
                                | (id == 1 ? SectionMembers.HARD : 0) | (id != 3 ? SectionMembers.DERIVED_TEAM : 0));
                context.updatePushState(id, id != 4, false);
                context.updateEntityTeam(id, null, CollisionRule.ALWAYS, 0);
            }
            // Registration publishes hard eligibility without invoking any Java predicate.
            var hard = IndexUpdateFixture.intersections(context, near, 0, true);
            helper.assertTrue(hard.size() == 1 && hard.get(0) == 1, "hard eligibility at insertion");
            List<Integer> requests = new ArrayList<>();
            SpatialIndex.MetadataResolver resolve = (id, fields, epoch) -> {
                helper.assertValueEqual(id, 1, "only the intersecting selectable derived team is stale");
                requests.add(fields);
                if ((fields & SectionMembers.STATE_MISSING) != 0) context.updatePushState(id, true, false);
                if ((fields & SectionMembers.TEAM_MISSING) != 0) {
                    context.updateEntityTeam(id, null, CollisionRule.ALWAYS, epoch);
                }
                return true;
            };
            context.queryPushable(near, 0, null, CollisionRule.ALWAYS, true, 1, resolve);
            context.invalidatePushState(1);
            context.queryPushable(near, 0, null, CollisionRule.ALWAYS, true, 2, resolve);
            context.invalidatePushState(1);
            context.updatePushState(1, true, false);
            var ready = context.queryPushable(near, 0, null, CollisionRule.ALWAYS, true, 2, resolve);
            helper.assertValueEqual(ready.size(), 2, "same-query retry reuses its team epoch");
            context.queryPushable(near, 0, null, CollisionRule.ALWAYS, true, 3, resolve);
            int team = SectionMembers.TEAM_MISSING;
            helper.assertValueEqual(requests, List.of(team, team | SectionMembers.STATE_MISSING, team),
                    "independent state and team refreshes");
        }
    }

    private static void independentLevels(GameTestHelper helper) {
        try (var local = new Fixture(helper); var other = new Fixture(helper)) {
            Probe source = local.add(0), target = local.add(.1);
            Probe otherSource = other.add(0), otherTarget = other.add(.1);
            target.pushable = false;
            local.expect(source);
            other.expect(otherSource, otherTarget);
            int reads = otherTarget.pushReads;
            target.pushable = true;
            local.collisions.blocksChanged();
            local.expect(source, target);
            other.expect(otherSource, otherTarget);
            helper.assertValueEqual(otherTarget.pushReads, reads, "block changes are level-local");
        }
    }

    private static void independentScoreboards(GameTestHelper helper) {
        var active = (CollisionTeams) helper.getLevel().getScoreboard();
        ServerScoreboard isolated = new ServerScoreboard(helper.getLevel().getServer()) {
            @Override public void onTeamChanged(PlayerTeam team) { } // No packets for this detached board.
        };
        var other = (CollisionTeams) isolated;
        long before = active.eco$teamRevision();
        long initial = other.eco$teamRevision();
        new PlayerTeam(isolated, "eco-isolated").setCollisionRule(CollisionRule.NEVER);
        helper.assertTrue(other.eco$teamRevision() != initial, "rule changes invalidate the owning scoreboard");
        helper.assertValueEqual(active.eco$teamRevision(), before, "a different scoreboard remains valid");
    }

    private static void staleSectionTransfer(GameTestHelper helper) {
        try (var index = new SpatialIndex()) {
            AABB box = new AABB(0, 0, 0, 1, 1, 1);
            index.insertEntity(0, box, SectionPos.asLong(0, 0, 0), SectionMembers.BATCH_PUSH);
            index.insertEntity(1, box.move(160, 0, 0), SectionPos.asLong(10, 0, 0), SectionMembers.BATCH_PUSH);
            for (int id = 0; id < 2; id++) {
                index.updatePushState(id, true, false);
                index.updateEntityTeam(id, null, CollisionRule.ALWAYS, 0);
            }
            index.teamRevisionAtQuery++;
            List<Integer> refreshed = new ArrayList<>();
            SpatialIndex.MetadataResolver resolver = (id, fields, epoch) -> {
                if ((fields & SectionMembers.TEAM_MISSING) != 0) {
                    refreshed.add(id);
                    index.updateEntityTeam(id, null, CollisionRule.ALWAYS, epoch);
                }
                index.updatePushState(id, true, false);
                return true;
            };
            index.queryPushable(box, -1, null, CollisionRule.ALWAYS, true, 1, resolver);
            helper.assertValueEqual(refreshed, List.of(0), "only the queried section refreshes teams");
            index.updateEntityBounds(1, box);
            index.updateEntitySection(1, SectionPos.asLong(0, 0, 0));
            index.queryPushable(box, -1, null, CollisionRule.ALWAYS, true, 2, resolver);
            helper.assertValueEqual(refreshed, List.of(0, 1),
                    "moving from a stale section preserves team invalidation");
        }
    }

    private static void spatialTeams(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0);
            Probe near = fixture.add(0.1);
            Probe remote = fixture.add(1_000_000);
            helper.assertTrue(near.pushReads == 0 && remote.pushReads == 0, "insertion must not evaluate pushability");
            fixture.expect(source, near);
            int pushReads = near.pushReads;
            int teamReads = near.teamReads;
            PlayerTeam blocked = new PlayerTeam(helper.getLevel().getScoreboard(), "eco-derived-test");
            blocked.setCollisionRule(CollisionRule.NEVER);
            near.team = blocked; // An owner-derived team can change without a scoreboard revision.
            fixture.expect(source);
            near.team = null;
            fixture.expect(source, near);
            helper.assertValueEqual(near.pushReads, pushReads, "team-only refresh must not evaluate pushability");
            helper.assertValueEqual(near.teamReads, teamReads + 2, "derived team is read live per spatial query");
            helper.assertTrue(remote.pushReads == 0 && remote.teamReads == 0,
                    "remote derived teams must not be read by a local query");
        }
    }

    private static void nestedQuery(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0);
            Probe first = fixture.add(0.1);
            Probe second = fixture.add(0.2);
            Probe innerSource = fixture.add(64);
            Probe innerTarget = fixture.add(64.1);
            first.onTeam = () -> fixture.expect(innerSource, innerTarget);
            // Inner queries overwrite the shared PushQuery and its count, even without membership changes.
            fixture.expect(source, first, second);
            helper.assertTrue(first.teamReads == 1 && second.teamReads == 1,
                    "restarting after a nested query must preserve refreshed teams");
        }
    }

    private static void movementDuringRefresh(GameTestHelper helper) {
        for (boolean nested : new boolean[]{false, true}) {
            try (var fixture = new Fixture(helper)) {
                Probe source = fixture.add(0), earlier = fixture.add(.1), later = fixture.add(.2);
                for (int i = 0; i < 256; i++) fixture.add(0).pushable = false;
                later.onTeam = () -> {
                    earlier.setBoundingBox(earlier.getBoundingBox().move(4, 0, 0));
                    // This can drain pending bounds before the suspended push scan resumes.
                    if (nested) fixture.collisions.getEntities(source.getBoundingBox(), e -> Continuation.ABORT);
                };
                fixture.expect(source, later);
            }
        }
    }

    private static void retirementAndOutputGrowth(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0);
            Probe first = fixture.add(0.1);
            Probe retired = fixture.add(0.2);
            Probe innerSource = fixture.add(64);
            Probe innerTarget = fixture.add(64.1);
            Probe[] replacement = new Probe[1];
            int retiredId = fixture.bodies.trackedSlot(retired);
            first.onPush = () -> {
                fixture.collisions.removeEntity(retired);
                replacement[0] = fixture.add(0.3);
                helper.assertValueEqual(fixture.bodies.trackedSlot(replacement[0]), retiredId,
                        "fixture reuses retired slot");
                // Grow the index before a nested query reuses the result buffer.
                for (int index = 0; index < 768; index++) fixture.add(256 + index);
                fixture.expect(innerSource, innerTarget);
            };
            // The outer scan creates the replacement in its callback. Read its identity after the scan.
            var actual = fixture.collisions.getPushableEntities(source, source.getBoundingBox(),
                null, CollisionRule.ALWAYS);
            helper.assertValueEqual(actual, List.of(first, replacement[0]), "live candidates after slot reuse");
            helper.assertTrue(retired.pushReads == 0 && retired.teamReads == 0,
                    "retired requests must not be refreshed or published into a reused slot");
        }
    }

    private static void predicateRevision(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0);
            Probe target = fixture.add(0.1);
            target.onPush = () -> {
                target.pushable = false;
                ((CollisionCacheState) (Object) target).eco$invalidateCollisionCache();
            };
            fixture.expect(source);
            helper.assertValueEqual(target.pushReads, 2, "predicate result predating its revision must be recomputed");
            helper.assertValueEqual(target.teamReads, 0, "non-selectable target needs no team lookup");
        }
    }

    private static void restartedTeamEpoch(GameTestHelper helper) {
        try (var fixture = new Fixture(helper)) {
            Probe source = fixture.add(0);
            Probe first = fixture.add(0.1);
            Probe second = fixture.add(0.2);
            Probe owner = fixture.add(64);
            PlayerTeam blocked = new PlayerTeam(helper.getLevel().getScoreboard(), "eco-retired-owner");
            blocked.setCollisionRule(CollisionRule.NEVER);
            second.onPush = () -> {
                first.team = blocked;
                fixture.collisions.removeEntity(owner);
            };
            fixture.expect(source, second);
            helper.assertValueEqual(first.teamReads, 2, "world restart must reread an earlier derived team");
        }
    }

    private static final class Fixture implements AutoCloseable {
        final GameTestHelper helper;
        final LevelCollisions collisions;
        final CollisionStateTable bodies;
        final Vec3 origin;

        Fixture(GameTestHelper helper) {
            collisions = new LevelCollisions(helper.getLevel());
            this.helper = helper;
            origin = helper.absoluteVec(new Vec3(2, 2, 2));
            bodies = BodyFixture.bodies(collisions);
        }

        Probe add(double offset) {
            Probe entity = new Probe(helper.getLevel());
            entity.setPos(origin.add(offset, 0, 0));
            entity.pushReads = entity.teamReads = 0;
            collisions.addEntity(entity);
            return entity;
        }

        void expect(Probe source, Probe... targets) {
            List<Entity> actual = collisions.getPushableEntities(source, source.getBoundingBox(),
                null, CollisionRule.ALWAYS);
            helper.assertValueEqual(actual, List.of(targets), "live candidates after callback");
        }

        @Override
        public void close() {
            collisions.close();
        }
    }

    private static final class Probe extends Zombie {
        int pushReads, teamReads;
        boolean pushable = true;
        PlayerTeam team;
        Runnable onPush, onTeam;

        Probe(ServerLevel level) {
            super(EntityTypes.ZOMBIE, level);
        }

        @Override
        public boolean isPushable() {
            pushReads++;
            boolean result = pushable;
            Runnable callback = onPush;
            onPush = null;
            if (callback != null) callback.run();
            return result;
        }

        @Override
        public PlayerTeam getTeam() {
            teamReads++;
            Runnable callback = onTeam;
            onTeam = null;
            if (callback != null) callback.run();
            return team;
        }

        @Override
        public boolean canBeCollidedWith(Entity source) {
            return true;
        }
    }
}
