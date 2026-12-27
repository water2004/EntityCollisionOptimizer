<p align="center">
  <img src="src/main/resources/assets/entity_collision_optimizer/icon.png" width="180" alt="实体碰撞优化图标">
</p>

<h1 align="center">实体碰撞优化</h1>

<p align="center">面向 Minecraft Fabric 服务器的原版等价实体碰撞加速。</p>

<p align="center"><a href="README.md">English</a> | <strong>简体中文</strong></p>

---

实体碰撞优化（ECO）是一款纯 Java 的 Fabric 服务端模组。它加速实体查询、推挤和移动碰撞，保留原版的碰撞顺序、队伍规则和挤压伤害机制。玩家连接服务器时无需安装。

## 哪些场景适合使用 ECO？

刷怪塔、运输系统等装置可能让大量实体挤在一起，服务器每 tick 都要花时间判断哪些实体相交、如何推挤和移动。ECO 专门优化这部分计算。如果服务器主要受生物 AI、寻路或区块生成影响，改善可能有限。

## 密集碰撞性能

在 Minecraft 26.3 的 GameTest 中，将 **1,500 只僵尸集中在 1 × 1 的围栏内**，原版的每 tick 耗时中位数为 **672.4 ms**，单装 Lithium 为 **394.1 ms**，同时安装 Lithium 和 ECO 为 **34.5 ms**。图中虚线表示维持 20 TPS 时每 tick 的 50 ms 预算。

![原版在 500 只僵尸时首次超过 50 MSPT，单装 Lithium 在 700 只时首次超过。Lithium 与 ECO 同时安装时，所有实测档位均低于 50 MSPT。](docs/images/comparison/mspt-vs-entity-zh.png)

<details>
<summary>测试条件与数据</summary>

三组测试在同一台机器上运行，均使用 Minecraft 26.3、Fabric Loader 0.19.5、Fabric API 0.161.0 和 Microsoft OpenJDK 25.0.2。原版基线仅加载 GameTest 所需组件，另外两组分别加装 Lithium 0.26.2，以及 Lithium 0.26.2 和 ECO（提交 `7544e36`）。

每组从 100 只僵尸开始，每次增加 100 只，直至 1,500 只。保留生物 AI 和推挤，关闭挤压伤害以维持数量。首档预热 200 tick，此后每档预热 40 tick，再记录连续 80 tick 的服务端耗时。阴影表示第 25 至第 75 百分位。

[查看实测数据（CSV）](docs/images/comparison/mspt-vs-entity.csv)。每种配置各跑一次，展示高密度下碰撞开销随数量的变化。实际收益取决于硬件、模组组合和实体分布。

</details>

## 工作原理

ECO 按区段将实体碰撞箱的各个坐标存入独立的 Java 数组。在密集区段，先用位掩码筛选候选实体，再逐一判断碰撞箱是否相交。候选实体保留原版插入顺序，数量不设上限。

对连续使用原版公式的实体对，ECO 批量处理推挤，每次速度变化立即对下一对实体生效。遇到自定义推挤逻辑时，仍按原顺序调用。移动时先排除不可能碰撞的方块，再根据当前实体和世界状态计算其余方块的碰撞形状。

## 环境要求

| 组件 | 要求 |
| --- | --- |
| Minecraft | 26.1.x |
| 模组加载器 | Fabric Loader 0.17.0 或更高版本 |
| 依赖 | 适用于 Minecraft 26.1.x 的 Fabric API 0.145.1 或更高版本 |
| Java | 25 |

## 安装

1. 在服务端安装 Fabric Loader 和 Fabric API。
2. 从 [GitHub Releases](https://github.com/water2004/EntityCollisionOptimizer/releases) 下载对应 Minecraft 版本的 JAR，放入服务端的 `mods` 目录。

ECO 无需本地库或额外的 JVM 参数。启动服务器后，运行 `/eco`，看到 `Java SoA` 即表示加载成功。

## 兼容性

- 可以与 Lithium（锂）和 Carpet 一同安装。与 Lithium 重叠的服务端碰撞检查由 ECO 接管。
- 本模组有意忽略 Carpet 的 `maxEntityCollisions` 上限；限制碰撞候选数量不属于本项目的职责。原版 `maxEntityCramming` 挤压伤害规则仍然生效。
- 不修改存档格式，也不注册需要同步到客户端的内容。
- 当前以原版实体为兼容目标，不保证其他模组自定义实体或直接替换同一碰撞路径的实现能够正常工作。
- 不保证与 Async 的兼容性，也不承诺安装 Async 后的性能收益。

如遇到可以稳定复现的问题，请通过 [Issue Tracker](https://github.com/water2004/EntityCollisionOptimizer/issues) 报告。

## 分支维护者

| Minecraft | 分支 | 维护者 |
| --- | --- | --- |
| 26.4.1 | [`main`](https://github.com/water2004/EntityCollisionOptimizer/tree/main) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 26.3 | [`26.3`](https://github.com/water2004/EntityCollisionOptimizer/tree/26.3) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 26.2 | [`26.2`](https://github.com/water2004/EntityCollisionOptimizer/tree/26.2) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 26.1.x | [`26.1`](https://github.com/water2004/EntityCollisionOptimizer/tree/26.1) | <a href="https://github.com/water2004"><img src="https://avatars.githubusercontent.com/u/64115064?v=4&amp;s=80" width="40" height="40" alt="water2004"></a> [@water2004](https://github.com/water2004) |
| 1.21.11 | [`1.21.11`](https://github.com/water2004/EntityCollisionOptimizer/tree/1.21.11) | <a href="https://github.com/Byx070531"><img src="https://avatars.githubusercontent.com/u/178852023?v=4&amp;s=80" width="40" height="40" alt="Byx070531"></a> [@Byx070531](https://github.com/Byx070531) |
| 1.21.1 | [`1.21.1`](https://github.com/water2004/EntityCollisionOptimizer/tree/1.21.1) | <a href="https://github.com/FishPorridge233"><img src="https://avatars.githubusercontent.com/u/103174984?v=4&amp;s=80" width="40" height="40" alt="FishPorridge233"></a> [@FishPorridge233](https://github.com/FishPorridge233) |

开发与贡献指引见[贡献指南](CONTRIBUTING_zh.md)。

## 许可证

实体碰撞优化使用 [MIT License](LICENSE)。

本项目的灵感来自 [Accelerated Recoiling](https://github.com/wiyuka-owo/AcceleratedRecoiling)。
