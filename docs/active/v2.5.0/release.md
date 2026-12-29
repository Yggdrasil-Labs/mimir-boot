---
version: v2.5.0
status: in-progress
branch: develop
created: 2026-11-28
released: null
updated: 2026-12-29
---

# v2.5.0 版本记录

## 版本摘要

本版以标准调用链闭环为主线，规划独立 Tracing Starter，显式启用 Micrometer/OpenTelemetry 接入，覆盖 Web、Feign/Dubbo、异步上下文及日志关联，OTLP 导出独立启用。讨论依据见[版本级 Brainstorm](./brainstorm.md)，正式行为契约见[需求规格](./distributed-tracing/spec.md)。

追踪主线已接入 MVC、异步任务、Feign、Dubbo 和 OTLP HTTP/protobuf，原开发分支 `feature/mimir_boot_2.5.0` 已合入 `develop`/`main`。当前在 `develop` 继续维护候选制品并等待正式发布，版本号以[根 POM](../../../pom.xml)为准。各行为和验收入口见[详细设计](./distributed-tracing/design.md)与[实施计划](./distributed-tracing/plan.md)。

## 待办事项

### 生产代码与测试代码清理

2026-12-26 已删除 [SqlTextMasker](../../../mimir-boot-starters/mimir-boot-starter-mybatis/src/main/java/com/yggdrasil/labs/mybatis/util/SqlTextMasker.java) 中被 `=` 提前返回遮蔽的 `=>` 判断。保留 `=` 和 `:=` 的处理方式，未新增对 `=>` 的独立识别。

以下是 2026-11-30 盘点中仍待规划的清理候选。

| 批次 | 范围 | 候选与清理方向 | 必须保留的行为与覆盖 |
|---|---|---|---|
| 优先 | 测试 | [NacosManagedRefreshIT](../../../mimir-boot-starters/mimir-boot-starter-nacos/src/test/java/com/yggdrasil/labs/nacos/config/NacosManagedRefreshIT.java) 与 [NacosLiveRefreshIT](../../../mimir-boot-starters/mimir-boot-starter-nacos/src/test/java/com/yggdrasil/labs/nacos/config/NacosLiveRefreshIT.java) 的相同 `Consumer` 夹具移入已有共享辅助类 | 两套刷新入口、配置前缀、线程容器、生命周期统计及全部断言分别保留，不合并删除集成测试 |
| 优先 | 测试 | [AutoMybatisProcessorUtilTest](../../../mimir-boot-starters/mimir-boot-starter-mybatis-processor/src/test/java/com/yggdrasil/labs/mybatis/processor/AutoMybatisProcessorUtilTest.java) 的 14 个方法整理为两组参数化测试 | 保留全部 29 次断言对应输入，包括 null、空串、仅 `DO`、大小写、复杂包名及前导点 |
| 优先 | 测试 | [SqlLogMaskUtilsTest](../../../mimir-boot-starters/mimir-boot-starter-mybatis/src/test/java/com/yggdrasil/labs/mybatis/util/SqlLogMaskUtilsTest.java) 的 20 个 `maskSql_*` 方法（22 个 SQL 场景）按两种断言结构参数化 | 保留全部方言、引号、转义、注释、复合字面量拼接、转义双引号参数及尾部文本场景；既有的全文相等断言与秘密不泄露断言均不得弱化 |
| 优先 | 生产 | [SensitiveDataConverter](../../../mimir-boot-starters/mimir-boot-starter-log/src/main/java/com/yggdrasil/labs/log/converter/SensitiveDataConverter.java) 的 `maskSensitiveData` 复用已有 `maskMatchingValues` 正则替换循环 | 保留先字段脱敏、后正则脱敏的顺序，以及文本日志与结构化值的现有行为 |
| 后续 | 生产 | `CommonStatus`、`DeleteFlag`、`ErrorCode` 的 `fromCode` 与 `fromCodeOrNull` 共用查询实现 | 保留两个公开入口、null/未知值处理及各自默认返回值，不改变兼容语义 |
| 后续候选 | 测试 | Integer/Long 加密处理器测试抽取共同测试契约 | 两个具体处理器仍执行全部原有输入、Mockito 验证及 v1/v2 路径；Integer 独有的 `CallableStatement` 与 `decryptParseFailureDoesNotLeakDecryptedPlaintextInExceptionChain`（或同步覆盖 Long）用例保留，核对继承测试的实际发现与执行 |

验收硬约束：

- **测试覆盖率不能下降**：实施前建立基线，实施后对比受影响模块的 JaCoCo 指令、分支、行覆盖率及覆盖明细；不能只检查最低门槛，或仅用删除生产代码造成的分母变化宣称覆盖提升。
- 保留全部测试输入、断言强度和回归场景；参数化或抽取辅助类后核对实际执行用例，不能只比较测试方法数量。
- 不降低覆盖率阈值、不扩大排除范围、不跳过测试；未完成前后对比的项目不能标记验收通过。
- 保持公开 API、自动装配、SPI 与兼容入口。`Loggable` 按既有 3.0 移除约定保留，`TestAutoConfiguration` 暂不删除；两个日志 Benchmark 有复用入口，暂不删除；`LogbackBasicTest` 缺少覆盖不变证据，暂不整类删除。

后续先确认具体批次与实施计划，再执行清理及验证；本待办记录不构成功能实施或 Git 提交授权。

## 需求交付

标准调用链已完成本地候选制品实现与分阶段验证，等待远端 CI 与正式发布流程收尾。

| 需求 | 路径 | 状态 | 简述 |
|---|---|---|---|
| 标准调用链（`mimir-boot-starter-tracing`） | [distributed-tracing](./distributed-tracing/spec.md) | 本地已验证（未发布） | 新增可选追踪 Starter，覆盖 MVC 嵌入式 Tomcat、Feign、Dubbo、受管执行器与 OTLP HTTP/protobuf 导出 |

## 独立交付

本轮除下方全仓审查加固外，无其他独立发布交付项；以下记录本轮工程与运行时缺陷修复的本地交付状态。

| 日期 | 类型 | 描述 | Commit | 状态 |
|---|---|---|---|---|
| 2026-12-26 | fix | 删除 `SqlTextMasker` 中被 `=` 遮蔽的 `=>` 死分支 | 已合入 `develop`/`main`（基线 `ba857a1d` 之前） | 本地已验证（未发布） |
| 2026-12-29 | fix | 全仓审查批量修复（BOM 家族对齐、PMD XPath 规则补强、各 Starter 安全与并发缺陷修复、CI/Release 凭据与脚本加固及文档同步） | 本地 develop 分阶段提交（基于 ba857a1d：代码与门禁修复 317af283..6ac98f48 及文档与配置元数据加固，待推送与提 PR） | 本地已验证（未发布） |

## 风险接受

本版本当前无新增风险接受记录；既有长期兼容例外与验证缺口继续由[技术债台账](../tech-debt-tracker.md)维护。

## 最终验证摘要

本地分阶段验证覆盖了真实 MVC 异步派发、Feign 实际传输与 Dubbo 双提供端故障切换、任务上下文恢复和回环 OTLP。双 JVM 候选制品探针向同一采集端发送了 Feign 和异步 Dubbo 两条链路，每条链路分别覆盖成功、失败和未采样。解码确认四条已采样链路各有三个 Span，未采样链路无 Span，父子关系、错误状态与服务身份符合预期。

- 仓库完整门禁中，文档、发布模型、发布契约、隔离发布消费者、签名和 Java 构建/测试/覆盖率/PMD/CPD 报告核验均已在当前本地工作区复验通过。
- 本地接收端验证了 OTLP 报文解码、地址编码保留、慢响应下的发送时限，以及重复关闭时的发送次数。真实 Tomcat 入口验收覆盖 Callable/DeferredResult 异常和超时、ERROR 重派发、客户端断开和请求身份恢复。
- 当前验证对应本地候选版本 `2.4.1-SNAPSHOT`，远程 CI、SonarCloud 分析与正式发布后的消费者验证待执行。

| 交付项 | 状态 | 验证命令及结果 | 遗留风险 | 风险接受 |
|---|---|---|---|---|
| 标准调用链（T1–T5）与全仓审查修复 | 本地已验证（未发布） | 分阶段模块 `verify`、双 JVM 候选探针与 `bash scripts/engineering.sh quality --mode full --source worktree`（当前工作区全部必需阶段通过，`sonar` 为 `not_applicable`） | 远程 CI、SonarCloud 与发布后消费者验证待执行 | 无 |

## 遗留债务

既有债务继续由[技术债台账](../tech-debt-tracker.md)维护。本轮没有新增或关闭债务，也未将其自动纳入 v2.5.0。与主线直接相关的事项在正式设计中核对范围与验收归属。
