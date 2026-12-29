# 新增 Starter

适用于新增独立、可复用的能力模块。先依据[模块边界](../design-docs/arch-module-dependencies.md)判断是否值得独立；已有 Starter 能自然承载时，按[开发指南](./development.md)扩展现有模块。

## 开始前

在计划中明确能力边界、预期消费者、依赖、默认行为和最小接入例子。选择运行时 Starter 或编译期处理器：两者注册方式与验证方法不同，不能直接复制同一套自动配置。

```mermaid
flowchart TD
    A[定义能力与消费方式] --> B{需要独立模块?}
    B -->|否| C[扩展现有模块]
    B -->|是| D[创建模块并注册聚合和 BOM]
    D --> E{能力类型}
    E -->|运行时| F[实现条件装配与配置绑定]
    E -->|编译期| G[注册处理器并验证生成代码]
    F --> H[补模块测试、消费者例子与 README]
    G --> H
    H --> I[定向验证后完成仓库级验收]
```

## 实施步骤

1. 创建 `mimir-boot-starters/mimir-boot-starter-<name>/`。以同类型现有模块为参考，检查 POM 的 Parent、版本来源、依赖作用域与发布配置；不要复制无关依赖：
   - `<parent>` 必须指向 `../../mimir-boot-parent/pom.xml`（保证相对路径 realpath 与 Reactor Parent 源码 POM 一致）。
   - 保留与其他子模块一致的 `flatten-maven-plugin` 精简发布 POM 配置（`<configuration combine.self="override">`），且**严禁**在子模块覆盖设置 `<maven.deploy.skip>false</maven.deploy.skip>`。
   - 若新增的是编译期注解处理器模块，须在自身 `maven-compiler-plugin` 配置 `<proc>none</proc>`，避免自举编译阶段提前触发自身处理器。
2. 在 Starter 聚合 POM 添加模块，在 BOM 注册制品版本。确认消费者能通过 BOM 获得版本，无需手写项目内部版本号。若新模块直接消费了 BOM 托管坐标，或新模块自身进入 BOM 被其他模块消费，必须同步更新 [BOM 支持等级表](../../mimir-boot-bom/README.md#-支持等级)（由 `bash scripts/engineering.sh contracts` 强制核对条目与计数）。
3. 按下表实现并注册能力。公共配置写清前缀、默认值、启用条件和错误行为。
4. 增加模块测试和一个真实使用该能力的最小消费者。测试内容按能力选择，不以仅能解析依赖作为功能成功。
5. 编写模块 README，包含依赖坐标、启用方式、配置、示例、限制与兼容性；同步更新 [根 README](../../README.md)、[ARCHITECTURE.md](../../ARCHITECTURE.md) 与[模块边界](../design-docs/arch-module-dependencies.md)中的能力导航与依赖图。
6. 按“验证与完成条件”验收，并在计划中说明影响与结果。

新 Java Starter 须在自己的 POM 设置 `pmd.failOnViolation=true`、`cpd.failOnViolation=true`、`pmd.skipPmdError=false`，不能只放在聚合 POM。在 `src/test/java` 下必须提供以 `*ArchitectureTest.java` 结尾的架构测试文件（文件名后缀由 `contracts` 静态校验），并以 `test` 范围声明 `mimir-boot-starter-test`（纯注解处理器模块可仅声明所需编译测试依赖）与 BOM 托管的 `com.tngtech.archunit:archunit`：使用 `MimirArchClasses.importDirectory(Path.of("target/classes"))` 只导入本模块生产类，允许关系以[模块边界](../design-docs/arch-module-dependencies.md)为准。starter-test 的 ArchUnit 为 optional，不会自动传递给新模块。

新 Starter 分包须遵守以下约束：

- 避免将顶层 `*AutoConfiguration` 与被下层组件引用的 `*Properties` 混放同一 `config` 包，防止形成 `config ↔ feature` 包循环（参见 [TD-051](../active/tech-debt-tracker.md#td-051-既有公开类型包循环)）。推荐将 `*Properties` 独立至 `properties` 包（`config` 只放装配入口），或按子能力域分包（package-by-feature）使装配与实现留在同包内。
- 禁止与已有发布模块共用 Java 包名（Split Package），并避免与模块根包同名的叠词子包（例如 `tracing.tracing`）。

`<name>` 是创建模块时替换的名称占位符，不是可直接执行的命令。

| 能力类型 | 注册点 | 验证重点 |
|---|---|---|
| 运行时 Starter | 自动配置类与 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` | 满足条件时生效；适用的禁用、依赖缺失、用户覆盖行为正确 |
| 编译期处理器 | 处理器实现与 `META-INF/services/javax.annotation.processing.Processor` | 消费者编译能发现处理器；生成代码可编译；错误输入给出明确诊断 |

## 必须核对的位置

| 位置 | 要确认的结果 |
|---|---|
| [Starter 聚合 POM](../../mimir-boot-starters/pom.xml) | 新模块进入 Reactor（`fixture-consumer.mjs` 会据此动态纳入隔离消费验证） |
| [BOM](../../mimir-boot-bom/pom.xml) 与 [BOM README](../../mimir-boot-bom/README.md) | 消费者能够解析新坐标及版本；支持等级表条目与计数通过 `contracts` 校验 |
| 新模块 POM、源码与资源 | 职责、Parent 相对路径、`flatten` 配置、依赖、注册与发布模型符合仓库约定 |
| 新模块测试 | 正常路径、关键边界、适用兼容行为及必备的 `*ArchitectureTest.java` 可验证 |
| 新模块 README 与全局导航 | 接入例子可用，根 README、`ARCHITECTURE.md` 与 `arch-module-dependencies.md` 同步更新 |
| 消费者验收 | 真正使用新能力，验证制品中的类、资源或处理器，而非只通过聚合构建；若扩展 `tools/` 通用断言，须满足[工具准入约束](../../tools/engineering/README.md#保留范围)且不将一次性验收脚本放入 `tools/` |

现有模块可参考[日志 Starter](../../mimir-boot-starters/mimir-boot-starter-log/README.md)与[MyBatis Processor](../../mimir-boot-starters/mimir-boot-starter-mybatis-processor/README.md)。测试依赖外部服务时使用受控 fixture，不需要真实生产凭据。

### 最小消费者如何验证

准备独立消费者 POM，引用本次已构建并可解析的候选制品版本，加入触发新能力的最小代码。不要让消费者引用旧发布版后将其结果记成本次验证。

运行时 Starter 应启动最小上下文并断言预期 Bean 或行为；编译期处理器应提供带目标注解的源码，断言生成源码和对应 class 均存在且编译成功。现有处理器的依赖与实体示例见[快速开始](../../mimir-boot-starters/mimir-boot-starter-mybatis-processor/README.md#快速开始)，例如应生成并编译示例中的 UserMapper、UserService 和 UserServiceImpl。

将环境变量 `consumer_pom` 设置为已准备的消费者 POM 绝对路径，再从本仓库根目录执行：

```bash
: "${consumer_pom:?请先设置消费者 pom.xml 的绝对路径}"
./mvnw -f "$consumer_pom" clean verify
```

记录消费者 POM、示例源码、候选版本、命令结果及断言产物。仅增加依赖、未触发能力的消费者不能证明功能有效。

## 验证与完成条件

开发中先做新模块与消费者的定向验证，再进行仓库完整验收。完整入口与 CI 条件见[测试与质量](./testing.md)；full 已包含文档、消费者、签名和 Java 检查，无需固定串行运行所有子入口。

新增模块时必须确认现有消费者验收是否实际覆盖新能力；若只验证原模块，应补相应消费场景，不能用旧 fixture 的通过替代新能力证据。

交付时确认：

- 聚合、BOM、能力注册、制品内容和 README 均已同步。
- 定向测试与最小消费者证明了功能和适用边界。
- 本地 full 或适用 CI 的完整验收已通过；尚未执行时明确记录待验收。
- 计划中记录新增模块位置、公共配置/接口、兼容性影响和验证结果。

## 遇到问题

| 情况 | 处理 |
|---|---|
| 新模块与已有能力高度重叠 | 回到模块划分，优先扩展现有模块 |
| 自动配置未生效 | 检查 imports、条件、作用域与属性绑定 |
| 处理器未执行或生成代码失败 | 检查服务注册、消费方编译配置与生成源码 |
| Reactor/BOM/制品缺失 | 检查聚合、坐标、发布 POM 和注册资源 |
| 跨模块依赖违反约束 | 先调整设计或完成必要 RFC，再继续实现 |

## 事实来源

长期约束见[模块边界](../design-docs/arch-module-dependencies.md)；编译期注册参考[现有处理器资源](../../mimir-boot-starters/mimir-boot-starter-mybatis-processor/src/main/resources/META-INF/services/javax.annotation.processing.Processor)。消费者与发布验收实现入口见[工程工具](../../tools/engineering/README.md)。
