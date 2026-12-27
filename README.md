<p align="center">
  <img src="src/main/resources/assets/entity_collision_optimizer/icon.png" width="180" alt="Entity Collision Optimizer logo">
</p>

<h1 align="center">Entity Collision Optimizer</h1>

<p align="center">Vanilla-accurate entity collision acceleration for Minecraft Fabric servers.</p>

<p align="center"><strong>English</strong> | <a href="README_zh.md">简体中文</a></p>

---

Entity Collision Optimizer (ECO) is a pure Java mod that speeds up entity queries, pushing and movement collisions on Fabric servers. It preserves vanilla collision order and rules, including entity cramming. Connecting players do not need to install it.

## Where ECO helps

Crowded mob farms and transport systems can spend much of each tick checking which entities touch and how they move. ECO targets that work. Servers limited by AI, pathfinding or chunk generation may see little change.

## Performance in crowded spaces

In a Minecraft 26.3 GameTest with **1,500 zombies in a single block**, median tick time was **672.4 ms for Vanilla**, **394.1 ms with Lithium** and **34.5 ms with Lithium + ECO**. The dashed line marks the 50 ms budget for 20 ticks per second.

![Median tick time first exceeded 50 MSPT at 500 zombies for Vanilla and 700 for Lithium. Lithium with ECO stayed below 50 MSPT at every measured count.](docs/images/comparison/mspt-vs-entity.png)

<details>
<summary>Test setup and measurements</summary>

All three runs used Minecraft 26.3, Fabric Loader 0.19.5, Fabric API 0.161.0 and Microsoft OpenJDK 25.0.2 on the same machine. The Vanilla baseline loaded only the components needed for GameTest. The other two runs added Lithium 0.26.2, one with ECO (commit `7544e36`) and one without.

Each run started with 100 zombies in a 1 × 1 enclosure and added 100 at a time up to 1,500. AI and pushing stayed enabled. Cramming damage was disabled to keep the population stable. After 200 warm-up ticks at the first count and 40 at each later count, we measured 80 server ticks per point. Shading shows the 25th to 75th percentiles.

[View the measurements (CSV)](docs/images/comparison/mspt-vs-entity.csv). Each configuration ran once. This deliberately dense workload illustrates how collision costs scale. Results depend on the hardware, mod set and layout.

</details>

## How it works

ECO stores bounding-box coordinates in Java arrays for each entity section. In crowded sections, bit masks narrow down the candidates before exact collision checks. Candidates stay in vanilla insertion order, with no cap on the number of collisions.

ECO processes consecutive vanilla pushes in batches. Each velocity change is visible to the next pair, and custom push methods run in their original order. For movement, ECO skips blocks that cannot collide and evaluates the remaining shapes against the current entity and world state.

## Requirements

| Component | Requirement |
| --- | --- |
| Minecraft | 26.4.x |
| Mod loader | Fabric Loader 0.20.0 or newer |
| Dependency | A Minecraft 26.4.x-compatible Fabric API 0.169.3 or newer |
| Java | 25 |

## Installation

1. Install Fabric Loader and Fabric API on the server.
2. Download the JAR for your Minecraft version from [GitHub Releases](https://github.com/water2004/EntityCollisionOptimizer/releases) and place it in the server’s `mods` directory.

ECO requires no native libraries or extra JVM flags. After starting the server, run `/eco` and check for `Java SoA` to confirm that ECO loaded.

## Compatibility

- ECO works alongside Lithium and Carpet. It takes over the server collision checks that overlap with Lithium.
- Carpet's `maxEntityCollisions` limit is intentionally ignored. Limiting the number of collision candidates is outside this mod's scope. Vanilla's `maxEntityCramming` damage rule still applies.
- The mod does not change the save format or register content that must be synchronized to clients.
- Vanilla entities are the compatibility target. Custom entities or mods that directly replace the same collision paths are not currently guaranteed to work.
- Compatibility and performance benefits with Async are not guaranteed.

Please report reproducible problems through the [issue tracker](https://github.com/water2004/EntityCollisionOptimizer/issues).

## Branch maintainers

| Minecraft | Branch | Maintainer |
| --- | --- | --- |
| 26.4.x | [`main`](https://github.com/water2004/EntityCollisionOptimizer/tree/main) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 26.3 | [`26.3`](https://github.com/water2004/EntityCollisionOptimizer/tree/26.3) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 26.2 | [`26.2`](https://github.com/water2004/EntityCollisionOptimizer/tree/26.2) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 26.1.x | [`26.1`](https://github.com/water2004/EntityCollisionOptimizer/tree/26.1) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 1.21.11 | [`1.21.11`](https://github.com/water2004/EntityCollisionOptimizer/tree/1.21.11) | <a href="https://github.com/Byx070531"><img src="https://avatars.githubusercontent.com/u/178852023?v=4&amp;s=80" width="40" height="40" alt="Byx070531"></a> [@Byx070531](https://github.com/Byx070531) |
| 1.21.1 | [`1.21.1`](https://github.com/water2004/EntityCollisionOptimizer/tree/1.21.1) | <a href="https://github.com/FishPorridge233"><img src="https://avatars.githubusercontent.com/u/103174984?v=4&amp;s=80" width="40" height="40" alt="FishPorridge233"></a> [@FishPorridge233](https://github.com/FishPorridge233) |

For development and contribution guidelines, see [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Entity Collision Optimizer is available under the [MIT License](LICENSE).

[Accelerated Recoiling](https://github.com/wiyuka-owo/AcceleratedRecoiling) inspired this project.
