# 模块划分与依赖设计

本文档维护本仓库的模块职责、依赖方向与能力落位设计。全局结构见 [ARCHITECTURE.md](../../ARCHITECTURE.md)，工程取舍遵循[核心信条](../standards/core-beliefs.md)。

## 1. 顶层边界

仓库 Maven Reactor 共 17 个模块：除下文 4 个基础设施/公共模块与 11 个功能 Starter 外，还包含根聚合 `mimir-boot` 与 Starter 聚合器 `mimir-boot-starters`，两者仅承担 Reactor 模块聚合职责，不承载运行时代码，也不作为子模块 `<parent>` 传递业务配置。

### `mimir-boot-parent`

- 负责构建插件、profile、质量门禁、发布辅助配置
- 不承载运行时 Java 代码

### `mimir-boot-bom`

- 负责统一依赖版本
- 不承载构建逻辑和运行时逻辑

### `mimir-boot-common`

- 负责稳定、可共享、规范性的基础抽象
- 不应演化为无边界工具包

### `mimir-boot-code-quality`

- 以根 POM 为父，提供 PMD 规则及带独立坐标的 Maven 插件描述符，不包含 Java 类或项目依赖
- Parent 通过构建插件引用它，并为其提供配对的官方插件实现依赖；不进入 BOM 或业务运行时类路径
- 输出位于 `target/mimir-quality/`，规则、执行与版本配对见[质量工具链设计](./arch-code-quality-toolchain.md)

### `mimir-boot-starters/*`

- 每个 starter 承担一个清晰能力域
- 运行时 Starter 通过自动装配暴露能力；编译期 Starter（如 MyBatis Processor）通过注解处理器生成代码
- 提供独立 README 说明接入方式与配置

## 2. 推荐依赖关系

允许的典型依赖：

- 大多数运行时 Starter -> `mimir-boot-common`
- 独立例外模块（**不依赖 `mimir-boot-common`**，由各自 `*ArchitectureTest` 强制守护）：
  - `mimir-boot-starter-tracing`：仅以 `optional` 方式适配 `starter-web`、`starter-log`、`starter-rpc-core`（`test` 范围使用 `starter-test`），避免将公共模型或协议栈强加给只用追踪的消费者
  - `mimir-boot-starter-mybatis-processor`：纯编译期注解处理器，不依赖仓内运行时模块
- Starter -> 第三方库（经 BOM 统一管理版本）
- 接入方项目 -> `mimir-boot-parent` + `mimir-boot-bom` + 若干按需组合的 Starter

禁止的关系（由 Maven Reactor 与模块 `*ArchitectureTest` 门禁强制阻断）：

- `common` -> 任何 Starter 或 `org.springframework..`（由 `CommonArchitectureTest` 强制禁止）
- Starter 之间未经评审的横向耦合或循环依赖
- `bom`、`parent` 或 `code-quality` 承担运行时 Java 代码或业务抽象

## 3. 新能力如何落位

### 放进 `common`

只有当它满足下面至少两个条件时才考虑：

- 多个 starter 或接入方都会使用
- 语义稳定、生命周期长
- 与业务域无关，属于基础规范

示例：

- 错误码约定
- 响应模型
- 分页请求与分页结果

不建议放入：

- 与具体 Spring 运行时强相关的自动装配逻辑
- 只服务于某一个 starter 的内部实现细节

### 放进现有 starter

当能力是现有模块的自然延伸时，优先扩展已有 starter。

示例：

- `starter-web` 下的 Web 层响应增强
- `starter-log` 下的访问日志能力
- `starter-rpc-core` 下的统一上下文与 Hook 抽象

### 新建 starter

当能力满足以下条件时才考虑新建：

- 能力域独立
- 依赖集独立
- 配置项独立
- 接入方可能按需选装

新建后至少同步：

- 聚合模块注册
- BOM 版本声明
- 模块 README
- [新增 Starter 规程](../engineering/new-starter.md)要求的验证与能力索引

## 4. 领域归属

| 领域 | 代码位置 | 核心职责 |
|---|---|---|
| 依赖管理 | `mimir-boot-bom/` | 统一版本矩阵和上游 BOM 对齐。 |
| 构建基座 | `mimir-boot-parent/` | 插件版本、profile、质量门禁与发布配置。 |
| 代码质量 | `mimir-boot-code-quality/` | PMD 规则集与独立 Maven 插件描述符，无运行时 Java 类。 |
| 公共模型 | `mimir-boot-common/` | 异常、响应、分页、枚举等稳定基础约定。 |
| 日志与访问日志 | `mimir-boot-starters/mimir-boot-starter-log/` | 脱敏、TraceId 和访问日志。 |
| 链路追踪 | `mimir-boot-starters/mimir-boot-starter-tracing/` | Micrometer Observation、OpenTelemetry 追踪与 OTLP 导出，可选适配 Web、Log 和 RPC Core。 |
| 异常与 Web 增强 | `mimir-boot-starters/mimir-boot-starter-exception/`、`mimir-boot-starters/mimir-boot-starter-web/` | 统一响应、全局异常、CORS 与 Trace。 |
| 持久层 | `mimir-boot-starters/mimir-boot-starter-mybatis/`、`mimir-boot-starters/mimir-boot-starter-mybatis-processor/` | 分页、审计、字段加密和编译期生成。 |
| 配置安全 | `mimir-boot-starters/mimir-boot-starter-nacos/` | Nacos `ENC()` 配置加解密。 |
| RPC 治理 | `mimir-boot-starters/mimir-boot-starter-rpc-core/`、`mimir-boot-starters/mimir-boot-starter-dubbo/`、`mimir-boot-starters/mimir-boot-starter-feign/` | RPC 通用抽象与协议适配。 |
| 测试支持 | `mimir-boot-starters/mimir-boot-starter-test/` | 测试基类和辅助工具。 |

Starter 可依赖 `common`，但不得形成循环依赖；Web 统一响应依赖异常治理，Dubbo/Feign 适配依赖 `rpc-core`。新增领域必须先通过新增 Starter 规程。

## 5. 文档边界

本页维护模块之间的设计关系；模块接入细节由各自 README 维护，开发与验收步骤见[工程指南](../engineering/development.md)。完整的文档归属与维护要求见[文档治理规范](../standards/documentation-governance.md)。

## 6. 发布与版本边界

涉及 `parent`、`bom`、`revision`、flatten、GPG、Maven Central 的内容，属于仓库级工程边界，而不是某个 starter 自己的局部实现。

因此：

- 不要把发布规则散落写进各 starter README
- 不要让某个 starter 私自改变全局发布语义
- 发布设计、[可靠性要求](../standards/reliability.md)与[发布步骤](../engineering/release.md)分别维护，模块 README 只引用相关入口

## 7. 变更边界判断

下面这些改动通常不应直接做：

- 把临时功能塞进 `common`
- 在 starter 中引入与能力域无关的大依赖
- 修改默认配置语义却不更新对应 README 和工程文档
- 通过复制粘贴新建一个高度重叠的 starter

## 8. 审查问题清单

发起跨模块变更前，先回答：

- 这个能力最自然属于哪个模块？
- 是否会让某个模块承担双重职责？
- 是否引入新的公共 API、配置或行为默认值？
- 是否需要同步更新文档索引、工程规程和计划记录？
