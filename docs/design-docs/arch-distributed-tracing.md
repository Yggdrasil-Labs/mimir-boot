---
id: distributed-tracing
status: verified
owner: Mimir Boot
created: 2026-12-01
updated: 2026-12-29
---

# 标准调用链的模块边界与观测归属 RFC

## 背景与目标

已有 Web 拦截器、访问日志和 RPC Bridge 都会维护请求身份。若在各层分别加 Tracer，同一请求可能出现两个入口 Span，或响应头与日志各指向一个 trace。提议新增独立的 `mimir-boot-starter-tracing`，为各协议的客户端调用和服务端接收确定唯一观测所有者。旧应用可以按原有依赖和配置继续运行。行为依据见[需求规格](../active/v2.5.0/distributed-tracing/spec.md)。

## 依赖与所有权

```mermaid
flowchart LR
  App[应用] --> T[Tracing Starter]
  T --> M[Micrometer Observation]
  T --> O[OpenTelemetry SDK]
  T -. 启用导出时 .-> E[OTLP HTTP exporter]
  T -. 可选适配 .-> W[Web]
  T -. 可选适配 .-> L[Log]
  T -. 可选适配 .-> R[RPC Core]
  F[Feign] --> R
  D[Dubbo] --> R
```

箭头表示编译或可选编译依赖。Tracer 实现、SDK 配置与 OTLP 依赖全部收敛在新 Starter。Web、Log 和 RPC Core 按本模块所有的窄接口接受上下文策略。协议所有者维护自身调用时序，Feign/Dubbo 延续现有对 RPC Core 的依赖。Tracing 侧以可选依赖实现策略，条件配置按类隔离。引入新 Starter 不把 Web、RPC、Log、Actuator 或 exporter 强加给应用。Common 和 Parent 不承载追踪实现。

| 所有者 | 负责 | 协作边界 |
|---|---|---|
| Tracing | 显式开关、父采样、上下文装卸、SDK/用户管线选择、OTLP 数据投影 | 一套上下文和采样决定供所有适配器使用 |
| Web、Log | 请求头与请求属性、HTTP 生命周期、访问日志终态及 MDC 输出 | Web 通过容器完成回调结束入口观察。首版 MVC 接管要求 Boot 嵌入式 Tomcat 已安装终态适配器，缺少适配器时按设计给出启动诊断。终态回调隔离观测处理器的运行时异常。Log 独立负责访问日志输出。日志与拦截器复用活动 Span |
| RPC Core、Feign、Dubbo | 分离协议调用的完成句柄与线程作用域；处理每次发送、接收及最终结果 | 核心只定义协议无关契约，标准传播与观测实现在 Tracing |
| 应用 | 决定启用、提供 exporter 和地址、包装自建线程池 | 自管导出时可继续使用追踪和日志关联 |

## 方案取舍

- **显式激活。** 直接传递 Actuator 和官方 OTel bridge 会使旧应用仅因类路径变化就命中 Boot 原生自动配置。首选在 Micrometer Observation 层接入，默认运行时使用 Observation API、OTel API 和 trace SDK，在 Mimir 开关内创建管线。官方 bridge、Actuator 自动配置与协议类为可选集成。此选择增加了受管 Observation 到 SDK 的适配成本，但避免覆盖全局 Boot 开关或排除应用的自动配置。候选制品必须证明禁用前后等价。
- **一个活动上下文。** 有兼容的应用 OTel 管线时复用其 provider、上下文及已有观测。只有 Mimir 持有导出边界或能在受支持的 Boot 构建阶段接入，才安装其导出处理器。无法判定所有权时报告具体组件，允许应用选择自管导出。不得用第二个全局 SDK 补救。
- **按协议决定观测位置。** Feign 按每次实际发送建立 CLIENT。Dubbo 按一次集群调用建立 CLIENT，覆盖 failover 的所有尝试与最终结果；每次到达提供端的尝试分别建立 SERVER。Dubbo 原生及兜底 sender 均置于集群重试循环外。每种角色选一个观测位置，复用已满足生命周期的原生能力，存在基线缺口时在同一位置替换。保留原有治理 Hook、调用结果和异常契约。
- **导出前处理数据。** 在最终 Mimir exporter 边界生成受限的 Span 数据视图，可覆盖原生和框架创建的 Span。应用的本地异常对象、日志和其他独立导出路径保持其原有语义。

## 影响与批准

本提案新增一个 Maven 制品，并为 Web、Log 和 RPC 引入可选协作接口。已有公开 Bridge、旧头和默认装配须接受回归验证。关闭两个 Mimir 开关可退回旧路径。只需停止 Mimir 发送时单独关闭导出。未引入数据迁移或跨服务同时升级要求；标准父子链路只覆盖参与 W3C 传播的服务。

2026-12-03，维护者批准并启动 v2.5.0 实施；主体实现及 T1–T5 本地验收（嵌入式 Tomcat、Feign、Dubbo 双提供端故障转移、任务传播、回环 OTLP 及完整工程门禁）已合入 `develop`/`main`（本地候选版本 `2.4.1-SNAPSHOT`），远程 CI、SonarCloud 分析与正式发布后消费者验证待发版流程完成。接入细节与实施核对见[接入设计](../active/v2.5.0/distributed-tracing/design.md)和[实施计划](../active/v2.5.0/distributed-tracing/plan.md)。
