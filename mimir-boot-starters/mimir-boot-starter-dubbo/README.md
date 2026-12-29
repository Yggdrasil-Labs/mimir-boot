# Mimir Boot Starter Dubbo

Dubbo 接入层，基于 RPC Core 统一过滤调用并暴露可插拔钩子，治理/观测/安全能力由外部 Starter（log/metrics/security/governance 等）接入。

## 模块概述和用途

- 定位：Dubbo 适配层，复用 RPC Core 抽象
- 目标：统一日志/观测/安全的钩子接入，减少重复增强逻辑

## 功能特性列表

- Dubbo Filter 自动装配（Consumer/Provider）
- 统一调用元数据与上下文，调用前/后/异常/清理钩子
- 默认 MDC Bridge 在 Consumer 注入合法 `traceId`/`requestId`；Provider 同步调用结束时恢复自身两个 MDC 键，异步调用则在返回前释放当前线程 scope，并在完成回调中重新建立并释放 scope；可由外部实现覆盖
- 配置开关：`mimir.boot.dubbo.enabled`（默认开启）、`context-propagation-enabled`

## 快速开始指南

1. 引入依赖

   ```xml
   <dependency>
     <groupId>io.github.yggdrasil-labs</groupId>
     <artifactId>mimir-boot-starter-dubbo</artifactId>
   </dependency>
   ```

   已继承 `mimir-boot-parent` 或导入 `mimir-boot-bom` 时无需指定 `<version>`；单独引入时请补充实际发布版本号。

2. （可选）实现 `RpcHook` / `RpcTracerBridge` Bean，自动参与调用链

## 配置说明

```yaml
mimir:
  boot:
    dubbo:
      enabled: true
      context-propagation-enabled: true
```

适配层的自动配置同时要求 `mimir.boot.rpc.core.enabled=true`（默认）且存在 `RpcHookChain`、`RpcTracerBridge` Bean；任一条件不满足时，Dubbo Filter 会直通调用，不执行上述 Hook 与上下文处理。

## 标准调用链与异步边界

引入 [Tracing Starter](../mimir-boot-starter-tracing/README.md) 并显式设置 `mimir.boot.tracing.enabled=true` 后，消费端在集群重试循环外为每次逻辑调用建立一个 `CLIENT` Span，覆盖 failover 重试等待与最终结果；每次实际到达提供端的尝试分别建立 `SERVER` Span，父节点均指向该 `CLIENT` Span。核心模板的 `mimir.boot.rpc.core.context-propagation-enabled` 只控制直接使用 `RpcExecutionTemplate` 时的旧 Bridge 注入；Dubbo 传播独立服从 `mimir.boot.dubbo.context-propagation-enabled`。关闭协议传播时保留治理 Hook 和应用原有的原生观察。

- **异步调用与取消终态**：提供端返回 `AsyncRpcResult` / `CompletableFuture` 时在返回前释放调用线程作用域，并在实际完成线程恢复上下文后提交一次 `SERVER` 终态。消费端接口声明返回 `CompletableFuture` 时，引用代理包装器直接观察业务收到的原始 `CompletableFuture`：消费者取消该 Future 时立即按取消异常结束 `CLIENT` Span，迟到的底层回包不再改写终态；同名同步重载调用与本地 Stub 包装保持隔离。
- **附件透传与 W3C 标准头**：标准追踪启用后，每次出站尝试统一以当前 `CLIENT` 上下文覆写 `traceparent` 与 `tracestate`，旧 Bridge 继续承担 `X-Request-Id` 等非 W3C 扩展职责。在应用未自定义 `PenetrateAttachmentSelector` 时，默认选择器自动剔除从入站 `ServerAttachment` 隐式透传的 `baggage`，保留其余业务附件、本次调用显式设置的出站 `baggage` 以及响应反向附件合并顺序；应用已注册自定义 `PenetrateAttachmentSelector` 时完全沿用应用选择策略。
- **原生观察共存**：服务导出与引用初始化前自动将 Dubbo `ApplicationModel` 绑定到同一 Spring `ObservationRegistry`（已存在不一致注册表时启动失败）。协议追踪激活期间原生 `observationsender` / `observationreceiver` 自动退让以避免重复建 Span，包裹在原生扩展外层的应用自定义 Wrapper 与 `Listener`（含 `ListenableFilter`）回调继续保留。

## 使用示例

- 自定义 Hook：同 RPC Core 示例，直接被 Filter 调用
- 上下文透传：覆盖 `RpcTracerBridge` 以注入/提取 Trace 头；异步完成回调使用调用上下文，不依赖 Provider 线程 MDC

## 最佳实践

- 在观测/安全模块内注册 Hook，避免在业务侧重复实现
- 过滤器必须保持无副作用；重载前确认开关配置

## API 文档

- 本模块不直接暴露 HTTP/API 接口，提供 Dubbo Filter 与自动装配扩展点。

## 常见问题

- **未生效？** 检查 `mimir.boot.dubbo.enabled`、`mimir.boot.dubbo.context-propagation-enabled`，以及 Dubbo SPI 资源（`META-INF/dubbo/` 与 `META-INF/mimir/dubbo/` 下的 `Filter`、`ClusterFilter`、`ProxyFactory`、`PenetrateAttachmentSelector`）

## 相关文档

- RPC 核心：[`mimir-boot-starter-rpc-core`](../mimir-boot-starter-rpc-core/README.md)
- Feign 接入：[`mimir-boot-starter-feign`](../mimir-boot-starter-feign/README.md)
- 链路追踪：[`mimir-boot-starter-tracing`](../mimir-boot-starter-tracing/README.md)
