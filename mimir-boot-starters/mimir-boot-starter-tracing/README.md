# Mimir Boot Tracing Starter

用于按需关联 Spring MVC、RPC、异步任务和日志。首版以 Java 17、Spring Boot 3.3.13 和 OpenTelemetry 1.38.0 为基线。

## 接入

导入 Mimir Boot BOM 后，在应用 POM 中加入以下依赖。

```xml
<dependency>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-starter-tracing</artifactId>
</dependency>
```

两个开关默认关闭。使用本地 Span 上下文和日志关联时可只开启 `mimir.boot.tracing.enabled`。如需 OTLP/HTTP 导出，加入以下 BOM 托管的依赖。

```xml
<dependency>
    <groupId>io.opentelemetry</groupId>
    <artifactId>opentelemetry-exporter-otlp</artifactId>
</dependency>
<dependency>
    <groupId>com.squareup.okhttp3</groupId>
    <artifactId>okhttp-jvm</artifactId>
</dependency>
```

```yaml
mimir:
  boot:
    tracing:
      enabled: true
      export:
        enabled: true
        endpoint: https://collector.example/v1/traces
management:
  tracing:
    sampling:
      probability: 0.1
```

地址须为完整的 HTTP(S) traces URL，包含请求路径。采样比例用于没有合法远端父身份的根 Span，合法远端采样位优先。批处理按 OTLP HTTP/protobuf 发送，只保留受控字段。

如果应用已有 Boot OTel bridge，Mimir 会核对实际注册的接收端、发送端和默认观察处理器是否共用同一个 provider。将 `management.tracing.propagation.type` 设为 `w3c`，并将 `management.tracing.baggage.enabled` 设为 `false`。如果应用已管理同一管线的导出，关闭 `mimir.boot.tracing.export.enabled` 可继续使用原有导出。启动诊断会指出检测到的冲突。

## 协议与任务

- MVC 入口追踪使用 Boot 管理的嵌入式 Tomcat。外置 WAR 和其他 Servlet 容器可设置 `mimir.boot.web.enabled=false`，单独使用 RPC 追踪。响应和日志沿用应用先前设置的有效请求 ID，最终响应与访问日志使用相同的身份。
- 应用已注册 `ServerHttpObservationFilter` 时，启用 Mimir MVC 追踪会报告注册冲突。移除应用的入口观察 Filter 可使用 Mimir MVC 追踪，设置 `mimir.boot.web.enabled=false` 可保留应用的入口观察。
- [Feign Starter](../mimir-boot-starter-feign/README.md) 在受支持的传输位置按实际发送记 Span，重试配置由应用继续管理。
- [Dubbo Starter](../mimir-boot-starter-dubbo/README.md) 的客户端 Span 对应集群调用，每次到达提供端的尝试分别产生服务端 Span。
- Boot 默认平台线程池可自动装饰。自定义执行器或 `DeferredResult` 的业务线程使用注入的 `TracingTasks.wrap`，自定义执行器的装饰器使用 `TracingTasks.compose`。任务复用提交时的父上下文。
- 引入 Log Starter 后，业务 MDC 的传播遵循 [Log 的 MDC 开关与升级说明](../mimir-boot-starter-log/README.md#mdc-扩展支持)。未引入 Log 时不读取 `mimir.boot.log.mdc.enabled`。

关闭 `mimir.boot.tracing.enabled` 后同时关闭 Mimir 导出，以恢复 Starter 原有的请求身份与 RPC 行为。
