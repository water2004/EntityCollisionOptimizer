# Test suites

The project keeps correctness contracts, cross-process integration scenarios, and performance
benchmarks separate. Each Gradle invocation enables exactly one suite.

## Contract and unit GameTests

```powershell
.\gradlew.bat runGameTest -PunitTest
```

Unit GameTests load ECO and can inspect its internal state. The sources live under `src/gametest`.
Only the manifest under `src/unitTest` enables the reference and observation mixins.

For same-process comparisons, `VanillaReference` scopes the reference path to the call and its
nested callbacks. It uses Minecraft's section traversal, hard-collision predicate, collider
collection and shape clipping. Push checks use the vanilla selector and virtual `doPush` calls.
Probes fail if a reference operation enters the corresponding ECO query, movement or batch path.
Tests that need real server ticks run in separate processes.

With `-PcompatModsDir=<directory>` containing Lithium, the optional pushable-query contract also
checks its adapter against vanilla section traversal, including explicit query bounds, captured
team rules, candidate order and custom-predicate callbacks. Without Lithium, this check is skipped.

Block-intersection contracts use vanilla's block iterator as the oracle. They cover live collision
contexts, palette updates and first-hit termination; with Lithium present they also exercise its
bridge and verify that hard-entity, world-border and liquid checks remain the caller's responsibility.

Shared index publications cover ordered bounds/section/metadata updates, all query boundaries,
removal and ID reuse, coalesced updates between queries, and per-level isolation. Metadata
callback reentry is covered separately by `metadataReentryContract`.

Untyped entity queries use independent section traversal as the oracle. Ordinary typed class
queries inspect existing collections until the first matching section: empty queries stop,
selective queries retain Java traversal, and dense queries use one index scan. This is a
query-plan estimate, not a guarantee about the remaining sections. Exact/custom tests stay in
Java. Contracts cover subclasses, custom filters, order, nested queries, selective/empty dispatch,
cross-section abort and indexed callback limits. Index probes detect omissions and reordering.
Typed expectations use fixture classes and untyped section order, not the same typed path.

Block-mask cursor contracts use an independent per-block halo oracle, including negative
coordinates, missing sections, nested scans and live palette changes between candidates.
Packed-row updates cover every column and flag combination while checking untouched columns
and planes; early-return reuse checks that pooled cursor progress starts afresh.
Block-intersection tests also compare shape callback order after callback-driven palette writes
and a nested query against Minecraft's iterator.

Movement contracts check Java-owned position/bounds, captured scan geometry and body ownership
across table growth, transfer and retirement. Java clipping is compared with vanilla's unreplaced
geometry primitive across block states, custom voxel grids, translated shapes and signed-zero edges.
Numeric block/bounds colliders also cover mixed candidate order, storage growth/reuse and exact
step-height planes; subdivided and custom shapes retain the general voxel path.
Movement publication, nested callbacks, support short-circuiting and step attempts retain separate coverage.
Body-slot checks cover owner-qualified reuse, nested-lease retirement cancellation and recycled slots.
Spatial-to-body associations also cover ownership transfer, index growth and slot reuse during a lease.
Batch ownership checks cover index-serialized release, deferred retirement, pool reuse and batch
execution after another lease grows the table. These contracts do not establish Async compatibility.
Serial body-access checks cover blocked readers during table growth, first binding against
raw-field writes and concurrent transfers. Test probes verify index and body ownership.
Sync flag checks cover growth, detachment and slot reuse while body access is held.
Query callback snapshots retain entity identity through ID reuse and query scratch reuse.

## Cross-process integration GameTests

```powershell
.\gradlew.bat runGameTest -PintegrationTest
```

The `vanilla-gametest` project first runs the integration scenarios without Entity Collision
Optimizer and records their traces. The root project then runs the same source with the mod and
requires byte-for-byte equality. Integration scenarios use normal server ticks and public
Minecraft/Fabric APIs. Keep optimizer imports and unit-test mixins out of these scenarios.

Each scenario owns a fixed, non-overlapping arena, restores it after completion, and writes a
separate trace through `CrossProcessTrace`.

The chunk-load scenario observes 24 ticks across entity-ticking, block-ticking and loaded-only
chunks. Its trace covers movement, collisions and activation at chunk boundaries, plus round
trips between dimensions with absolute, retained and rotated momentum.

Both runs use `src/integrationTest/java` and `src/integrationTestShared/resources`. Register the
scenario in `src/integrationTest/resources` and `vanilla-gametest/src/main/resources`.

## Performance benchmarks

```powershell
.\gradlew.bat runGameTest -Pbenchmark
```

Benchmarks measure workloads and validate only the benchmark fixture itself. They are not counted
as correctness tests and use the entrypoint manifest under `src/benchmarkTest`.

The GameTest server in Minecraft 26.3 and 26.4.x selects `minecraft:flat_all_dimensions`, so the world-preset
override uses `flat_all_dimensions.json` to include the empty-layer `benchmark_void` dimension.
Minecraft 26.1 and 26.2 select `minecraft:flat` and use `flat.json`.

The workloads cover falling zombies, an elder-guardian void pipe, unpushable climbing zombies,
tamed cats and wolves in separate pens, and mixed boat and piglin collisions. The pet workload uses 512 cats and 512 wolves in 32
stone pens for 1000 ticks. Pets retain normal AI/gravity and are ordered to sit; invulnerability
keeps the population fixed. Half inherit a connected survival owner's `ALWAYS` team and half
have a UUID-only offline owner. This exercises spatially local derived-team resolution through
normal entity ticks, not manually repeated collision queries. It is a repeatable workload,
not a copy of an issue reporter's world or a chunk-unloading/CME reproduction.

Run just the pet workload when profiling it:

```powershell
.\gradlew.bat runGameTest -Pbenchmark -PgameTestFilter=entity_collision_optimizer-benchmark-gametest:tamed_animal_benchmark_separated_pens
```

Use `-PcompatModsDir=<directory>` for an optional local mod stack. Timing, measurement-window
markers, fixture validation and cleanup use the same runner as the other benchmarks. Owner
connections, scoreboard teams and newly forced chunks are released after the workload; chunks
already forced by the test framework are preserved.

`mixed_collision_benchmark_dense_hard_and_soft_entities` exercises normal movement and pushing
with 600 zombified piglins and 20 boats in one section. It warms up for 1200 ticks, then measures
400 ticks. AI and gravity remain enabled; invulnerability keeps the population fixed. This is a
controlled hard/soft-candidate workload, not a reproduction of a particular piglin farm.
