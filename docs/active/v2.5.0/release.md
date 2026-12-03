---
version: v2.5.0
status: in-progress
branch: feature/mimir_boot_2.5.0
created: 2026-11-28
released: null
updated: 2026-12-03
---

# v2.5.0 版本记录

## 版本摘要

本版以标准调用链闭环为主线，规划独立 Tracing Starter，显式启用 Micrometer/OpenTelemetry 接入，覆盖 Web、Feign/Dubbo、异步上下文及日志关联，OTLP 导出独立启用。讨论依据见[版本级 Brainstorm](./brainstorm.md)，正式行为契约见[需求规格](./distributed-tracing/spec.md)。

当前阶段：已按实施计划启动 T1，接入 Tracing Starter 制品和启动配置校验，开启导出时构造 HTTP exporter 并在上下文关闭时释放。管线选择、批处理发送与协议接入待实施和验证。v2.5.0 为规划目标，开发制品版本以[根 POM](../../../pom.xml)为准。相关文档见[架构 RFC](../../design-docs/arch-distributed-tracing.md)、[详细设计](./distributed-tracing/design.md)与[实施计划](./distributed-tracing/plan.md)。

## 待办事项

### 生产代码与测试代码清理

2026-11-30 纳入本版待办，状态为**待规划、未实施**。以下来自当前工作区的静态盘点，是清理候选；尚未运行测试或进行清理前后的覆盖率对比，不代表已批准逐项删除。

| 批次 | 范围 | 候选与清理方向 | 必须保留的行为与覆盖 |
|---|---|---|---|
| 优先 | 测试 | [NacosManagedRefreshIT](../../../mimir-boot-starters/mimir-boot-starter-nacos/src/test/java/com/yggdrasil/labs/nacos/config/NacosManagedRefreshIT.java) 与 [NacosLiveRefreshIT](../../../mimir-boot-starters/mimir-boot-starter-nacos/src/test/java/com/yggdrasil/labs/nacos/config/NacosLiveRefreshIT.java) 的相同 `Consumer` 夹具移入已有共享辅助类 | 两套刷新入口、配置前缀、线程容器、生命周期统计及全部断言分别保留，不合并删除集成测试 |
| 优先 | 测试 | [AutoMybatisProcessorUtilTest](../../../mimir-boot-starters/mimir-boot-starter-mybatis-processor/src/test/java/com/yggdrasil/labs/mybatis/processor/AutoMybatisProcessorUtilTest.java) 的 14 个方法整理为两组参数化测试 | 保留全部 29 次断言对应输入，包括 null、空串、仅 `DO`、大小写、复杂包名及前导点 |
| 优先 | 测试 | [SqlLogMaskUtilsTest](../../../mimir-boot-starters/mimir-boot-starter-mybatis/src/test/java/com/yggdrasil/labs/mybatis/util/SqlLogMaskUtilsTest.java) 的 18 个 SQL 场景按两种断言结构参数化 | 保留全部方言、引号、转义、注释及尾部文本场景；13 个全文相等断言与 5 个秘密不泄露断言不得弱化 |
| 优先 | 生产 | [SensitiveDataConverter](../../../mimir-boot-starters/mimir-boot-starter-log/src/main/java/com/yggdrasil/labs/log/converter/SensitiveDataConverter.java) 的 `maskSensitiveData` 复用已有 `maskMatchingValues` 正则替换循环 | 保留先字段脱敏、后正则脱敏的顺序，以及文本日志与结构化值的现有行为 |
| 后续 | 生产 | `CommonStatus`、`DeleteFlag`、`ErrorCode` 的 `fromCode` 与 `fromCodeOrNull` 共用查询实现 | 保留两个公开入口、null/未知值处理及各自默认返回值，不改变兼容语义 |
| 后续 | 生产 | [SqlTextMasker](../../../mimir-boot-starters/mimir-boot-starter-mybatis/src/main/java/com/yggdrasil/labs/mybatis/util/SqlTextMasker.java) 清理被前置 `=` 返回遮蔽的不可达 `=>` 判断 | 保留现有 `=`、`:=` 行为；是否应支持 `=>` 另行核实，不能混作纯清理 |
| 后续候选 | 测试 | Integer/Long 加密处理器测试抽取共同测试契约 | 两个具体处理器仍执行全部原有输入、Mockito 验证及 v1/v2 路径；Integer 独有的 `CallableStatement` 用例保留，核对继承测试的实际发现与执行 |

验收硬约束：

- **测试覆盖率不能下降**：实施前建立基线，实施后对比受影响模块的 JaCoCo 指令、分支、行覆盖率及覆盖明细；不能只检查最低门槛，或仅用删除生产代码造成的分母变化宣称覆盖提升。
- 保留全部测试输入、断言强度和回归场景；参数化或抽取辅助类后核对实际执行用例，不能只比较测试方法数量。
- 不降低覆盖率阈值、不扩大排除范围、不跳过测试；未完成前后对比的项目不能标记验收通过。
- 保持公开 API、自动装配、SPI 与兼容入口。`Loggable` 按既有 3.0 移除约定保留，`TestAutoConfiguration` 暂不删除；两个日志 Benchmark 有复用入口，暂不删除；`LogbackBasicTest` 缺少覆盖不变证据，暂不整类删除。

后续先确认具体批次与实施计划，再执行清理及验证；本待办记录不构成功能实施或 Git 提交授权。

## 需求交付

标准调用链已形成正式方案，尚无完成交付的需求。

| 需求 | 路径 | 状态 | 简述 |
|---|---|---|---|
| none | none | none | none |

## 独立交付

| 日期 | 类型 | 描述 | Commit | 状态 |
|---|---|---|---|---|
| none | none | none | none | none |

## 风险接受

| 交付项 | 状态 | Accepted By | Accepted At | 遗留风险 |
|---|---|---|---|---|
| none | none | none | none | none |

## 最终验证摘要

当前处于 T1 实施阶段，追踪需求的最终验收待执行。

| 交付项 | 状态 | 验证命令及结果 | 遗留风险 | 风险接受 |
|---|---|---|---|---|
| none | none | none | none | none |

## 遗留债务

既有债务继续由[技术债台账](../tech-debt-tracker.md)维护。本轮没有新增或关闭债务，也未将其自动纳入 v2.5.0。与主线直接相关的事项在正式设计中核对范围与验收归属。
