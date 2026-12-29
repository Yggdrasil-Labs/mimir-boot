# Mimir Boot Starter Feign

Feign 接入层，基于 RPC Core 统一调用钩子与上下文传播，治理/观测/安全能力由外部 Starter（log/metrics/security/governance 等）按需接入。

## 模块概述和用途

- 定位：Feign 适配层，复用 RPC Core 抽象
- 目标：在 HTTP RPC 调用中统一日志/观测/安全钩子与上下文传播

## 功能特性列表

- 包装 Feign 最终选定的 `Client`，在调用前/后/异常/清理阶段调度 RPC Hook
- 默认 MDC Bridge 将合法 `traceId`/`requestId` 注入 `X-Trace-Id`/`X-Request-Id`，可由自定义 Bridge 覆盖
- 配置开关：`mimir.boot.feign.enabled`（默认开启）、`context-propagation-enabled`

## 快速开始指南

1. 引入依赖

   ```xml
   <dependency>
     <groupId>io.github.yggdrasil-labs</groupId>
     <artifactId>mimir-boot-starter-feign</artifactId>
   </dependency>
   ```

   已继承 `mimir-boot-parent` 或导入 `mimir-boot-bom` 时无需指定 `<version>`；单独引入时请补充实际发布版本号。

2. 使用 `@FeignClient` 前，在应用启动类或配置类上添加 `@EnableFeignClients` 扫描 Client 接口

3. （可选）实现 `RpcHook` / `RpcTracerBridge` Bean，自动参与调用链

## 配置说明

```yaml
mimir:
  boot:
    feign:
      enabled: true
      context-propagation-enabled: true
```

适配层的自动配置同时要求 `mimir.boot.rpc.core.enabled=true`（默认）且存在 `RpcHookChain`、`RpcTracerBridge` Bean；任一条件不满足时不会创建 `RpcFeignCapability`，Feign Client 不会被本模块的 `RpcFeignClient` 包装。

## 标准调用链与传输范围

引入 Tracing Starter 并显式设置 `mimir.boot.tracing.enabled=true` 后，每次实际发送建立一个 CLIENT；Feign Retryer 的再次发送建立兄弟节点。核心模板的 `mimir.boot.rpc.core.context-propagation-enabled` 只控制直接使用模板时的旧 Bridge 注入；Feign 传播独立服从 `mimir.boot.feign.context-propagation-enabled`。关闭协议传播时保留治理 Hook 和应用独立的原生观察。

真实网络传输支持 Feign 13.5 的 OkHttp，验收基线为 OkHttp 5.5.1。应用须显式添加 `io.github.openfeign:feign-okhttp` 与 `com.squareup.okhttp3:okhttp-jvm`，版本交给 Mimir BOM，并提供：

```java
@Bean
okhttp3.OkHttpClient feignHttpClient() {
    return new okhttp3.OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();
}
```

```yaml
spring:
  cloud:
    openfeign:
      okhttp:
        enabled: true
      httpclient:
        hc5:
          enabled: false
      client:
        config:
          default:
            followRedirects: false
```

调用链适配不自动改写以上选项。OkHttp 由 `EventListener`（路由选择与重放决策）、应用拦截器与前置网络拦截器协同管理单次尝试 Span 的生命周期，覆盖 DNS/TCP/TLS 失败及 503 + `Retry-After: 0` 等内部重放。Spring Cloud OpenFeign 4.1.5 的两个标准阻塞 LoadBalancer 客户端保留原路由、transformer 和重试工厂，在实际发送 delegate 内接入；不修改共享客户端实例。定制 LoadBalancer 子类需在实际发送位置显式接入。

启用真实追踪时，JDK `Client.Default` 因 HttpURLConnection 存在不可见重放而拒绝；Apache HC5、旧 Apache HttpClient 和 Java11 HTTP 客户端尚未接入，不作为已支持传输。自定义 Client 须保证一次 execute 对应一次发送，且不能在未知包装内隐藏负载均衡重试。未启用真实追踪时保留既有传输行为。

默认继承父配置的命名客户端自动接入。关闭 `FeignClientConfigurer.inheritParentConfiguration()` 后，命名配置需显式提供 `RpcFeignCapability`，否则保留独立原生观察。自定义普通 Capability 继续参与。仅在启用协议追踪时，`RpcFeignCapability` 使用最高优先级定位传输，关闭时保持原治理顺序。直接通过 Feign 属性实例化 Capability 或自定义 builder 的组合须显式加入同一适配，不在自动发现范围内。

旧三参 `RpcFeignCapability` Bean 和旧四参 `RpcFeignClient` Bean 在上述自动接入范围内也会补齐追踪，保留原 Hook、Bridge 和协议开关；旧 Bridge 的扩展头继续注入，W3C 标准头由追踪策略统一写入。旧 Client 自身关闭治理或传播时保留原生观察。自定义 `RpcFeignClient` 子类保留其 `execute` 行为，同样须遵守一次执行一次发送的自定义传输契约。

应用已有 `feign-micrometer` 时，父上下文与命名子上下文中的标准 `MicrometerObservationCapability` 会被替换为 `RpcFeignObservationCapability`；其注册表的指标、谓词、过滤器与约定保留，已知追踪处理器被隔离，CLIENT 仍由 RPC 策略创建。同步 IOException 也会提交指标终态。自定义原生观察 Capability 子类和未知复合处理器需显式适配。适配基线为 Micrometer 1.13.15，缺少 `feign-micrometer` 不强制引入该依赖。

## 使用示例

- 自定义 Hook：与 RPC Core 示例一致
- 自定义 Tracer：覆盖 `RpcTracerBridge`，在 HTTP 头中注入追踪上下文；Feign 只负责出站注入，HTTP 入站由 Web Starter 处理

## 最佳实践

- 将观测/安全逻辑放入独立 Starter，通过 Hook 注入
- 保持 Hook 快速、无阻塞，避免影响 HTTP 调用延迟

## API 文档

- 本模块不直接暴露业务 API，提供 Feign Client 包装与自动装配扩展点。

## 常见问题

- **未生效？** 检查 `mimir.boot.feign.enabled`，确认项目已引入并启用 OpenFeign（包括 `@EnableFeignClients`）；本 Starter 只为已创建的 Feign Client 提供包装能力

## 相关文档

- RPC 核心：[`mimir-boot-starter-rpc-core`](../mimir-boot-starter-rpc-core/README.md)
- Dubbo 接入：[`mimir-boot-starter-dubbo`](../mimir-boot-starter-dubbo/README.md)
- 链路追踪：[`mimir-boot-starter-tracing`](../mimir-boot-starter-tracing/README.md)
