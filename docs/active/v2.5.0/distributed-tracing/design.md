# v2.5.0 标准调用链接入设计

本文记录[需求规格](./spec.md)的已实现接入设计。模块所有权和备选方案见[架构 RFC](../../../design-docs/arch-distributed-tracing.md)。以下配置、公开接口、冲突契约与资源预算均与当前 `develop` 分支源码保持同步。

## Goal & Non-Goal

- **Goal**：在不升级 Java 17 / Spring Boot 3.3.13 基线、且不破坏既有未启用追踪应用的前提下，提供可显式开启的标准调用链追踪（W3C Trace Context 传播、唯一入口/调用 Span 所有权、MVC 嵌入式 Tomcat 终态收敛、Feign/Dubbo 协议适配、受管执行器上下文传递与脱敏 OTLP HTTP/protobuf 导出）。
- **Non-Goal**：不覆盖 WebFlux、Brave 双实现、OTLP gRPC 导出、业务自定义子 Span API、外置 Tomcat WAR/Jetty/Undertow 的自动 MVC 终态接管、指标告警或后端采集平台部署。

## 配置与启动（S1、S2、S6）

| 属性 | 类型及默认 | 语义 |
|---|---|---|
| `mimir.boot.tracing.enabled` | boolean，false | 启用 Mimir 链路接入 |
| `mimir.boot.tracing.export.enabled` | boolean，false | 安装 Mimir OTLP 导出路径 |
| `mimir.boot.tracing.export.endpoint` | 字符串，无默认，启用导出后解析为 URI | 启用导出时必填，绝对 HTTP(S) traces 接收 URL，含主机和非空请求路径，如 `http://collector:4318/v1/traces`；传给 SDK 时协议名统一为小写，保留原始路径及百分号编码。省略端口时使用协议默认端口，显式端口范围为 1–65535。拒绝用户信息、查询和 fragment |
| `management.tracing.sampling.probability` | 比例，沿用 Boot 3.3.13 默认 0.1 | 闭区间 [0,1]；仅根请求使用。有效远端父标记优先 |
| `management.tracing.propagation.type` / `management.tracing.baggage.enabled` | Boot 追踪兼容项 | 复用活动 Boot OTel bridge 时必须显式配置为 `w3c` 与 `false`（Boot 3.3 默认开启 baggage），否则启动校验失败 |
| `management.opentelemetry.resource-attributes.*` | 受控服务身份映射 | 仅读取 `service.name`、`service.namespace`、`service.version`、`service.instance.id`；`service.name` 缺失依次回退 `spring.application.name`、`"unknown_service"` |

应用从 Mimir BOM 引入 `io.github.yggdrasil-labs:mimir-boot-starter-tracing`。启用 OTLP/HTTP 导出另加 `io.opentelemetry:opentelemetry-exporter-otlp`。使用其默认 OkHttp 传输时，Maven 消费者还须显式声明 `com.squareup.okhttp3:okhttp-jvm`，两个依赖的版本均由 BOM 管理。上述开关在启动时读取。开关组合由始终可加载的配置先验证，再按模块/类存在与否装配实现；缺 exporter 时也能报出修复坐标。错误含配置键、开关值或冲突 Bean 名；地址错误不回显原串。启动日志分别给出追踪启用、导出启用及所有权，发送失败另记限频摘要。无启动连通性探测。

两个开关通过 `@ConfigurationProperties` 绑定。导出开启后才通过 Spring Boot Binder 读取 endpoint 并解析占位符，在创建 exporter 前校验 URI。对绑定、解析、校验及 SDK 构造阶段中涉及地址的失败，向启动诊断只传配置键、错误类别和合法格式提示。丢弃携带原值的异常消息、cause 或 suppressed 异常；属性对象的日志表示也须隐去地址。避免直接绑定 URI 触发 Boot 在绑定失败报告中输出原值。

### 管线选择

1. 关闭 Mimir 时不创建活动策略、SDK 或导出器。Starter 的非可选依赖只带 Observation API 与 OTel API/trace SDK 所需库，不传递 Actuator 自动配置、Micrometer OTel bridge 或 OTLP exporter。不得通过全局排除 Boot 自动配置或改写管理属性压制用户观测。以候选 POM 比较装配条件和旧请求结果。
2. 启用时优先识别现有 Spring 管理的 OTel provider 及其原生观察处理器。Boot 的 Tracer.NOOP 及依赖它的空操作 handler 均不算活动管线。仅有这些组件时按无 provider 分支装配真实追踪 handler，并保留已有指标处理器。选定的注册表为 ObservationRegistry.NOOP 时报告冲突 Bean 并启动失败。没有已有管线时建立一个受管 provider、父级采样器和 W3C Trace Context propagator，适配 Micrometer Observation。复用已有 ObservationRegistry，或创建一个供协议接入使用。按观察上下文类型只选择一个追踪 handler。OTel scope 决定 trace/span ID，MDC 在 scope 进出时成对装卸。新建 provider 由其创建者关闭，避免多次关闭应用 Bean。
3. 已有兼容的原生管线可直接承担已满足契约的角色。仅支持能确认同一 provider、W3C-only 提取/注入与父采样的组合；未知 tracer、相互冲突的 sampler/传播器、显式关闭的 Boot tracing 与已启用的 Mimir 接入须在装配时给出冲突项。不得新建第二套 provider 或修改应用的全局注册表。先校验 traceparent。合法时沿用远端 trace ID、parent-id 与采样位，再解析可选的 tracestate。tracestate 缺失或整头无法解析时以空 tracestate 续接该父。仅在 traceparent 缺失或非法时丢弃入站 tracestate，从空上下文按本地比例起根。B3、baggage 和遗留线程上下文不参与提取。
4. Mimir 导出只接入其拥有的 provider，或通过 Boot 受控构建阶段给已知 provider 添加唯一处理器。在 provider 构建时按有效发送路径判冲突。Boot 3.3.13 即使没有 exporter 也会创建默认批处理器。按 Bean 定义的工厂方法确认来自 Boot 的 otelSpanProcessor，并核对它实际使用的 SpanExporters 列表和 SpanReporter 均为空，才把这条路径判为空并允许接入。若组合里已有 exporter 或 reporter，或用户另装了会导出的处理器，则标识实际冲突项并启动失败。自定义处理器及构建定制器不能证明归属时按不透明管线处理。对于不透明的用户 provider/自定义 builder 无法证明可安全接入时，报告“无法接管该管线”，提示使用原有导出并关闭 Mimir 导出。独立 provider、进程外 agent 的内部状态不声称可遍历。Mimir 的底层 HTTP exporter 为包装器私有 delegate，不再发布成可被 Boot 自动收集的第二个 exporter。Mimir 导出关闭时保留应用自行配置的导出器。

Boot 自带 OTel 配置由类路径触发，不能以自定义开关推断其是否生效。实现基于本仓库 BOM，适配验收需覆盖有无 Actuator、已有 bridge 与已有 exporter 的组合。[Boot 3.3.13 追踪说明](https://docs.spring.io/spring-boot/3.3/reference/actuator/tracing.html) · [Boot 原生 OTel 装配源码](https://github.com/spring-projects/spring-boot/blob/v3.3.13/spring-boot-project/spring-boot-actuator-autoconfigure/src/main/java/org/springframework/boot/actuate/autoconfigure/tracing/OpenTelemetryAutoConfiguration.java)

### 组件选择和错误边界

| 启用追踪时可见的管线 | 导出关闭 | 导出开启 |
|---|---|---|
| 无活动 provider | Mimir 创建一个 provider，零远端 exporter | 同一 provider 接入一个过滤后的批处理路径 |
| Boot 创建的兼容 OTel provider，尚在构建，已确认默认批处理器的发送路径为空 | 复用；由 Boot 关闭 | 通过 Boot 的 provider builder 定制入口添加一个处理器；Mimir 私有批处理器不再注册成可自动收集的 Bean |
| Boot 或应用的兼容 provider 已有 exporter | 保留应用导出并复用上下文 | 标识实际会加入同一 provider 的 exporter/处理器并拒绝冲突 |
| 不透明但可复用上下文的应用 provider | 委托应用的采样与传播，受支持组合须满足 S2 | 无法接管导出，提示关闭 Mimir 导出 |

兼容性以可识别的 Spring Bean 及装配来源判断。Boot 托管模式核对采样器来源、传播器配置与观察处理器归属；Boot 默认可能消费 B3、传播 baggage，不能把“已存在 OTel”视作兼容。对 Mimir 负责的协议使用只读写两个 W3C 字段的载体；复用的原生处理器若无法限定，诊断对应传播配置。对声明了其他 tracer 且无唯一可用 OTel 上下文的应用，显式启用即报告不兼容。旧模式无此检查。

## 网络调用的数据流（S2 至 S4）

```mermaid
flowchart LR
  In[W3C 请求头] --> Server[MVC SERVER]
  Server --> Async[任务上下文]
  Server --> Feign[每次 Feign 发送 CLIENT]
  Async --> Dubbo[Dubbo CLIENT]
  Feign --> HTTP[下游 SERVER]
  Dubbo --> RPC[提供端 SERVER]
  Server --> IDs[响应头和日志]
  Server -.本进程导出.-> Batch[各服务有界导出队列]
  Feign -.本进程导出.-> Batch
  Dubbo -.本进程导出.-> Batch
  HTTP --> Batch
  RPC --> Batch
  Batch --> Safe[导出字段投影]
  Safe --> OTLP[HTTP/protobuf]
```

### 模块间策略

以下均为可选公开 SPI 接口，位于各自消费模块内，由 `mimir-boot-starter-tracing` 的条件自动配置按类路径隔离提供实现 Bean；仅发现 Micrometer Tracer 不会激活策略。类路径缺少对应模块时不解析其类型。

| 所属模块 | 公开接口与方法签名 | 实施与异常契约 |
|---|---|---|
| Web | `com.yggdrasil.labs.web.tracing.WebTraceIdentity`：`Optional<String> currentTraceId()` | 仅在活动策略存在时进入真实追踪分支。未采样仍有有效 ID；入口先建立上下文再运行拦截器。无策略时保留旧生成器 |
| Log | `com.yggdrasil.labs.log.web.AccessLogContext`：`RunnableScope capture()`、`default boolean deferUntilCompletion(HttpServletRequest request, Runnable action)`、`RunnableScope.run(Runnable action)`；<br/>`com.yggdrasil.labs.log.config.TaskContextPropagation`：`TaskDecorator compose(TaskDecorator business)` | `AccessLogContext`：在入口 scope 捕获可多次恢复的快照；存在容器终态所有者时经 `deferUntilCompletion` 移交最终访问日志回调并保留 action 异常，finally 恢复调用线程（无策略时执行原访问日志路径）。<br/>`TaskContextPropagation`：由 `TracingTaskBeansAutoConfiguration` 注册以组合业务装饰器，并令 `MdcTaskExecutionAutoConfiguration` 自动退让（禁止在未配套提供执行器安装器时单独注册该 Bean） |
| RPC Core | `com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy`：`RpcTraceCall startClient(RpcCallMetadata call, BiConsumer<String, String> writeHeader)`、`RpcTraceCall startServer(RpcCallMetadata call, Function<String, String> readHeader)`；<br/>`RpcTraceCall`：`RpcTraceScope openScope()`、`void finish(RpcCallResult result, OptionalInt httpStatus)`、`default void finish(RpcCallResult result)`、`static RpcTraceCall noop()`；<br/>`RpcTraceScope extends AutoCloseable`：`void close()`、`static RpcTraceScope noop()` | 仅启用时注册；无策略时执行原 Bridge，有策略时由唯一角色所有者负责标准字段。<br/>空值契约：`startClient`/`startServer` 的入参与返回值及 `openScope()` 返回值均不得为 `null`（入参传 `null` 抛 `NullPointerException`）；`finish` 契约要求传入非空 `result` 与 `httpStatus`（无状态码传 `OptionalInt.empty()`），默认实现与 `noop()` 对 `null` 入参做防御性容忍且不抛异常，避免终态清理中断业务调用。<br/>载体与生命周期：写入器接收 `null` 表示移除键；并发重复 `finish` 仅首次生效，关闭 scope 不等于结束调用 |

> **模块内部支撑类型边界**：`mimir-boot-starter-tracing` 的 `tracing.core`、`tracing.export` 包内部分 `public` 类型（如 `TracingPipeline`、`TraceScope`、`TraceMdcScope`、`SanitizingSpanExporter`、`ExportDiagnostics`）用于模块内部跨包装配与测试验证，不作为下游业务扩展 SPI 承诺；面向下游应用提供的公开工具类为下文的 `com.yggdrasil.labs.tracing.task.TracingTasks`。

**MVC 与日志。** MVC 接入遵循以下装配条件，访问日志仍由 Log 的访问日志开关控制。

| 全局追踪 | Web Starter 与 `mimir.boot.web.enabled` | MVC 入口观察与响应头 |
|---|---|---|
| 关闭 | 任意 | 沿用应用与 Web Starter 原有配置 |
| 开启 | 缺少 Web Starter 或 Web 已关闭 | 跳过 Mimir 入口 Filter、容器终态适配和身份策略，保留应用原有 HTTP 观察所有者。Mimir MVC 不写 X-Trace-Id、X-Request-Id，其他已启用的协议独立装配 |
| 开启 | 已引入且 Web 开启（默认），当前 MVC 应用已安装终态适配器 | Mimir 按下述顺序管理唯一入口观察和两个响应头 |
| 开启 | 已引入且 Web 开启，当前 MVC 应用缺少终态适配器 | 启动失败。诊断包含实际容器、部署方式和两个开关，列出使用支持的嵌入式 Tomcat、关闭全局追踪或关闭 Mimir Web 的选择 |

MVC 接管时使用 Boot 配置的 HTTP 观察名称及应用提供的 ServerRequestObservationConvention。若 Boot 观测配置生效，按实际观察名依次匹配完整名称、逐级前缀和 all；明确禁用时，在启动诊断中指出命中的配置键。运行期沿用注册表对真实请求的谓词决定。若返回 NOOP，在请求属性中标记本次跳过，所有重派发复用该决定。身份层仍处理 requestId，TraceInterceptor 跳过旧 trace ID 生成，保留应用预设的 X-Trace-Id。既不安装入口追踪 scope，也不提交入口终态。对允许但未采样的请求仍提供有效 ID。

被允许的请求属性持有入口观察、稳定 requestId 和一次性终态。顺序为入口观察 → 请求身份 scope（在提交响应前设两个响应头）→ AccessLogFilter → MVC 拦截器。原 TraceInterceptor 在兼容模式维持旧路径，活动策略下仅复用请求身份。Log 在写日志时即抓取 MDC，须在产生日志的线程提前装卸；异步访问日志的最终回调也应短暂恢复入口上下文，finally 恢复回调线程。启用追踪时，在首次请求身份 scope 中按正则 `^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$` 校验 X-Request-Id，依次取合法的预设响应值、合法请求值或新生成的值。用 setHeader 写回唯一值并存入请求属性。同步 MDC、访问日志与任务快照均使用该值，重派发从同一请求属性恢复。响应体中业务自行指定的 ID 沿用原接口契约。

Spring 6.1 原生 ServerHttpObservationFilter 的监听器可在 onTimeout 提前 stop。启用时用同一 ObservationRegistry、HTTP server observation context 与 convention，在同一个 filter 注册点提供唯一生命周期所有者；替换默认注册时保留非追踪处理器对同一 Observation 的指标。同时，`HttpObservationFilterOwnership` 在 Bean 收集阶段（`afterPropertiesSet` / `onStartup`）以及 `TracingServletFilter` 初始化阶段（`checkServletRegistrations`）检测应用通过 `FilterRegistrationBean`、`DelegatingFilterProxyRegistrationBean`、裸 Bean 或程序化 `ServletContext.addFilter` 注册的冲突 `ServerHttpObservationFilter`（含委托代理），一旦发现双所有者立即启动失败并给出冲突名称与修复建议。首次 REQUEST 建立观察并在请求属性中保存观察、响应引用和已捕获的异常。每次 REQUEST、ASYNC、ERROR 派发只在本线程打开和关闭 scope。同步抛错时记录并原样抛出，ERROR 重派发复用同一观察。容器终态适配在最后一次派发及错误处理结束后提交同步或异步结果，含没有 ERROR 派发的路径。

异步请求在每轮 startAsync 注册监听器，onStartAsync 将监听移交到新一轮。onTimeout、onError 记录当时可见的结果。ASYNC 重派发执行 sendError 后，Tomcat 可能在 ERROR 页执行前触发 onComplete 与 requestDestroyed；这两个通知均保留请求属性中的观察，供后续派发恢复。

首版由 Boot 嵌入式 Tomcat 的 Context 定制器将支持异步的透传 Valve 安装到当前应用的 pipeline，实现 Catalina AccessLog 接口。入口 Filter 在初始化时核对同一 ServletContext 对应的 pipeline 已包含本次安装的 Valve，并在接受请求前完成检查。类路径中存在 Catalina、工厂 Bean 或定制器 Bean 均不足以判定已安装。外置 Tomcat WAR 与其他容器适用上表缺少适配器的规则。Valve.invoke 始终继续调用下一个 Valve。由连接器在请求终结、对象回收前调用的 AccessLog.log 读取请求属性，只处理已有 Mimir 入口观察的请求。以请求级原子标记取得一次终态处理权，记录最终可见状态和已捕获异常，调用 Observation.stop()。适配器与已有访问日志 Valve 并存，独立于 Mimir 访问日志输出开关。客户端断开按容器可见结果记录，业务响应体不参与状态判定。

AccessLog.log 在自身边界隔离终态处理中的 RuntimeException，包括 convention、filter 或 handler.onStop 抛出的异常。发生故障时只按 `1 分钟` 窗口限频记录阶段和异常类型，finally 释放 Mimir 持有的请求、响应和观察引用，并恢复本次回调临时安装的线程上下文。回调正常返回 Tomcat，使其继续调用其余访问日志并回收请求。失败的停止操作不重试，避免已执行的处理器产生重复副作用。

**RPC。** 保留 RpcTracerBridge 的现有公开方法和 MDC 回退实现。在 RPC Core 新增可选调用策略，开始操作输入角色、协议、稳定操作名、载体读写器，返回调用句柄。句柄支持打开可关闭的线程 scope、记录终态并幂等结束。句柄可跨线程，scope 只能在创建它的线程关闭。RpcExecutionTemplate 的治理 Hook、异常转换及返回对象保持兼容；即使关闭日志 Hook，追踪仍按协议适配条件独立执行。应用自行注册旧 Bridge 时保留其原有非追踪职责，启用后 W3C 字段只允许一个写入方。

RPC Core 中的完整公开接口形状如下（均位于 `com.yggdrasil.labs.rpc.core.tracing`）。操作描述复用既有 `RpcCallMetadata` 并补充 CLIENT/SERVER 角色；请求头与附件的遍历、覆盖、提取由协议层提供。开始调用和结束调用的实现都须隔离追踪内部故障，业务异常原样传递。

```java
public interface RpcTracingStrategy {
    RpcTraceCall startClient(RpcCallMetadata call, java.util.function.BiConsumer<String, String> writeHeader);
    RpcTraceCall startServer(RpcCallMetadata call, java.util.function.Function<String, String> readHeader);
}

public interface RpcTraceCall {
    RpcTraceScope openScope();
    void finish(RpcCallResult result, java.util.OptionalInt httpStatus);
    default void finish(RpcCallResult result) { finish(result, java.util.OptionalInt.empty()); }
    static RpcTraceCall noop() { return NoopRpcTrace.CALL; }
}

@FunctionalInterface
public interface RpcTraceScope extends AutoCloseable {
    @Override
    void close();
    static RpcTraceScope noop() { return NoopRpcTrace.SCOPE; }
}
```

协议适配器在 finish 时传入可用的 HTTP 状态；无响应或 Dubbo 调用传空值。CLIENT 对 4xx、5xx 标记失败，SERVER 对 5xx 或观测到的异常标记失败；其他状态沿用原生语义。不得把业务异常消息作为状态描述导出。

核心启用期间，mimir.boot.rpc.core.context-propagation-enabled 仅决定直接调用 RpcExecutionTemplate 时的 Bridge 注入。Feign 与 Dubbo 使用各自的传播开关。协议开关优先级如下，Feign 和 Dubbo 各自独立。表中“跳过”仅约束 Mimir 的装配和注入；应用原来独立运行的观测保持原策略。

| Mimir 配置 | 对应协议的行为 |
|---|---|
| 全局追踪关闭 | 走既有 RPC 配置与 Bridge |
| 全局开启，但 `mimir.boot.rpc.core.enabled=false` 或对应 `mimir.boot.feign.enabled` / `mimir.boot.dubbo.enabled=false` | 跳过该 Mimir 协议角色，不安装新观察，不改写协议载体 |
| 核心、协议和全局追踪均开启，但协议的 `context-propagation-enabled=false` | 尊重该协议已有的传播禁用语义，跳过整条 Mimir 协议追踪适配，保留仍启用的治理 Hook |
| 以上均开启 | 在单个协议观察位置建立或复用角色 Span 并传播 W3C 字段；原生和兜底分支遵守相同开关 |

**Feign。** 在同步 Client.execute 的传输边界接入，每次执行从调用方活动 Span 建 CLIENT 子节点，清理上次尝试的标准头并注入本次上下文，放行原请求选项、返回流和异常。对 IOException（含超时）、运行期异常、HTTP 错误和成功都记录终态，在 finally 关闭 scope 并结束本次尝试。Feign Retryer 再次调用时产生兄弟 Span。原生 13.5 MicrometerObservationCapability 对 IOException 的终止路径不完整；用一个替换的观察 Capability 保留指标/约定，防止同一 Client 再套原生观察。对负载均衡重试应定位到每次委托实际传输处；传输库私有重试若不可观察，见实施门槛。[Feign 13.5 观察实现](https://github.com/OpenFeign/feign/blob/13.5/micrometer/src/main/java/feign/micrometer/MicrometerObservationCapability.java)

**Dubbo。** 首选复用原生 sender/receiver 观察，服务导出与 filter 构造前让 Dubbo ApplicationModel 取得与 Spring 相同的 ObservationRegistry。RpcDubboFilter 在该模式保留治理及 requestId，跳过会另建父上下文的旧提取路径。消费端在集群重试循环外创建一个 CLIENT，各次尝试均注入该 CLIENT 上下文。单次尝试失败后若集群继续重试，CLIENT 保持打开，耗时覆盖重试等待。原生 sender 无法满足传播或终态要求时，在同一集群层使用 Mimir ClusterFilter 并停用重复的 sender；普通消费端协议 Filter 继续执行治理。提供端每次收到请求从附件提取后建立独立 SERVER，原生 receiver 或既有 Mimir Filter 择一持有终态。集群最终同步抛错时结束 CLIENT；返回异步 Result 时只释放线程 scope，在完成回调同时检查回调异常与 Result 内异常，再按本端终态结束。取消计为异常完成，不改变原 Future 的完成值、异常或取消语义。

Dubbo 3.3.8 的 ConsumerContextFilter 默认先复制 ServerAttachment，再合并 ClientAttachment。启用 Dubbo 追踪时，在附件选择阶段排除默认从 ServerAttachment 继承的 `baggage`，保留其余附件和本次调用显式设置的出站值。实现可在默认复制路径提供 PenetrateAttachmentSelector；已有应用 selector 时沿用其显式选择，避免另加一个返回全部附件的 selector 扩大透传范围。反向传播沿用 Dubbo 的响应合并顺序。仅有 Mimir selector 时，selectReverse 返回 ClientResponseContext 的响应附件，由 ContextFilter 随后合并本端 ServerResponseContext，同名键以本端为准。已有应用 selector 时由其选择下游响应附件，Mimir 不追加被排除的键。协议关闭时沿用原附件规则。每次尝试以本次 CLIENT 上下文覆盖 traceparent、按当前上下文设置或移除 tracestate。处理范围限于出站载体，入站附件仍可供 B 的业务代码读取。

对于声明返回 CompletableFuture 的消费端，在引用代理的方法返回边界取得调用方即将收到的原始业务 Future。代理调用入口创建本次调用的槽位，协议适配把同一次调用的 CLIENT 句柄交给该槽位；同步返回即弹栈，嵌套调用各自配对。在原 Future 上注册 whenComplete 观察其成功、异常和取消，仍向业务返回原对象。对这类调用由该回调独占 CLIENT 终态，代理同步抛错则当场结束。底层 Result 仅供协议治理使用，晚到回包不改写 CLIENT 结果。若原生 sender 无法交出终态所有权，该角色使用 Mimir 适配，避免并行创建第二个 CLIENT。提供端继续在本端 Result 完成时独立结束。

## 执行器接口（S5）

由 Tracing Starter 提供公开工具类 `com.yggdrasil.labs.tracing.task.TracingTasks`（公开构造器 `TracingTasks(ObservationRegistry registry)` 与 `TracingTasks(ObservationRegistry registry, UnaryOperator<TaskDecorator> mdcOuter)`，构造参数与 `wrap` 传入 `null` 均抛出 `IllegalArgumentException`），提供实例方法 `Runnable wrap(Runnable task)`、`<V> Callable<V> wrap(Callable<V> task)` 和 `TaskDecorator compose(TaskDecorator business)`（`business` 可为 `null`）。捕获时机为调用 wrap 或框架提交任务时。快照只携带提交时的不可变 trace 上下文及可空 requestId。进入任务时先保存参与 RPC 观测的同一 ObservationRegistry 的当前 scope，用 setCurrentObservationScope(null) 暂时解除其线程绑定，再安装提交方的 trace 上下文（无父时安装根上下文）及三个身份 MDC 键。这样原生 sender 查找 parent Observation 时无法取到工作线程的旧 Span。有父任务通过恢复的活动 Span 续接链路。finally 按逆序恢复 MDC、trace 上下文和原 Observation scope 引用。仅临时切换绑定，原 Observation 的 close/stop 由原所有者负责。不得清空其他拥有者写入的键。

自动范围限于 Boot 使用默认 Builder 创建且没有用户执行器 Customizer 的 `applicationTaskExecutor` 平台池，以及使用它的 MVC Callable。普通的唯一 TaskDecorator Bean 可自动组合。应用自定义 Builder、任一新旧执行器 Customizer（包括仅调线程数）、自定义 Executor 时，沿用已有退让条件并记录接入提示。应用可在自己的配置中用新增的 `TracingTasks.compose(TaskDecorator business): TaskDecorator` 显式组合，business 可为空。DeferredResult 的生产线程和公共 ForkJoinPool 使用显式任务包装。

工作线程从外到内的顺序为 **旧全 MDC 快照（仅原开关开启时）→ Observation 隔离、追踪 scope 与三个身份键 → 业务装饰器的 before、任务主体、after**，按相反顺序退出。这样 before/after 中的日志与 RPC 使用提交方的真实 Span，旧快照中的身份键由追踪层校正。自动和显式接入使用同一组合逻辑；两项能力同时开启时只安装一个组合装饰器，由 Log 提供可选的全 MDC 外层，Tracing 侧负责组合，旧安装点退让，既有公开 MdcTasks.compose 单独使用的语义保留。显式接入传入原始业务装饰器，让相应开关负责 MDC 外层，避免重复套用旧包装。

## 导出边界和资源预算（S6）

异步 BatchSpanProcessor 有界队列配置为 2048 个 Span、每批最多 512 个、调度间隔 5 秒、单次发送超时 5 秒、关闭等待总上限 10 秒。队列满时丢弃待发送数据并按 `1 分钟` 窗口限频诊断。Mimir 不叠加应用重试或磁盘队列，实际 HTTP delegate 设置 5 秒调用超时，批处理器同步配置等待上限。传输层重试受同一截止时间约束。业务线程只结束 Span；关闭由 provider 的唯一所有者执行。以上为实现预算，不构成延迟 SLA。

在包装 exporter 的批次边界创建 SpanData 只读投影，转发 export、flush 和 shutdown。保留 ID、父关系、角色、时间及错误状态码；状态描述清空。异常事件只保留异常类型及时间，删除消息与堆栈。按类型白名单仅保留 9 项网络/异常属性（字符串：`http.method`、`http.request.method`、`http.route`、`rpc.system`、`rpc.service`、`rpc.method`、`exception.type`；数值：`http.status_code`、`http.response.status_code`）；拒绝任意事件文本、原始 URL（含 `url.path`/`http.url`）、头、请求体、requestId 及业务 MDC。Span 名使用路由模板或 RPC 接口/方法，未知路由降级为 HTTP 方法，仍无可用属性时降级为 `"span"`。原生 Span 也经过同一投影，对名称、事件、link 属性使用相同的数据约束；不得把原始异常字符串搬到其他字段。受控 Resource 仅导出 `service.name`、`service.namespace`、`service.version`、`service.instance.id` 四个服务身份字段。失败日志不得倾倒原始批次内容。

投影分别处理网络传播与 OTLP 编码。网络侧遵循 S2 传递有效 tracestate。导出侧重建 Span 和 Link 的上下文，保留 ID 和采样标记，清空两者的 trace_state。ScopeSpans 使用空 instrumentation scope（名称、版本、属性为空），省略 scope 和 Resource 的 schema URL。Resource 属性仅取受控服务身份。原生与 Mimir 数据共用这套投影，投影不回写活动上下文。

## Testing Strategy

各接口与规格场景（S1–S6）按如下测试分层映射并在对应模块落实：

| 规格 / 接口边界 | 单元测试 | 容器 / 协议集成测试 | 发布消费者与全量门禁 |
|---|---|---|---|
| 启动诊断、管线选择与导出开关（S1） | `TracingStartupTest`、`TracingPipelineTest`、`TracingAutoConfigurationTest`、`TracingTransportClasspathTest` | Boot Actuator / OTel Bridge / 冲突 exporter 组合上下文测试 | `consumer` 隔离消费者依赖树与零传递依赖校验 |
| W3C 传播、采样与 MDC 作用域（S2） | `TraceContextPropagationTest`、`TraceMdcScopeTest`、`TraceObservationHandlerTest` | `TracingOtlpIntegrationTest` 采样边界对照 | 双 JVM 候选制品链路探针 |
| MVC 入口、`WebTraceIdentity`、`AccessLogContext`、`HttpObservationFilterOwnership`（S3） | `TraceRequestLifecycleUnitTest`、`TracingWebConfigurationTest` | `TracingServletLifecycleTest`（真实嵌入式 Tomcat 同步/Callable/DeferredResult/ERROR/冲突 Filter/缺失 Valve） | MVC 消费者 Web 开关正反例与外置 WAR 诊断 |
| `RpcTracingStrategy` / `RpcTraceCall` / Feign / Dubbo（S4） | `OtelRpcTracingStrategyTest`、RPC Core/Feign/Dubbo 单元测试 | Feign 重试与 LoadBalancer 测试、Dubbo 双提供端 failover / 异步 Future 取消 / A→B→C 附件测试 | 跨进程 Feign 与 Dubbo 链路验证 |
| `TracingTasks` 与执行器组合（S5） | `TracingTasksTest`、`TracingTaskExecutionAutoConfigurationTest` | 线程池复用、嵌套、`MdcTasks` 组合与自定义 Customizer 退让测试 | 端到端 MVC → 异步任务 → Dubbo 链路 |
| OTLP 脱敏投影、有界队列与限频诊断（S6） | `SanitizingSpanExporterTest`、`ExportDiagnosticsTest` | `TracingOtlpIntegrationTest`（HTTP/protobuf 解码、慢响应超时与关闭上限） | `quality --mode full` 全仓门禁与 `TracingArchitectureTest` |

各阶段实施清单与完成状态见[实施计划](./plan.md)。
