---
version: v2.5.0
status: exploring
created: 2026-11-28
updated: 2026-12-01
---

# v2.5.0 版本级 Brainstorm

本文件记录已确认的版本目标、范围与取舍。用户于 2026-11-28 逐项选择下列方案，并认可整体大纲以 v2.5.0 为目标落盘。2026-12-01 已确认关键行为与验收边界。本文件保留讨论依据。正式方案已形成，版本进度见 [release.md](./release.md)。

## 目标与依据

以标准调用链闭环为主线，使一次请求经过 Web 入口、Feign/Dubbo 服务调用和异步任务后，链路父子关系、调用耗时、异常与日志能够对应。应用可以独立选择追踪和导出能力。

本轮沿用 Java 17、Spring Boot 3.3.13 基线；具体受管版本以[根 POM](../../../pom.xml)和 [BOM](../../../mimir-boot-bom/pom.xml)为准。v2.5.0 是已确认的规划目标，不表示当前开发制品已改为该版本。

本地源码核对基于 `4787d70`：

- [Web TraceInterceptor](../../../mimir-boot-starters/mimir-boot-starter-web/src/main/java/com/yggdrasil/labs/web/interceptor/TraceInterceptor.java) 当前从请求头或 MDC 获取 traceId，并管理 traceId/requestId 响应头和 MDC 恢复；旧 ID 格式不限于标准追踪 ID。
- [MdcRpcTracerBridge](../../../mimir-boot-starters/mimir-boot-starter-rpc-core/src/main/java/com/yggdrasil/labs/rpc/core/tracing/MdcRpcTracerBridge.java) 默认传播旧 ID；[RpcTracerBridge](../../../mimir-boot-starters/mimir-boot-starter-rpc-core/src/main/java/com/yggdrasil/labs/rpc/core/tracing/RpcTracerBridge.java) 提供可关闭的提取作用域，但该接口本身不等于完整 Span 生命周期。
- [Log 接入说明](../../../mimir-boot-starters/mimir-boot-starter-log/README.md)已支持 MDC 日志关联、异步 MDC 工具和 JSON 顶层 traceId/spanId 字段；现有 MDC 工具不创建或恢复真正的 tracing Span。
- [Spring Boot 3.3.13 Tracing 文档](https://docs.spring.io/spring-boot/3.3/reference/actuator/tracing.html)确认该基线支持 Micrometer、OpenTelemetry 和 OTLP；[W3C Trace Context](https://www.w3.org/TR/trace-context/)定义标准上下文传播。

以上是源码与官方文档依据，未运行新方案的原型、追踪采集端或消费者验证。

## 已确认决策

| 编号 | 决策 | 行为与边界 |
|---|---|---|
| D-01 | 版本主线为链路追踪与可观测性 | 聚焦标准调用链闭环；稳定性全面收敛、字段加密 AAD 不作为本版主线 |
| D-02 | 覆盖标准调用链 | 包含 Web、Feign/Dubbo、异步上下文、日志关联、采样与导出接入 |
| D-03 | 显式启用 | 应用显式引入并配置启用；未启用时保持现有 Mimir 行为，不因检测到 Tracer 就自动接管 |
| D-04 | W3C 上下文优先，保留旧响应头 | 使用 traceparent/tracestate 传播；没有有效标准上下文就创建新链路；X-Trace-Id 响应头返回实际 trace ID，X-Request-Id 继续保留 |
| D-05 | Micrometer 抽象与 OpenTelemetry | 框架集成面向 Micrometer；首版正式支持和验证 OpenTelemetry，以 OTLP 导出，不承诺 Brave 的完整验证矩阵 |
| D-06 | 独立 Tracing Starter | 新增 mimir-boot-starter-tracing；追踪装配集中管理，按需对接既有模块，Log 继续负责日志输出与字段关联 |
| D-07 | 异步默认仅传播上下文 | 延续链路和日志关联，不为每个任务自动创建 Span；任务内部的标准 HTTP/RPC 调用仍按其规则产生 Span |
| D-08 | 追踪与导出分开启用 | 允许仅启用追踪并关联日志；另行配置并启用 OTLP 导出后才向采集端发送数据；需能辨认追踪与导出的启用状态 |
| D-09 | 基线与实现原则 | 沿用现有 Java/Boot 基线，优先复用已有自动观测，避免重复 Span；采样复用 Spring Boot 配置，不另设同义配置 |
| D-10 | 故障与范围边界 | 导出故障不影响业务调用；配置错误与运行期采集端故障分别设计；业务步骤 Span 封装、指标告警、采集平台部署和无关技术债暂不纳入 |

D-01～D-08 来自逐项选择；D-09、D-10 随最后整体大纲一并确认。配置字段、默认数值、模块依赖和具体接口未在这些决策中定稿。

## 关键行为

### 启用与上下文

未启用 Mimir 追踪时，保留现有 Web、RPC 和 MDC 行为。启用后，以追踪上下文作为 traceId/spanId 的统一来源，避免旧拦截器或 Bridge 另行生成 ID，使日志和真实链路不一致。应用已自行配置的观测设施也需纳入装配边界核对。

有效 W3C 上下文用于延续链路；缺失或无效时创建新链路。旧 X-Trace-Id 输入不作为覆盖标准上下文或仅凭旧 ID 接续链路的依据；本版不增加旧头迁移模式。响应 X-Trace-Id 对应当前实际 trace ID，X-Request-Id 保留请求关联用途，不替代 trace/span 身份。

### 调用与异步

首版验收 Spring MVC 同步入口及 `Callable`、`DeferredResult` 异步入口。每个已采样请求只有一个入口 Span，耗时覆盖到请求最终完成，包括成功、异常和超时。异步重派发沿用该 Span。入口状态依据 HTTP 结果和观测层捕获的异常判定。HTTP 200 且无可观测异常时保持默认状态，无需解析响应体业务码。

Feign 每次实际发送各建一个客户端 Span。首次超时、重试成功时，两次尝试属于同一条链路，分别记录耗时和结果。到达下游的尝试分别关联其服务端 Span。Dubbo 的 `CompletableFuture` 调用在消费端和服务端各自实际完成时结束对应 Span，每端只结束一次，异常完成计入失败。优先复用已有观测，避免同一次发送或接收重复建 Span。

Feign 和 Dubbo 通过 `traceparent`、`tracestate` 传播链路上下文。Mimir 不自动转发 `baggage`，业务字段由应用显式传递。

框架自动支持的执行器由设计列出，自建线程池由应用在提交任务时显式包装。新包装器传播追踪上下文和 `requestId`，任务日志的 `traceId`、`spanId` 取自恢复后的上下文，其他业务 MDC 字段由应用显式传递。任务默认不创建 Span，退出或抛出异常后均恢复线程先前的上下文。`requestId` 默认只用于日志关联。

### 采样与导出

沿用有效上游上下文的采样决定，仅新建链路时使用 Spring Boot 配置的本地采样比例。未采样请求保留 trace ID 用于日志关联，向下游传播未采样标记，不导出本次调用的 Span。

只启用追踪时无需 OTLP exporter。需要导出的应用显式添加 exporter、开启导出并配置采集端地址。首版只支持 OTLP HTTP/protobuf。以下情况在启动时处理。

| 导出已开启时的条件 | 启动行为 |
|---|---|
| 追踪关闭 | 启动失败，指出两个开关的实际值，提示打开追踪或关闭导出 |
| 未配置采集端地址 | 启动失败，指出需填写的地址配置项 |
| 缺少 exporter | 启动失败，提示应添加的 Maven 坐标 |
| 检测到应用已有导出同一批 Span 的导出器 | 启动失败，标明冲突，提示关闭 Mimir 导出或移除冲突导出器 |
| 配置有效但采集端离线 | 应用正常启动，导出故障不改变业务返回结果或异常 |

经 Mimir 导出器发送的异常信息仅保留失败状态与异常类型，包括原生观测产生的 Span。以采集端实收数据核对 Span 属性、状态描述和异常事件，确认其中没有异常消息或堆栈。

## 模块职责候选

| 位置 | 规划职责 |
|---|---|
| 新 Tracing Starter | 追踪与导出装配、启用状态、公共上下文接入 |
| Web | 协调原生入口观测、既有拦截器及响应 ID，保持日志与链路身份一致 |
| RPC Core、Feign、Dubbo | 协调传播、Span 生命周期和同步/异步终态，复用已有调用作用域 |
| Log | 消费一致的追踪字段并关联日志，核对 MDC 工具与真实 tracing 上下文传播的关系 |
| Parent/BOM | 在正式设计确定后按需登记模块、依赖和版本管理，不在本轮升级技术基线 |

该表是职责分解，不是已批准的模块依赖图。新增 Starter 的依赖方向、可选装配与循环依赖防护须按[项目架构](../../../ARCHITECTURE.md)和[文档治理](../../standards/documentation-governance.md#2-按任务规模选择文档)形成架构 RFC，再进入实施设计。

## 验收目标草案

以下均为后续规格的输入，尚未执行：

- 未启用时，既有 ID、响应头、日志和 RPC 行为与基线一致。
- 启用时，有效 W3C 输入延续 trace；无有效上下文生成新 trace；冲突的旧 X-Trace-Id 不覆盖真实 trace ID。
- Web → Feign → 下游、Web → Dubbo → 下游及其中异步发起调用的路径，具有正确父子关系、耗时与成功/失败终态，且不存在重复观测节点。
- 同一执行作用域的 MDC、JSON 日志、响应 trace ID 与实际追踪上下文一致；异步任务默认不增加任务 Span。
- 线程复用、嵌套执行和异常退出后，先前上下文正确恢复，不发生请求间串线。
- 导出关闭时无 OTLP 发送；启用且采集端可用时能收到预期 Span；端点不可达时业务结果与异常不因导出而改变。
- 分别验证上游已采样、上游未采样和无有效父上下文三种输入的日志、传播与导出结果。

核心生命周期与传播优先采用单元及受控内存验证；另以最小消费者链路验证协议和 OTLP 接入。实际 CI 接线与外部环境需求由实施计划决定，不能用内存验证替代导出协议验证。

## 留待正式设计收敛

| 决策面 | 必须回答的问题 |
|---|---|
| 配置契约 | 开关与地址的字段名、地址格式、依赖坐标和错误诊断 |
| 模块装配 | Starter、SDK、可选 exporter、Actuator 与协议适配的依赖方向，导出器注册方式的可检测范围 |
| 协议适配 | MVC 异步重派发去重、Feign 每次发送的观测位置、Dubbo 异步完成回调与载体映射 |
| 异步支持 | 自动支持的执行器清单、任务包装入口、嵌套任务与已有装饰器的恢复顺序 |
| 导出与数据 | 超时、队列、重试预算和故障诊断，异常字段过滤位置，Span 命名与高基数属性约束 |

## 本版暂不纳入

Brave 双实现验收、仅旧请求头接续链路的迁移模式、每个异步任务自动创建 Span、业务步骤 Span 便捷 API、指标/告警体系、采集平台部署，以及整体技术栈升级。既有字段加密 AAD 等债务继续由[技术债台账](../tech-debt-tracker.md)跟踪；只在与本主线直接相关且另行确认时纳入。

## 下一步

已形成[正式需求规格](./distributed-tracing/spec.md)、[架构 RFC](../../design-docs/arch-distributed-tracing.md)、[详细设计](./distributed-tracing/design.md)与[实施计划](./distributed-tracing/plan.md)。
