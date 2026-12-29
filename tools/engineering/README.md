# 工程工具

本地与 CI 共用的检查实现，使用 Maven 管理的固定 Node/npm 版本和唯一依赖锁文件。需要 Java 17、Bash、Git、curl；完整发布验收还需要 JDK 的 jar 命令和 GPG。依赖准备和隔离消费者预热需要网络，制品发布仅指向临时 file 仓库。

## 保留范围

`tools/` 最终只保留服务于项目全局、跨需求和跨版本长期实际使用的正式工程脚本，以及必要的配置、依赖清单、锁文件等支持文件。此约束覆盖新增文件、既有脚本内部新增逻辑，以及嵌入字符串或运行时生成的代码；不能只按文件名判断是否通用。

写入前必须在当次变更说明中明确长期职责、实际复用入口，以及当前需求结束后仍需持续维护和运行的理由。无法说明则不得写入 `tools/`；无需另建准入报告或过程文件。接入 CI 或完整门禁、增加调用次数、改名、参数化或包装成通用函数，均不能将专项内容变成全局工具。

- 全局文档检查、构建与测试调度、通用发布及消费者契约属于正式工程工具；其中 `contracts`（`verify-contracts.mjs`）和文档检查 `--self-test` 承担全局门禁自身的内置契约自检，用于防止门禁规则漂移或被静默削弱，区别于禁止保留的独立 `*.test`/`*.spec` 文件、测试目录或单次需求专项验收脚本。
- 不保留用于工具自身回归的独立 test/spec 脚本、测试目录，以及仅供这些测试使用的 fixture 或辅助文件；不得通过改名、包装或嵌入正式脚本规避。临时验证脚本和 fixture 放在临时目录，不提交到 `tools/`。
- 具体功能的回归测试放在所属模块测试目录；单次需求验收、专项功能验证、迁移、排障和实施过程脚本不得放入 `tools/`，也不得将其逻辑嵌入已有全局工具。一次性脚本使用临时目录。
- 临时 fixture 和报告写入运行时临时目录或 CI artifact。工具对发布版本、依赖版本的检查读取当前项目配置或显式输入，不额外固定某次需求的版本。

交付前须检查本次 `tools/` 差异及其调用入口：符合条件的保留，不符合条件的删除或归入所属模块，并同步清理导入、命令接线和文档引用；独立 test/spec 脚本及其专用支持文件必须移除。禁止通过增加新的全局调用来为专项逻辑补造保留理由。

## 日常入口

```bash
# 初始化工具并安装仓库 Git hooks
bash scripts/setup-dev.sh

# 修改工具清单或锁文件后，刷新目标树所需的工具缓存
bash scripts/engineering.sh prepare

# 统一完整验收（本地与 CI 基础检查共用；默认不运行 Sonar）
bash scripts/engineering.sh quality --mode full --source worktree

# 检查暂存区；提交 hook 自动调用
bash scripts/engineering.sh quality --mode quick --source index
```

pre-push 对待推送的提交快照执行离线 quick，检查该提交中的适用格式与工具缓存，不借用未提交修改；完整验收由 CI、发布工作流或显式本地 full 执行。工作区 full 包括未提交文件，不能替代不同输入的 CI 结果。任务选择与触发范围见[测试与质量指南](../../docs/engineering/testing.md)。

## 检查清单

| 模式 | 内容 |
| --- | --- |
| quick | 按变更检查文档与 Java 格式 |
| full | 文档格式、内部链接、导航；构建签名模型；发布工具契约；隔离 Parent/BOM/Starter 消费者；临时 GPG 签名与失败场景；Maven 单元/集成测试、覆盖率、PMD/CPD 和报告核验 |

### 执行顺序与并行调度

full 不根据 CI 环境或 Git 变更范围删减基础检查。发布 fixture 会清理构建产物，因此 Maven 质量构建在最后执行，保留最终测试和 JaCoCo 报告。Java 子检查可单独运行 `bash scripts/engineering.sh java`；其 Maven 基础步骤是 `./mvnw -B -nsu -T<线程数> -Pci clean verify`（`-nsu` 跳过已缓存 SNAPSHOT 的远端更新探测，缺包时仍按需下载），完整入口会继续核验报告。

线程数取 `min(4, os.availableParallelism())`：单核串行，双核使用两个线程，四核及以上最多四个线程。只并行独立 Reactor 模块，模块内部保持既有 Surefire/Failsafe 执行方式。该调度长期由 `java`、full 与 CI 共用；有效模型、逐类测试报告、覆盖率及 PMD/CPD 核验继续覆盖全部适用模块。命令仍由工具生成，不通过 `MAVEN_ARGS` 接受额外参数。

### Java 构建模型与测试核验

Java 子检查通过本轮 `-Pci help:effective-pom` 获取完整 reactor，检查适用插件的执行阶段、扫描范围、报告路径和最低阈值，并明确纯 POM/无源码豁免。它只支持本仓库的 POM/JAR 模块、标准 `src/main/java`/`src/test/java` 和 `target` 输出目录，以及 Parent 的 `*Test`/`*Tests`、`*IT`/`*IntegrationTest` 规则；不模拟 Maven 通用选择器或额外执行 JUnit 发现。配置不在支持范围时明确失败，不能转成无测试豁免。

可清理产物必须位于所属模块的标准 `target` 内；模型按此范围登记 JaCoCo 数据及 XML，清理入口再次核验全部产物和测试报告路径，不允许模块或产物路径经符号链接重定向。

源码 reactor POM（含纯 POM 与 Parent）中声明 profile activation/file 一律拒绝，不论当前是否激活；不解析 Maven 通用 profile。

测试源码的包路径、顶层类名和文件名必须一致，测试命名后缀保留给实际运行的测试类，辅助类或抽象基类不使用这些后缀。构建前按源码路径建立期望清单；成功 `clean verify` 后，所选编译测试类必须与源码清单一致，每个期望类都要有 XML `testcase@classname` 执行证据。异名或独立成员测试类无法对应源码时明确失败；普通嵌套报告按外层类聚合，嵌套类不得另行匹配本阶段包括/排除规则成为独立编译候选。单元测试中的嵌套类可用 `Scenario`，避免 `ScenarioTest`；若进入独立编译候选，则因缺少同名源码而拒绝。参数化执行由 Maven/JUnit 负责。该检查不证明类内所有方法或动态实例都执行，零用例、失败、错误或跳过报告均不通过。清单不从 XML 反推，报告数量不能替代逐类核验。

Surefire 只允许 Parent 的标准包括/排除规则；Failsafe 默认排除成员类。仅当存在具体 IT 类文件排除时，才允许由模块最小 profile 清空插件级 excludes；完整 Parent 链每层的原始 `relativePath`（缺省 `../pom.xml`）解析后，其 realpath 必须与对应 reactor Parent 源码 POM 一致。空 `relativePath`、无法定位或同坐标异源均明确失败且不豁免；不额外读取 reactor 外的 Parent XML 或缓存。此条件不表示非 reactor Parent 一概禁用。执行级显式 IT 排除仍拒绝。该 profile 仅允许一个 Failsafe 插件，其配置只清空插件级 excludes，不含自动激活、属性覆盖、skip、过滤或额外执行。Surefire/Failsafe provider 的 `properties` 仅允许无子元素且文本为空的配置；包含子元素或非空文本时拒绝，不维护参数知识库。外部服务例外由模块 POM 管理，工具不包含功能专用分支。方法、标签、引擎过滤、关闭 XML、skip 和不同配置的重复执行均拒绝，包括经 POM 属性注入的参数。

compiler 源码过滤、自定义源码根、跳过主编译及 `proc:only` 会明确拒绝；自定义 compiler 参数不解释，`compilerArgs` 只保留现有 `-parameters`。不维护源码生成插件或注解处理器知识库；动态追加源码根不属于支持契约，未知生成插件接入前需另行评审，不能据此工具获得生成源码完整性保证。JaCoCo 继续要求默认 agent 属性（不支持自定义 argLine）、最终报告、check、相同 exec、数据追加及不降低 Parent 阈值，比例只支持 0 到 1、至多六位小数；排除仅限既有 entity/dto/vo/Application 范围。Spotless 覆盖标准主源码与测试源码，仅允许既有生成目录排除；插件级和执行级 `baseDir` 的实际路径必须为模块目录。

### JVM 与 Maven 输入隔离

统一入口固定 Maven 命令，不接受 `MAVEN_ARGS` 或 `.mvn/maven.config` 注入额外参数；`MAVEN_BASEDIR`/`MAVEN_PROJECTBASEDIR` 不能切换配置目录。JVM 输入通道为 `.mvn/jvm.config` 及 `MAVEN_OPTS`、`MAVEN_DEBUG_OPTS`、`JAVA_TOOL_OPTIONS`、`JDK_JAVA_OPTIONS`、`_JAVA_OPTIONS`；门禁属性覆盖、`@` 参数文件和 `-XX:VMOptionsFile=` 入口均拒绝，不模拟通用 JVM/shell 参数解析，也不读取这些参数指向的文件。属性键包含引号的写法保守拒绝；属性值中的引号本身允许，但值中若出现空白分隔的门禁覆盖或参数文件文本，即使位于引号内也会被保守拒绝，不应视为支持输入。例如，`JAVA_TOOL_OPTIONS='-Dhttp.proxyPassword="ordinary -Dtest=sample"'` 会被门禁拒绝，尽管原生 JVM 会将该文本作为密码值。模型、清理、构建中断或核验失败均阻断；成功产物与失败诊断分开记录，清理前先使旧成功记录失效，XML/exec 的 SHA-256 绑定本轮构建。

`java`、`build-model`、`consumer` 与 `signing` 门禁的所有受管 Maven 子进程（版本、effective model、构建、Sonar、独立 `generateExpected`、隔离消费与签名）均固定设置 `MAVEN_SKIP_RC=1`，禁用系统和用户 mavenrc 加载；其中 `build-model`、`consumer` 与 `signing` 会清空父环境继承的 `MAVEN_ARGS`，而 `java` 与独立 `generateExpected` 不自动清空 `MAVEN_ARGS`，遇到非空 `MAVEN_ARGS` 由 `validateBuildInputs` 显式报错拒绝。父环境的其他输入仍按上述规则验证，这些设置仅作用于门禁子进程，不改变用户手动运行 `mvnw` 的行为。

### 工作树互斥锁与消费者清单

`java-build-model.mjs` 与报告核验器承担跨模块、跨版本的构建范围和报告完整性检查，长期由 Java 子检查与 full 复用。`quality`、`java`、`build-model`、`consumer`、`signing` 通过共享的 `scripts/lib/worktree-lock.sh` 对同一工作树获取同一把非阻塞 `flock -n` 互斥锁（内部子调用自动重入）：检测到同一工作树已有并发门禁任务时立即以退出码 `2` 拒绝执行，防止并发清理或覆盖 `target/` 产物；`quality --source index` 与 `--source commit` 在独立临时快照目录运行，不占用工作树锁。`fixture-consumer.mjs` 直接从 `mimir-boot-starters/pom.xml` 读取 Starter 列表作为唯一事实源，并按制品身份为 `mimir-boot-starter-test` 分配 `test` scope。修改后按影响范围运行实际 Java 子检查或 full，临时专项探针不进入工具目录。

### PMD / CPD 与发布消费者核验

PMD 与 CPD 要求有主源码或测试源码的 JAR 模块在 `ci` 下严格运行独立坐标 `mimir-boot-code-quality` 的四个 execution：`pmd`/`check`、`test-pmd`/`test-check`、`cpd`/`cpd-check` 和 `test-cpd`/`test-cpd-check`。四次执行必须唯一绑定 `verify`，有效配置逐项匹配 Parent 白名单：主源码 PMD 与 CPD 的 `includeTests=false`，测试 PMD 与 CPD 的 `includeTests=true`；PMD 分别使用唯一的 main/test 规则入口，测试 CPD 的最低重复片段为 100 tokens；拒绝参数差异、跳过和放宽阈值。插件版本须与当前规则制品一致，官方 PMD 实现须与描述符来源版本配对。XML 位于各模块的 `target/mimir-quality/pmd.xml`、`target/mimir-quality/tests/pmd.xml`、`target/mimir-quality/cpd.xml` 和 `target/mimir-quality/tests/cpd.xml`；仅登记有对应源码的报告，测试报告及 PMD 缓存、规则复制目录与主源码隔离。它们与测试和覆盖率产物一起清理并绑定本轮 SHA-256；缺失、摘要变化、违规、处理或配置错误均阻断，两份 PMD 统一汇总为 `java-pmd`，两份 CPD 统一汇总为 `java-cpd`。纯 POM 和无 Java 源码的资源 JAR 明确豁免这两项检查。

JVM 输入检查同时拒绝 `pmd.*`、`cpd.*` 及描述符的无前缀质量属性（如 `minimumPriority`、`minimumTokens`、`aggregate`、`format`），防止有效 POM 未展示的用户属性改变检查。签名模型预热在 Parent 前安装规则资源 JAR。发布消费者长期核验其无普通依赖、无 Java 类、描述符来源、坐标和八个目标，以及两个测试报告目标的 Maven 测试源码根、`includeTests` 默认值和对应 check 的分叉目标；发布 Parent 保持字面版本绑定。继承 Parent 的夹具通过同源插件仓库解析该插件，并以离线 `precheck` 验证自定义 `code/main`、`code/tests` 源码根下的四份报告：主源码和测试 PMD 各一条预设违规，主源码 CPD 零重复，测试 CPD 精确一组至少 100 tokens 的预设重复且定位到 `IsolatedConsumerTest` 的两个不同位置。该夹具的两段重复计算是发布 Parent 测试 CPD 契约的长期输入，防止空报告假通过；仍使用默认只报告行为，PMD 与 CPD 原生开关分别独立。失败消费者和 BOM-only 夹具保持既有目录约定。以上扩展继续复用 `java`、full、CI 与发布消费者入口，后续版本升级质量插件或发布 Parent 时仍须维护。

### Sonar 与历史 Tag 兼容边界

本地 full 默认 `RUN_SONAR=false`，只等价 CI 基础检查，Sonar 在报告中标记为 `not_applicable`。只有已确认目标 Sonar 项目、分支和上传授权，并由受控环境提供 `RUN_SONAR=true`、`SONAR_TOKEN`、`SONAR_ORGANIZATION`、`SONAR_PROJECT_KEY` 时，Java 子检查才会在 `clean verify` 通过且报告核验通过后，独立运行 `./mvnw -B -Pci sonar:sonar` 并等待 Quality Gate；不在文档或日志中写入凭据。CI 的凭据与 push 事件策略由工作流传入。公网制品验证只能在发布后进行，本地 fixture 验证检查器的成功、损坏制品、404 与重试行为。

手动补偿迁移前的旧 tag 时，仅执行该 tag 自带的旧版 CI、消费者及已有签名契约；缺少必需旧入口则失败，不借用新分支代码。旧 tag 不具备新 Portal 解析器时跳过这项辅助观察，发布后的公开制品门禁仍必须通过；当前版本及自动发布不允许降级。

## 独立诊断命令

| 命令（均以 `bash scripts/engineering.sh` 开头） | 用途 |
| --- | --- |
| `docs --root <绝对仓库路径> --mode full --self-test` | 文档检查与工具自检 |
| `java` | Maven 构建及测试、覆盖率报告核验 |
| `build-model` | 所有 Reactor 模块默认场景与 `-Pmaven-central -Dgpg.skip=false` 发布场景的签名开关 |
| `contracts` | 工程准入结构、Node 内部及跨文件导出函数引用与单调时钟、Starter 清单与架构测试、BOM 兼容配对与支持等级文档一致性、Dependabot 的 Maven 忽略坐标、PMD 规则文档一致性、生产抑制理由、发布工作流、制品布局和本地 HTTP 故障场景 |
| `consumer` | 隔离发布及下游 Parent/BOM 消费者验收 |
| `signing --preheat` | 隔离缓存、一次性 GPG 密钥的签名验收 |
| `public <x.y.z>` | 验证 Maven Central 根 POM、starter-web 与规则资源制品的公开 POM 坐标和 JAR |
| `portal-state <JSON 文件>` | 解析 Portal 观察响应 |

`public` 默认总时限为 1200 秒、重试间隔为 30 秒，分别通过 `MIMIR_PUBLIC_VERIFY_TIMEOUT_SECONDS` 和 `MIMIR_PUBLIC_VERIFY_INTERVAL_SECONDS` 调整。总时限包括下载、制品校验与重试等待；显式设置 `MIMIR_PUBLIC_VERIFY_ATTEMPTS` 时额外限制尝试次数。404、408、429、5xx 和临时网络故障可重试，其他 HTTP 错误、POM 解析或坐标校验失败、JAR 目录不可读均立即失败。JAR 检查使用 `jar tf`，只验证归档目录可读，不校验全部条目内容或签名。日志包含制品 URL、HTTP 状态和累计耗时。

## 实现与产物

`contracts` 复用 Acorn 语法树，通过 `eslint-scope` 检查 `src/**/*.mjs` 中的函数声明，以及声明初始化或通过 `=` 直接赋给变量的函数表达式和箭头函数，包括 `import()` 的 options 内的代码。内部函数需要在自身定义之外有读取引用，或其赋值结果被返回、传参等使用；允许回调、闭包和导出。跨模块导出函数另由 `collectModuleExportsAndImports` 与 `deadExportedFunctions` 静态核对在 `src/**/*.mjs` 内的实际导入消费（命令行入口导出通过 `cliEntryExports` 白名单显式登记），严禁保留无消费导出。同名遮蔽、属性名、仅赋值或仅自递归不算使用；检查仍不推断赋值时序、互相递归的可达性或动态执行的代码。

除工程脚本准入、导出函数与单调时钟检查外，`contracts` 还长期强制核对四类仓库静态契约：

- **Starter 清单与架构测试**：`mimir-boot-starters/pom.xml` 中每个 Starter 模块必须在 `src/test/java` 下提供 `*ArchitectureTest.java`，并与构建和消费者清单保持一致。
- **BOM 兼容配对与支持等级文档**：核对 BOM 内部兼容家族版本配对以及 `mimir-boot-bom/README.md` 的“已验证 / 仅管理”条目清单与数量和 Reactor 实际消费完全一致。
- **PMD 规则文档一致性**：核对 `mimir-boot-code-quality/README.md` 与 `docs/design-docs/arch-code-quality-toolchain.md` 声明的主/测试规则数及 XPath 规则清单与 `main-ruleset.xml`、`test-ruleset.xml` 一致。
- **生产源码抑制理由**：扫描所有主源码 `@SuppressWarnings`，禁止广谱 `"all"`/`"PMD"` 抑制，且每条 `PMD.*` 或 `java:S*` 抑制必须附带非 Javadoc 原因注释。

文档检查、Java 检查和质量调度统一用 `src/quality/results.mjs` 的 `createRunId` 生成默认运行 ID，保留调用方传入的 ID。日历时间可以用于标识和展示，耗时和截止时间使用 `node:perf_hooks` 的 `performance.now()`。`contracts` 用 Acorn 检查 `src/**/*.mjs` 中直接包含 `Date.now()` 的数值加减，识别括号、跨行、模板插值和明确的字符串拼接，不追踪跨语句赋值或推断变量类型。

修改 Maven 依赖或插件后，用 `contracts` 核对 `.github/dependabot.yml` 中 Maven `ignore` 的精确坐标。检查读取 Reactor 源码 POM 中直接声明或管理的依赖和插件，包括 profile 中的声明，不展开上游 BOM 或解析坐标中的属性占位符。仅由上游 BOM 管理的坐标不保留精确忽略项。通配符、更新分组和其他生态的规则不参与此项校验。

- `src/docs/`：文档规则；`config/policy.json` 是 quick/full 共用的文档策略。
- `src/quality/`：统一调度、Java 有效构建模型与报告核验、结构化结果。构建清单区分成功产物与失败诊断；清理失败或构建中断不能复用旧成功记录。
- `src/release/`：发布消费者、签名、公开制品与验收 fixture；fixture 运行时写入唯一临时目录。
- `scripts/lib/`：受管运行时准备、缓存锁、Git 快照及启动失败处理。

报告与退出约定：

- **报告内容与退出码**：报告记录检查状态、命令、日志位置、源 tree/commit 和配置摘要；退出码 `0` 表示通过，`1` 表示验收失败，`2` 表示参数或工具错误（工具准备失败不会放行）。
- **报告目录生命周期**：使用 `--report <绝对 JSON 路径>` 指定完整门禁的报告位置；未显式传 `--report` 且未设置 `MIMIR_QUALITY_RUN_DIRECTORY` 时，完整门禁在系统临时目录创建报告与阶段日志目录——全部检查通过后自动清理临时目录，失败或收到 `SIGINT`/`SIGTERM` 中断时保留目录以便排障（需在通过后留存完整门禁报告与日志，请显式传 `--report` 或设置 `MIMIR_QUALITY_RUN_DIRECTORY`）。
- **发布子检查环境变量**：支持 `MIMIR_KEEP_WORKDIR=1`（仅用于保留 `consumer` 子检查的临时隔离夹具工作目录）、`MIMIR_RELEASE_LOG_DIRECTORY` 与 `MIMIR_MAVEN_SEED_REPOSITORY`。

构建清单中的每个模块须分别明确声明 PMD、CPD 的布尔型 `required`、`mainRequired` 和 `testRequired`；各工具的 `required` 必须等于其主源码与测试范围的逻辑或，只有对应范围显式 `false` 才豁免报告。主源码和测试范围分开登记，避免仅测试模块被要求提供主报告，也避免漏核验测试报告。旧清单缺少这些字段时，清理、产物登记和独立核验都会拒绝并要求重新生成，不将缺少证据解释为检查通过。

隔离发布仅保留本轮预热得到的 Maven 版本元数据，供 GPG 插件等版本范围依赖解析；不会将第三方制品加入隔离镜像，也不会开放外网。该处理遵循 [Maven 元数据规则](https://maven.apache.org/repositories/metadata.html)，本地镜像仍为临时 `file://` 仓库。
