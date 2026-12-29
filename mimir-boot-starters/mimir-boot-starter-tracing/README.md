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

## 配置参数

| 配置项 | 默认值 | 校验与失败语义 |
|---|---|---|
| `mimir.boot.tracing.enabled` | `false` | 显式设为 `true` 开启标准调用链；若同时显式设置 `management.tracing.enabled=false`，启动快速失败并指出冲突配置键 |
| `mimir.boot.tracing.export.enabled` | `false` | 开启 OTLP/HTTP 导出；当 `mimir.boot.tracing.enabled=false` 而此项为 `true`，或缺少 `opentelemetry-exporter-otlp` / `okhttp-jvm` 依赖时启动快速失败 |
| `mimir.boot.tracing.export.endpoint` | 无 | 开启导出时必填；仅接受含非空具体路径的 `http://` 或 `https://` URL，拒绝端口 `0`、包含 `userInfo`、`?query` 或 `#fragment` 的地址，且失败诊断不回显含凭据特征的原始串 |
| `management.tracing.sampling.probability` | `0.1` | 根 Span 采样比例，合法范围为 `[0.0, 1.0]`，越界或非法值启动失败；存在合法远端父 Span 时优先沿用远端采样位 |
| `management.opentelemetry.resource-attributes.*` | 无 | 读取受控服务身份字段 `service.name`、`service.namespace`、`service.version`、`service.instance.id`；未配置 `service.name` 时回退 `spring.application.name`，仍为空则回退 `unknown_service` |

## 协议与任务

- MVC 入口追踪使用 Boot 管理的嵌入式 Tomcat。外置 WAR 和其他 Servlet 容器可设置 `mimir.boot.web.enabled=false`，单独使用 RPC 追踪。响应和日志沿用应用先前设置的有效请求 ID，最终响应与访问日志使用相同的身份。
- 应用已注册 `ServerHttpObservationFilter` 时，启用 Mimir MVC 追踪会报告注册冲突。移除应用的入口观察 Filter 可使用 Mimir MVC 追踪，设置 `mimir.boot.web.enabled=false` 可保留应用的入口观察。
- [Feign Starter](../mimir-boot-starter-feign/README.md) 在受支持的传输位置按实际发送记 Span，重试配置由应用继续管理。
- [Dubbo Starter](../mimir-boot-starter-dubbo/README.md) 的客户端 Span 对应集群调用，每次到达提供端的尝试分别产生服务端 Span。
- Boot 默认平台线程池可自动装饰。自定义执行器或 `DeferredResult` 的业务线程使用注入的 `TracingTasks.wrap`，自定义执行器的装饰器使用 `TracingTasks.compose`。任务复用提交时的父上下文。
- 引入 Log Starter 后，业务 MDC 的传播遵循 [Log 的 MDC 开关与升级说明](../mimir-boot-starter-log/README.md#mdc-扩展支持)。未引入 Log 时不读取 `mimir.boot.log.mdc.enabled`。

## 异步任务与导出边界

### 兼容开关模式的 `TracingTasks` 注入

`TracingTasks` Bean 仅在 `mimir.boot.tracing.enabled=true` 时注册。需要同时兼容开启与关闭追踪模式的自定义线程池，请通过 `ObjectProvider<TracingTasks>` 可选注入并按需回退到 `MdcTasks`：

```java
import com.yggdrasil.labs.log.task.MdcTasks;
import com.yggdrasil.labs.tracing.task.TracingTasks;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
public class AsyncExecutorConfig {

    @Bean
    public ThreadPoolTaskExecutor orderExecutor(
            ObjectProvider<TracingTasks> tracingTasksProvider,
            ObjectProvider<TaskDecorator> businessDecorator) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        TracingTasks tracingTasks = tracingTasksProvider.getIfAvailable();
        TaskDecorator decorator = tracingTasks != null
                ? tracingTasks.compose(businessDecorator.getIfUnique())
                : MdcTasks.compose(businessDecorator.getIfUnique());
        executor.setTaskDecorator(decorator);
        return executor;
    }
}
```

仅在固定开启追踪时可直接注入 `TracingTasks` 并使用 `tracingTasks.wrap(runnable)` / `tracingTasks.wrap(callable)` 或 `tracingTasks.compose(decorator)`。

### OTLP 导出脱敏投影与有界预算

- **白名单脱敏投影（`SpanDataSanitizer`）**：导出前对全部 Span（含原生观察与 Mimir Span）执行白名单投影：
  - **保留属性**：仅保留 **9 项**受控属性（字符串：`http.method`、`http.request.method`、`http.route`、`rpc.system`、`rpc.service`、`rpc.method`、`exception.type`；数值：`http.status_code`、`http.response.status_code`）以及 `exception` 事件的 `exception.type`。
  - **显式剥离**：可能含敏感路径参数或查询串的 `url.path`、`http.url` 与 `error.type`、业务自定义 Span 属性、异常消息（`exception.message`）与堆栈（`exception.stacktrace`）、Span/Link 的 `TraceState` 及 `InstrumentationScope` 元数据均会被自动剥离。
  - **名称与 Link 归一化**：Span 名称按白名单属性归一化（无可用属性时降级为 `"span"`），Span `Status` 描述文本清空为 `""`，Link 属性同样按上述 9 项白名单投影保留并剔除其余非白名单属性。
- **有界批处理与故障隔离**：沿用有界 `BatchSpanProcessor`（队列容量 `2048`、单批上限 `512`、调度间隔 `5s`），单次 OTLP HTTP/protobuf 发送超时 `5s`，应用关闭等待上限 `10s`。队列满丢弃、导出失败与容器终态回调异常均不阻塞或中断业务线程，并按 `1 分钟` 周期限频记录诊断日志。

关闭 `mimir.boot.tracing.enabled` 后同时关闭 Mimir 导出，以恢复 Starter 原有的请求身份与 RPC 行为。

## 相关文档

- [Mimir Boot 项目主页](../../README.md) - 项目总体说明
- [Mimir Boot Starter Web](../mimir-boot-starter-web/README.md) - Web 层入口与响应增强
- [Mimir Boot Starter Log](../mimir-boot-starter-log/README.md) - 日志输出、MDC 开关与访问日志
- [Mimir Boot Starter RPC Core](../mimir-boot-starter-rpc-core/README.md) - RPC 追踪策略抽象
- [Mimir Boot Starter Feign](../mimir-boot-starter-feign/README.md) - Feign 传输追踪与支持范围
- [Mimir Boot Starter Dubbo](../mimir-boot-starter-dubbo/README.md) - Dubbo 集群、异步取消与附件边界
