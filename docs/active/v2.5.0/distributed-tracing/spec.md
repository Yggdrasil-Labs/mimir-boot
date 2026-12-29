# v2.5.0 标准调用链需求规格

接入方显式启用追踪后，可以从一次 MVC 请求的响应找到日志及已采样的跨服务调用。以下场景定义消费者可观察的结果，决策来源见[版本讨论](../brainstorm.md)。首版验证 Java 17、Spring Boot 3.3.13、Micrometer 与 OpenTelemetry。

## S1 启用、启动诊断与退出

| 应用条件 | 动作 | 可观察结果 |
|---|---|---|
| 未引入 Starter，或已引入且两个开关均关闭 | 启动并执行旧请求 | 旧头、MDC、RPC Bridge 和用户既有观测继续按各自配置工作，Mimir 不接管或发送 |
| 追踪开启、导出关闭，无 OTLP 依赖 | 启动并发起请求 | 可通过 ID 关联日志，Mimir 向采集端发送次数为 0 |
| 追踪关闭、导出开启 | 启动应用 | 启动失败，显示两个开关的实际值和两种修复方式 |
| 追踪开启，但 `management.tracing.enabled=false` | 启动应用 | 启动失败，指出两个开关冲突（`mimir.boot.tracing.enabled=true` 与 `management.tracing.enabled=false`） |
| 只有 Boot 提供的 Tracer.NOOP，没有活动 provider | 开启追踪并处理允许观察的请求 | 使用一套真实管线，响应 trace ID 与入口 Span 一致。显式配置不可用的 ObservationRegistry.NOOP 时启动失败并指出冲突 Bean |
| 导出关闭，地址配置有误 | 启动应用 | 跳过导出地址校验。导出开启后，地址错误的启动输出和异常链只提示配置键与修复方法，不含原值 |
| 导出开启，缺少 exporter 或地址缺失、非法 | 启动应用 | 启动失败，分别给出缺少的 Maven 坐标或地址配置项 |
| 兼容 Boot 管线含默认批处理器，其发送路径为空，且已配置 `management.tracing.propagation.type=w3c`、`management.tracing.baggage.enabled=false` | 开启 Mimir 导出并发送一个已采样 Span | 启动成功，采集端收到该 Span 一次 |
| 导出开启，同时检测到应用自行注册了导出同一批 Span 的导出器 | 启动应用 | 启动失败，标识冲突及两种修复方式：关闭 Mimir 导出或移除冲突组件 |
| 开关及配置有效，采集端离线 | 启动并处理成功和失败请求 | 启动成功，业务返回值、异常和 HTTP 状态与采集端在线时一致；启动 INFO 日志记录导出已启用，运行期实际发送失败按 1 分钟窗口限频输出 WARN 诊断日志 |

## S2 身份、采样与日志

| 输入 | 动作 | 可观察结果 |
|---|---|---|
| 有效已采样 W3C 父上下文，旧 X-Trace-Id 与其冲突 | 执行请求并调用下游 | 延续父 trace ID，入口 parent span ID 对应入站 parent-id。响应 X-Trace-Id、业务与访问日志的 traceId 均为实际值。业务日志的 spanId 对应该作用域 |
| 合法 traceparent，tracestate 缺失或无法解析 | 接收入站请求并调用下游 | 保留入站 trace ID、parent-id 和采样决定，出站不携带无法解析的 tracestate |
| 缺失或无效 traceparent，同时带合法 tracestate 或旧 ID | 执行请求 | 丢弃入站 tracestate，创建新 trace，采样采用 Boot 本地比例。在 0 和 1 两个边界分别观察零导出和导出 |
| 有效未采样上游，本地比例为 1 | 发起下游调用 | 日志和响应仍可关联到原 trace，下游收到未采样标记，采集端没有本次 Span；相反组合沿用已采样决定 |
| 有 tracestate、baggage 和合法 X-Request-Id | 处理后经 Feign 或 Dubbo 发出 | 保留有效 W3C 链路状态；Mimir 不自动转发 baggage。响应保留请求关联 ID，requestId 默认不作为 Span 属性；请求和响应均无合法 ID 时沿用现有生成规则 |

MVC 接管后，允许观察与按请求跳过观察两条路径共用 requestId 规则。若前置 Filter 已将响应 X-Request-Id 设为合法值 `filter-1`，即使请求携带 `joint-request-1`，响应、业务日志、访问日志和本次请求派生的异步快照也统一使用 `filter-1`。若预设响应值无效或缺失，优先使用合法请求值，否则生成新值，并把选定值写回响应。关闭追踪时遵循 S1 的既有行为。

## S3 Spring MVC 入口

| 场景 | 时序或输入 | 可观察结果 |
|---|---|---|
| 全局追踪开启，`mimir.boot.web.enabled=false` | 请求经过 MVC，再调用已启用的 RPC | Mimir 跳过 MVC 入口观察和两个响应 ID 头的写入。应用已有的 HTTP 观测继续按其配置运行，RPC 仍按 S4 工作 |
| 全局追踪与 Mimir Web 均开启，MVC 部署缺少终态适配器 | 启动应用 | 启动失败，诊断标明实际容器、部署方式、两个开关及支持的嵌入式 Tomcat 方式。关闭全局追踪可沿用原有 Web，关闭 Mimir Web 可独立使用已启用的 RPC 追踪 |
| 全局追踪与 Mimir Web 均开启，应用自行注册或通过代理映射了额外的 `ServerHttpObservationFilter` | 启动应用 | 启动失败，诊断列出冲突的 Filter/Bean 注册名，并提示移除冲突 Filter 以保留 Mimir 容器终态，或关闭 `mimir.boot.tracing.enabled` / `mimir.boot.web.enabled` |
| MVC 接管已启用，Boot 配置明确禁用了实际入口观察名 | 启动应用 | 启动失败，指出生效的禁用项和入口观察名 |
| 应用的 ObservationPredicate 按请求拒绝入口观察 | 分别访问被允许和被拒绝的路径 | 允许的请求遵循 S2/S3。被拒绝的请求正常执行业务，入口 SERVER 和入口指标均为零，Mimir 跳过 X-Trace-Id 写入并保留应用预设值，X-Request-Id 仍按 S2 回传 |
| 应用自定义 HTTP 观察名或低基数标签 | 对同一请求比较接管前后的指标 | 指标名与约定的低基数标签一致，每个请求计数一次 |
| 同步，返回 HTTP 200 | 响应体表示业务失败，观测层未收到异常 | 一个 SERVER Span，状态保持默认；不解析业务码 |
| Callable 或 DeferredResult 成功 | 控制器返回，稍后完成并重派发 | 同一请求只有一个 SERVER Span，结束时间覆盖最终完成，重派发和提交响应时的 ID 一致 |
| 同步异常、异步异常或超时 | 抛出可观测异常或返回服务端错误状态 | 记录实际失败终态，只结束一次。超时按容器最终 HTTP 结果和可观测异常判定 |
| 同步抛错，有或无 ERROR 重派发 | 错误页延迟完成，或容器直接终止请求 | 有错误页时，其执行期间入口 Span 仍活动。两条路径均在请求终结后得到一个已结束的 SERVER Span，记录可见异常和最终可见的 HTTP 状态 |
| ASYNC 重派发触发 sendError(503) | 容器进入并延迟完成 ERROR 页 | 错误页执行期间仍能访问同一入口 Span。页面结束后恰有一个已结束的 SERVER，耗时覆盖错误页，状态反映最终可见的 HTTP 结果 |
| 结束入口观察时应用的观测处理器抛出运行时异常 | 完成请求并在同一工作线程处理下一请求 | 业务响应及原有容器访问日志正常，按 1 分钟窗口限频输出含阶段与异常类型的 WARN 诊断日志，后续请求使用自己的身份 |
| 容器复用线程 | 顺次处理不同 trace 的请求 | 请求结束后恢复进入作用域前的上下文，后一请求的日志无前一请求的 ID |

## S4 Feign 与 Dubbo 调用

| 场景 | 动作 | 可观察结果 |
|---|---|---|
| 已采样 MVC 请求调用 Feign | 一次发送成功并到达下游 | 一个 CLIENT Span，其父为当前调用 Span；下游 SERVER Span 的父为该 CLIENT Span |
| Feign 超时后重试成功 | 两次发送分别到达下游 | 两个同 trace、不同 span ID 的 CLIENT Span，分别记录失败、成功和各自耗时。每次到达下游的请求以对应尝试为父 |
| RPC Core 模块、相应协议模块或该协议的上下文传播被显式关闭 | 启用全局追踪并调用该协议 | Mimir 跳过对应协议的追踪和载体改写，其他启用的协议继续工作；应用独立观测沿用原有配置 |
| RPC Core 与协议模块均启用，分别切换核心模板和协议传播开关 | 直接使用 RpcExecutionTemplate，再调用 Feign、Dubbo | 核心传播开关仅控制模板注入。两个协议分别服从自己的传播开关 |
| Dubbo 同步返回或抛错 | 消费端发出，提供端执行 | 各端各有一个对应角色的 Span，关系为调用方当前 Span → CLIENT → SERVER，各自反映本端结果 |
| Dubbo A → B → C，A 发送 baggage 和业务附件 | B 依默认附件规则调用 C，再以显式出站 baggage 调用一次 | 首次 C 收到有效 W3C 字段与原有业务附件，未收到 baggage。第二次 C 收到 B 显式设置的 baggage。两次 C 的 SERVER 都以对应的 B 出站 CLIENT 为父 |
| Dubbo C 返回响应附件，B 另设本端响应附件 | A 接收 B 的结果 | 默认情况下 A 收到两端的业务附件。配置反向附件选择器时，A 收到被选中的下游附件及 B 自设的附件。追踪开关两侧结果一致 |
| Dubbo 集群故障转移 | 首次尝试失败后换另一提供端成功，或全部尝试失败 | 一次集群调用只有一个 CLIENT Span，覆盖全部尝试，按最终结果记录成功或失败。每次实际到达提供端的请求各有一个 SERVER Span，其父均为该 CLIENT |
| Dubbo 接口返回 CompletableFuture | Future 延迟成功或异常完成 | 各端在本端实际完成时结束一次，耗时包括等待时间；调用线程提前归还，后续请求不继承前一次上下文 |
| 提供端 Future 仍挂起 | 消费者成功取消代理返回的业务 Future，随后提供端正常完成 | CLIENT 在消费端取消时按异常完成并结束一次，晚到结果不能改写。SERVER 在提供端实际完成时结束 |

## S5 异步传播

| 输入 | 动作 | 可观察结果 |
|---|---|---|
| 标准受管执行器或显式包装的自建线程池，提交时有活动上下文 | 在线程池执行日志和 RPC 调用 | 任务日志延续提交时的 traceId、spanId 及 requestId。任务本身新增 Span 数为 0，内部 RPC 正常建子 Span |
| 提交方带 tenantId 或其他业务 MDC 字段 | 使用新的默认包装器 | 仅传播追踪上下文和 requestId。业务显式装饰器仍可传播其负责的字段 |
| 无父上下文、嵌套任务、任务抛错或线程复用 | 在已有上下文的工作线程上执行并退出 | 作用域内不误用工作线程的旧请求身份，结束后恢复原有上下文及其 MDC 值，保留异常语义 |

提交方无父上下文、工作线程已有活动 Observation 时，任务内发起的第一个 RPC 从新 trace 的根开始。任务正常返回或抛错后，线程恢复先前的 Observation、Span 和 MDC。

使用业务任务装饰器时，其 before、任务主体和 after 都在提交方追踪作用域内执行。Boot 默认平台池遇到用户 Builder 或执行器 Customizer 时由应用显式组合装饰器，原有定制继续生效。

## S6 OTLP 传输和导出数据

| 输入 | 动作 | 可观察结果 |
|---|---|---|
| 采集端可用且请求已采样 | 接收并解码 HTTP/protobuf 请求 | 收到预期的 trace、parent、span ID、角色、起止时间、结果及受控服务身份（仅保留 `service.name`、`service.namespace`、`service.version`、`service.instance.id`，`service.name` 缺失依次回退 `spring.application.name` 与 `unknown_service`）。请求唯一标识和原始请求体不出现在默认导出字段中 |
| 原生观测或 Mimir 记录带消息和堆栈的异常 | 经 Mimir 导出 | 采集端能识别失败状态和异常类型；Span 属性、状态描述、异常事件均不含异常消息或堆栈 |
| 上游 tracestate、原生观测的 scope 元数据或 Link 中带请求标记 | 发起下游调用并解码完整 OTLP 请求 | 下游按 S2 收到合法 tracestate。导出报文中 Span 和 Link 的 trace_state 为空，scope 元数据为空，整包均无该标记，trace/span ID 和父子关系可重建 |
| 采集端持续故障或响应缓慢 | 连续完成业务请求再关闭应用 | 业务线程不等待远端确认；导出批处理有界队列（容量 2048、单批最多 512、调度间隔 5 秒、单次发送超时 5 秒）满时丢弃并限频诊断，关闭等待上限 10 秒 |

首版 MVC 接管范围为 Boot 管理的嵌入式 Tomcat（验收基线 10.1.42）。其余范围为 Feign、Dubbo 以及设计中列出的执行器。WebFlux、Brave 双实现、gRPC 导出、业务步骤 Span API、指标告警和采集平台部署不在本次验收范围。生产与测试清理继续按[版本待办](../release.md#待办事项)独立规划。

## 全局约束（Constraints）

- **运行与验证基线**：Java 17、Spring Boot 3.3.13（嵌入式 Tomcat 10.1.42）、Micrometer Observation 1.13.15、Micrometer Tracing 1.3.13、OpenTelemetry SDK 1.38.0。
- **合法 `X-Request-Id` 格式**：首字符须为 ASCII 字母或数字，总长度 1–64，仅允许 `A–Z`、`a–z`、`0–9`、`.`、`_`、`-`（正则 `^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$`）；不满足时视作非法并按 S2 回退或重新生成。
- **导出资源预算与依据**：异步批处理采用标准有界配置（队列容量 `2048`、单批上限 `512`、调度间隔 `5s`），并将单次 HTTP 导出超时收敛为 `5s`、与停机排空的 `10s` 关闭等待上限对齐，确保采集端故障时业务线程不阻塞、停机等待有界。
- **故障限频诊断周期**：OTLP 批处理队列满丢弃、导出发送失败及容器终态回调异常统一按 `1 分钟` 周期限频输出诊断日志，避免采集端或处理器持续异常时冲垮应用日志系统。
