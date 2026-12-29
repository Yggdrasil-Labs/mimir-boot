# v2.5.0 标准调用链实施计划

目标是让消费者在不升级 Java/Boot 基线的前提下按需启用一套追踪管线。实施输入为[需求规格](./spec.md)、[详细设计](./design.md)和[架构 RFC](../../../design-docs/arch-distributed-tracing.md)。跨模块依赖调整按项目约定在 RFC 批准后实施。下文的模块路径以 `mimir-boot-starters/` 为起点。

## 文件范围与实施状态总览

T1–T5 主体实现与分阶段本地验收已随 PR `#373`（提交 `0b976683`）合入 `develop`/`main`；T3 与 T4 并行开发时的共享文件归属约定如下：T1 预声明 `mimir-boot-starter-tracing/pom.xml` 的全部可选依赖并维护 `TracingArchitectureTest.java`；T3 负责 `web/`、`task/` 与 `TracingTaskBeansAutoConfiguration`，以及消费侧 `WebTraceIdentity`、`AccessLogContext`、`TaskContextPropagation`；T4 负责 `rpc/` 与 `TracingRpcAutoConfiguration`，以及消费侧 `RpcTracingStrategy`、`RpcTraceCall`、`RpcTraceScope`；`AutoConfiguration.imports` 按固定顺序合并后进入 T5 集成验证。

| 阶段 | 主要涉及模块 / 文件范围 | 状态 |
|---|---|---|
| T1 | `mimir-boot-starters/mimir-boot-starter-tracing/pom.xml`、`TracingArchitectureTest.java`、`mimir-boot-starters/pom.xml`、`mimir-boot-bom/pom.xml`、`mimir-boot-bom/README.md`、`tools/engineering/src/release/fixture-consumer.mjs` | 已完成（`0b976683` 本地已验证） |
| T2 | `mimir-boot-starter-tracing` 的 `core/`（含模块内部 `TraceMdcScope`）、`export/`、`config/` 包；`mimir-boot-common` 的 `MdcScope` 受管作用域（供 `web`/`rpc-core`/`dubbo` 等依赖 `common` 的模块复用） | 已完成（`0b976683` 本地已验证） |
| T3 | `mimir-boot-starter-web`（`WebTraceIdentity` 等）、`mimir-boot-starter-log`（`AccessLogContext`、`TaskContextPropagation` 等）与 `mimir-boot-starter-tracing` 的 `web/`、`task/` 适配 | 已完成（`0b976683` 本地已验证） |
| T4 | `mimir-boot-starter-rpc-core`（`RpcTracingStrategy`/`RpcTraceCall`/`RpcTraceScope` 等）、`mimir-boot-starter-feign`、`mimir-boot-starter-dubbo` 与 `mimir-boot-starter-tracing` 的 `rpc/` 适配 | 已完成（`0b976683` 本地已验证） |
| T5 | 模块与全局 README、隔离发布消费者、双 JVM 探针及完整工程门禁 | 本地已验证（待远端 CI 与发布后验证） |

## T1 建立制品和配置边界（已完成）

- 新建 `mimir-boot-starter-tracing/pom.xml`、模块内 Java 配置包、自动配置 imports、模块 ArchUnit 测试。修改聚合 `mimir-boot-starters/pom.xml` 和仓库根下的 `mimir-boot-bom/pom.xml` 登记制品。遵循[新增 Starter 规程](../../../engineering/new-starter.md)的 PMD、CPD 和测试依赖设置。
- 新模块进入 Reactor 后，仓库根下 [fixture-consumer.mjs](../../../../tools/engineering/src/release/fixture-consumer.mjs) 通过 `readStarterArtifacts` 直接从 `mimir-boot-starters/pom.xml` 动态解析 `starterArtifacts`（不再手工维护静态列表），并按制品身份为 `mimir-boot-starter-test` 分配 `test` scope，供正式发布消费者门禁长期复用。
- 在实际基线 Boot 3.3.13、Micrometer Tracing 1.3.13、OTel 1.38.0 下验证 SDK 所有权与类路径：空应用、仅 Actuator、已有 OTel bridge、应用已有 exporter、用户自建 provider。比较加入 Starter 前后两开关关闭时的自动配置、旧头、日志、RPC 与网络发送。
- 建立 S1 的正反启动用例，覆盖四种开关组合、依赖/地址错误、冲突与自管导出。Boot 默认批处理器的 exporter 和 reporter 均为空时断言启动成功。给同一管线增加 exporter 或 reporter 时断言启动失败，诊断指出冲突项。确认启用追踪而不装 exporter 可以运行，有 exporter 类但导出关闭时不装配 Mimir 导出路径。用 BOM 消费者的 dependency tree 确认 exporter、Web、Feign、Dubbo 未被传递引入。
- 启用导出时分别用含特征串的 URI 语法错误、含用户信息的地址，以及 exporter 构造时携带原串的异常验证诊断。检查完整启动输出和异常链，断言含配置键及修复提示、零特征串；同一错误地址关闭导出后能启动。
- 用 Actuator 加 Micrometer Tracing API、缺 bridge 的上下文验证 Tracer.NOOP 回退：允许的观察恰有一个真实 Span，已有指标仍计数一次。显式提供 ObservationRegistry.NOOP 时断言启动失败且诊断含 Bean 名。
- 先以最小可运行上下文证明 Observation、OTel scope 与原生处理器只会创建一个 Span，再铺开模块。若同一依赖组合无法同时满足显式启用和用户原生配置共存，修正 RFC 与接入设计后继续。

## T2 实现上下文、采样与安全导出（依赖 T1，已完成）

- 在新 Starter 的 `core`、`export` 包实现 scope（含模块内独立的 `TraceMdcScope`，不引入对 `mimir-boot-common` 的依赖）、W3C 传播和采样，装配有界批处理器、导出数据投影和诊断；同时在 `mimir-boot-common` 提供 `MdcScope` 供 `web`/`rpc-core`/`dubbo` 等依赖 `common` 的模块复用。覆盖 Boot 已管理和 Mimir 自管 provider 的受支持分支。
- 用固定 ID 验证有效父、非法父、冲突旧 ID、上游标记与本地 0/1 反向组合、传播器不注入 baggage；对成功和错误各注入一个原生 Span 与一个 Mimir Span。阻塞接收端直至队列满，核对实际丢弃与可观测的限频诊断；用慢响应分别验证 HTTP 调用的 5 秒截止和关闭调用的 10 秒等待上限（S1、S2、S6）。
- 分别传入合法 traceparent 搭配缺失、无法解析的 tracestate，断言入口 trace ID、parent span ID 和采样位均与远端一致，下一跳不带无效状态。再分别用非法、缺失的 traceparent 搭配合法 tracestate，断言使用新 trace 和本地采样决定，丢弃原 tracestate。
- 复用 T1 的 Boot 空默认批处理器配置，启用 Mimir 导出并结束一个已采样 Span。等待批次发送完成后，由本地 HTTP/protobuf 接收端解码，断言同一 trace ID 和 span ID 的记录恰好出现一次。对照原生与 Mimir Span，检查父子和 Link ID、时间、异常类型与服务身份。将不同特征串分别放入异常消息和堆栈、Span/Link 的 tracestate、Link 属性、scope 名称/版本/属性和两级 schema URL。断言出站协议载体仍有合法 tracestate，完整解码报文中逐字段查找均无这些特征串，两个 trace_state、scope 元数据和 schema URL 均为空。关闭导出无发送；端点离线不影响业务；重复关闭不能重复发送或无限等候。

## T3 接入 MVC、访问日志和执行器（依赖 T2，已完成）

- 修改 Web 的 `interceptor/TraceInterceptor.java`、`config/WebAutoConfiguration.java`、`advice/ResponseBodyEnhancer.java` 并新增 `tracing/WebTraceIdentity.java`，修改 Log 的 `web/AccessLogAutoConfiguration.java`、`web/AccessLogFilter.java`、`config/MdcTaskExecutionAutoConfiguration.java`、`task/MdcTaskDecorator.java` 并新增 `web/AccessLogContext.java`、`config/TaskContextPropagation.java`，路径均位于对应模块现有 Java 包下。新增 Tracing 侧 `web/`、`task/` 适配与自动配置类。保留 `MdcTasks`、旧 MDC 开关和公开接口。
- 覆盖 `ServerHttpObservationFilter` 双所有者启动冲突检测：分别通过 `FilterRegistrationBean`、`DelegatingFilterProxyRegistrationBean`、裸 `ServerHttpObservationFilter` / `DelegatingFilterProxy` Bean 以及程序化 `ServletContext.addFilter` 注册额外观察 Filter，断言应用在启动阶段失败并列出冲突注册名及修复建议；关闭 `mimir.boot.tracing.enabled` 或 `mimir.boot.web.enabled` 时退让正常启动。
- 真 Servlet 容器覆盖同步成功/异常，Callable、DeferredResult 成功/异常/超时，含超时后回退写响应和重派发。断言请求终态前 Span 未结束，之后恰有一个 SERVER，HTTP 结果、响应头、业务和访问日志符合 S2/S3。两种观测配置下检查原生指标仍只记录一次。复用前置 Filter 写入 `filter-1`、请求携带 `joint-request-1` 的场景。启用追踪时断言响应头只有 `filter-1`，业务、访问及异步任务日志的 requestId 也均为 `filter-1`。补验预设响应值无效时回退到合法请求值、两者均无效时生成并回传同一新值。关闭追踪时运行既有兼容用例。
- 入口观察禁用矩阵覆盖全名、父级及 all，检查启动诊断；另以更具体的开启值覆盖父级禁用，验证能启动。自定义谓词仅拒绝一条路径，两条路径各发一次已采样请求，核对 SERVER 数和入口指标分别为 1、0。被拒绝请求验证两个响应头（含应用预设 trace ID 的对照）、业务成功和重派发仍跳过；允许但未采样的请求单独验证响应有真实 ID。分别使用 Boot 自定义指标名和应用 convention 提供的指标名及固定低基数标签，以接管前的 MeterRegistry 为基线，逐项比较名称、标签及每次请求计数增量。
- 用真实容器分别触发同步异常进入 ERROR 错误页和无 ERROR 派发的请求终止。记录实际派发序列，阻塞错误页时断言已结束 SERVER 数为零，释放后核对最终状态和异常。无重派发时等待容器终态回调，核对同一组终态断言。另以客户端断开、多轮 startAsync 后完成覆盖监听器移交。每例最终恰有一个已结束的 SERVER，线程归还后恢复原上下文。
- 在嵌入式 Tomcat 10.1.42 上让 ASYNC 重派发调用 sendError(503)，用闩锁阻塞真实 ERROR 页。核对页内活动 Span 与入口一致、已结束 SERVER 数为零。释放后等待容器终态回调，断言恰有一个已结束 SERVER、结束时间覆盖错误页、最终 HTTP 状态为 503。分别在访问日志开启与关闭时运行，已有容器访问日志仍按原配置记录。
- 在真实嵌入式 Tomcat 中让应用 ObservationHandler 的 onStop 对首个请求抛出 RuntimeException。断言客户端收到预期状态与正文、排在 Mimir 后的 Context 访问日志及 Engine 访问日志各执行一次、故障处理只尝试一次且释放请求属性中的引用。复用同一工作线程发送第二个请求，检查响应、日志和活动 Span 使用新的请求身份。
- 单线程复用、嵌套、CallerRunsPolicy、抛错、无父任务、有业务装饰器及旧 MDC 开关组合覆盖 S5。预置工作线程的旧身份，在装饰器 before、任务主体和 after 三处分别断言活动 Span、traceId、spanId、requestId，并验证回调中 RPC 的父节点。正常与抛错退出后均检查旧状态恢复。另用真实 Micrometer sender handler 构造无父提交、工作线程已有带 Span 的 Observation 的用例。断言任务内首个 RPC 无父且使用新 trace；有父对照只续接提交方 Span。分别在正常、抛错和嵌套退出后核对原 Observation scope 对象、活动 Span 和 MDC 均已恢复。另覆盖自定义 Builder、仅调池参数的 Customizer、设置装饰器的 Customizer：三者先验证自动退让且已有配置有效，再显式组合并复验三个阶段及单次执行。

## T4 接入 RPC 与两种协议（依赖 T2，可与 T3 并行，已完成）

- 修改 RPC Core 的 `tracing/`（新增 `RpcTracingStrategy`、`RpcTraceCall`、`NoopRpcTrace` 并扩展既有 `RpcTraceScope`）、新增 `config/RpcTracingEnabledCondition.java` 及修改必要的 `support/RpcExecutionTemplate.java`。为协议提供调用句柄，复用原有 Hook 生命周期。共用 tracing 模块内 rpc 适配包由此任务负责。先验证旧 Bridge 实现和自定义 Hook 仍可加载执行，再分别对接协议。分别切换 RPC 核心、单协议和协议传播开关，在原生、兜底两种模式下比对 Mimir 的角色 Span、发送头和治理 Hook；禁用单协议不影响其他协议。
- 在模块均启用时交叉设置核心模板传播关、协议传播开，以及核心模板传播开、协议传播关。直接调用模板检查 Bridge 注入次数，分别通过 Feign/Dubbo 检查 CLIENT 数及接收端 W3C 字段，治理 Hook 仍遵循原配置。
- Feign 修改 `client/RpcFeignCapability.java`、`client/RpcFeignClient.java` 和模块自动配置。基于普通 Client、Feign Retryer 及 Spring Cloud LoadBalancer 内部重试实测最终传输委托位置。首次 IOException、第二次成功，接收端记录两个不同父节点，具备两个且仅两个已结束的客户端 Span。若传输库内部重试或重定向绕过该位置，需在对应传输拦截点观察，或在支持配置中显式关闭隐藏重放；不能以一个外层 Span 通过两次发送的验收，不静默改写用户重试策略。
- 使用真实命名 Feign 客户端核对 Capability 的所有者。覆盖默认继承、关闭父配置继承及自定义 Capability，并记录需显式接入的组合。不重试的 404/500 应保留原响应正文和治理 Hook 结果，CLIENT 记录 HTTP 错误。
- Dubbo 修改 `filter/RpcDubboFilter.java`、模块自动配置及必要的 Dubbo 扩展注册资源。验证 Spring 与 Dubbo 使用同一 Registry、原生和 Mimir 的同角色观测不重复。覆盖同步抛错、Future 正常/异常、Result 自带异常和取消；分别断言调用线程与完成线程恢复，消费端、提供端各结束一次（S4）。在消费端引用代理增加业务 Future 终态适配，专门验收代理返回对象：保持真实提供端 Future 挂起，对消费者收到的 Future 调用 cancel 并断言成功，立即核对 CLIENT 已按取消结束且 SERVER 尚未结束。再放行提供端成功返回，断言 SERVER 完成一次、CLIENT 计数和状态不变。原有直接取消底层 responseFuture 的用例单独保留。
- 用两个真实 Dubbo 提供端分别跑原生与兜底路径。令第一端收到请求后发生可重试的非业务故障，分别让第二端成功和失败。按实收数据断言每次集群调用恰有一个 CLIENT，起止时间包含两次尝试，状态对应最终结果；两端各有一个 SERVER，两者的 parent span ID 均等于同一个 CLIENT ID。补验连接在到达第一端之前失败时该端 SERVER 数为零。
- 用 A → B → C 的真实 Dubbo 消费者链路覆盖默认附件透传，分别运行原生与兜底 sender。A 显式发送 baggage、有效 tracestate 和普通业务附件，B 确认入站值可读。B 首次沿用默认出站附件，C 实收无 baggage；第二次 B 显式设置出站 baggage，C 收到该值。两次均检查业务附件、tracestate 和 C 的 SERVER 父 ID 与 B 对应 CLIENT ID。另用应用 selector 仅选择部分附件，并关闭协议追踪作基线对照，核对各自的选择结果。
- 在同一 A → B → C 用例中由 C 返回 reply-marker=c1 和一个额外附件，由 B 添加 b-marker=b1。默认路径断言 A 收到三项。让 B 的应用 selectReverse 仅选 reply-marker，断言 A 收到 reply-marker 和 b-marker，额外附件缺失。两种配置分别对比开启和关闭追踪的结果。
- Feign、Dubbo 各跑一次真实网络载体传播。受控 injvm 或模拟 Client 可证明生命周期，跨进程父子关系必须由消费者验证。

## T5 消费者、使用说明与完整验收（依赖 T1 至 T4，本地已验证）

- 在新模块 README 写入实际 Maven 坐标、开关、完整 traces URL、旧应用迁移、支持的执行器与传输组合、冲突诊断和关闭方式。同步相关模块 README（含受 `contracts` 强制校验的 `mimir-boot-bom/README.md` 支持等级表）、能力导航与实际依赖图。使用当次候选制品在独立消费者 POM 中启动 MVC 调用方及 HTTP/Dubbo 下游，避免引用已发布旧版本。协议接收端可放入模块集成测试或临时消费者环境。
- 在发布消费者门禁中检查本轮隔离 fixture 已部署 tracing JAR 与精简发布 POM，消费者依赖树包含候选版本，二者的本地缓存来源标记均指向本轮 fixture。核对 starter-test 仍为 test scope。
- 以采集端收到的数据重建两条链：MVC → Feign → 下游 MVC，以及 MVC → 显式包装的任务 → Dubbo → 提供端。按 S1 至 S6 对照父子关系、节点数、日志 ID、故障终态、未采样传播和数据过滤。对照候选和旧消费者的禁用路径，单独记录真实网络和故障验收结果。
- 在 MVC 消费者中固定全局追踪开启，分别设 Web 开关为 true、false。关闭时验证 Mimir 入口 Filter 和容器终态适配均未注册，无应用写头时响应缺少两个 ID 头，有应用预设头时保留其值。已有 Boot HTTP 观测仍按原配置计数，调用已启用的 RPC 仍产生 CLIENT。开启时复用 S3 的单 SERVER 和响应头断言。
- 增加外置 Tomcat WAR 启动用例，保留 Catalina 类并使用容器提供的 ServletContext，另覆盖替换为其他 Servlet 容器和嵌入式 Tomcat 缺失 Valve。全局追踪与 Web 同时开启时断言应用启动失败且诊断含实际部署和开关。外置 WAR 分别关闭全局追踪、关闭 Mimir Web 作对照，验证旧 Web 请求可用、仅 RPC 追踪时 CLIENT 正常结束。支持的嵌入式部署复用 T3 验收。README 列明这三种部署方式及对应启动行为。
- 定向入口示例：`./mvnw -pl mimir-boot-starters/mimir-boot-starter-tracing -am verify`；另选受影响的 Web、Log、Feign、Dubbo 模块执行 verify。候选安装后按[消费者验收](../../../engineering/new-starter.md#最小消费者如何验证)执行外部 POM，最后执行 `bash scripts/engineering.sh quality --mode full --source worktree`。只有确实运行的检查才登记到版本记录。

内部类名、测试夹具和不改变契约的适配细节由实施者决定。改变模块依赖方向、公共配置、覆盖的协议/执行器或数据投影边界时同步修订设计。版本清理候选另行安排；本计划不引入专项工程脚本。
