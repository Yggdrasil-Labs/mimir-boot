---
updated: 2026-12-29
---

# 活跃版本索引

<!--!
  当前进行中的版本。每个版本一个子目录，包含需求子目录和版本级文档。
  bash scripts/engineering.sh docs（navigation.mjs）会校验非豁免文档从根导航入口的可达性；新增或归档版本目录时须同步更新本表。
-->

| 版本 | 阶段 | 入口 |
|---|---|---|
| v2.5.0 | 标准调用链与全仓审查修复完成本地验收，待远端 CI 与发布 | [版本记录](./v2.5.0/release.md)、[追踪实施计划](./v2.5.0/distributed-tracing/plan.md) |

v2.4.0 的 11 项需求及版本记录已于 2026-11-27 移入[归档目录](../archive/v2.4.0/index.md)，发布复核和历史验证见[版本记录](../archive/v2.4.0/release.md)。当前开发版本仍以[根 POM](../../pom.xml)的 `revision` 为准；未解决事项继续由[技术债台账](./tech-debt-tracker.md)跟踪。其他历史版本见[归档索引](../archive/index.md)。
