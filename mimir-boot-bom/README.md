# Mimir Boot BOM

Mimir Boot 依赖版本统一管理（BOM - Bill of Materials），集中声明项目依赖版本，减少重复配置。BOM 提供版本来源和验证范围，不对所有坐标作运行时兼容性保证。

## 📋 概述

`mimir-boot-bom` 是 Maven BOM（Bill of Materials）模块，通过 `dependencyManagement` 统一管理项目中所有第三方依赖的版本。使用 BOM 可以：

- ✅ **统一版本管理**：所有依赖版本集中在一个地方管理
- ✅ **降低版本冲突风险**：集中声明版本，实际兼容性仍以支持等级和验证结果为准
- ✅ **简化配置**：引入依赖时无需指定版本号
- ✅ **版本基线清晰**：以 Spring Boot BOM 为基线，并显式补充或覆盖部分坐标

## 🚀 快速开始

### 1. 继承 Parent POM

推荐在项目 `pom.xml` 中继承 `mimir-boot-parent`；Parent 已导入 BOM，完成后可直接跳到第 3 步声明依赖：

```xml
<parent>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-parent</artifactId>
    <version>YOUR_RELEASE_VERSION</version> <!-- 替换为实际已发布版本 -->
</parent>
```

### 2. 独立引入 BOM（不继承 Parent 时）

若项目使用其他 Parent，在 `dependencyManagement` 中独立引入 `mimir-boot-bom`；与第 1 步二选一：

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.yggdrasil-labs</groupId>
            <artifactId>mimir-boot-bom</artifactId>
            <version>YOUR_RELEASE_VERSION</version> <!-- 替换为实际已发布版本 -->
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

### 3. 引入依赖（无需版本号）

引入依赖时，无需指定版本号，版本由 BOM 统一管理：

```xml
<dependencies>
    <!-- Spring Boot Web -->
    <dependency>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-web</artifactId>
        <!-- 版本由 BOM 管理，无需指定 -->
    </dependency>

    <!-- MyBatis-Plus -->
    <dependency>
        <groupId>com.baomidou</groupId>
        <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
        <!-- 版本由 BOM 管理，无需指定 -->
    </dependency>

    <!-- Hutool -->
    <dependency>
        <groupId>cn.hutool</groupId>
        <artifactId>hutool-all</artifactId>
        <!-- 版本由 BOM 管理，无需指定 -->
    </dependency>
</dependencies>
```

## 📦 支持等级

`mimir-boot-bom/pom.xml` 是版本与坐标的唯一事实源；本页不复制版本号。下表只枚举其
`dependencyManagement` 中显式声明的直接条目，不把导入 BOM 的传递管理项当作本 BOM 的直接条目。

- **已验证**：该坐标在本 Reactor 的模块 POM 中被直接消费，且 Java 17 的 `clean verify`
  覆盖了该消费模块。
- **仅管理**：该坐标仍由 BOM 声明，但当前 Reactor 没有对该坐标的直接消费，或没有对应运行验证。

### 已验证（23 项）

| 类别 | 坐标 | Reactor 直接消费者 |
|------|------|-------------------|
| 工具与持久化 | `cn.hutool:hutool-all` | `mimir-boot-starter-nacos` |
| 工具与持久化 | `com.alibaba.cola:cola-component-dto` | `mimir-boot-common`（optional）、`mimir-boot-starter-mybatis`（optional） |
| 工具与持久化 | `com.alibaba.fastjson2:fastjson2` | `mimir-boot-starter-mybatis` |
| 工具与持久化 | `com.baomidou:mybatis-plus-jsqlparser` | `mimir-boot-starter-mybatis` |
| 测试 | `com.google.testing.compile:compile-testing` | `mimir-boot-starter-mybatis-processor`（test） |
| 测试 | `com.google.truth:truth` | `mimir-boot-starter-mybatis-processor`（test） |
| 工具与持久化 | `com.squareup:javapoet` | `mimir-boot-starter-mybatis-processor` |
| 序列化与网络 | `com.squareup.okhttp3:okhttp-jvm` | `mimir-boot-starter-feign`（optional）、`mimir-boot-starter-tracing`（test） |
| 测试 | `com.tngtech.archunit:archunit` | `mimir-boot-common`（test）、各 Starter（test）与 `mimir-boot-starter-test`（optional） |
| 日志 | `net.logstash.logback:logstash-logback-encoder` | `mimir-boot-starter-log`（optional） |
| RPC | `org.apache.dubbo:dubbo-spring-boot-starter` | `mimir-boot-starter-dubbo` |
| 编译 | `org.projectlombok:lombok` | `mimir-boot-common`、多个 Starter（provided/optional） |
| 日志 | `org.slf4j:slf4j-api` | `mimir-boot-common`（optional）、`mimir-boot-starter-test`、RPC 与 Tracing Starter |
| 日志 | `org.slf4j:jcl-over-slf4j` | `mimir-boot-starter-log` |
| 日志 | `org.slf4j:jul-to-slf4j` | `mimir-boot-starter-log` |
| 日志 | `org.slf4j:log4j-over-slf4j` | `mimir-boot-starter-log` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-common` | 多个 Starter |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-log` | `mimir-boot-starter-tracing`（optional） |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-exception` | `mimir-boot-starter-web` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-web` | `mimir-boot-starter-feign`（test）、`mimir-boot-starter-tracing`（optional） |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-rpc-core` | `mimir-boot-starter-dubbo`、`mimir-boot-starter-feign`、`mimir-boot-starter-tracing`（optional） |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-tracing` | `mimir-boot-starter-dubbo`（test） |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-test` | 所有具测试的 Starter（test） |

### 仅管理（40 项）

| 类别 | 坐标 |
|------|------|
| 导入 BOM | `com.squareup.okhttp3:okhttp-bom` |
| 导入 BOM | `org.springframework.boot:spring-boot-dependencies` |
| 导入 BOM | `org.springframework.cloud:spring-cloud-dependencies` |
| 导入 BOM | `com.alibaba.cloud:spring-cloud-alibaba-dependencies` |
| 导入 BOM | `com.baomidou:mybatis-plus-bom` |
| RPC | `org.apache.dubbo:dubbo` |
| 工具与持久化 | `org.mapstruct:mapstruct` |
| 工具与持久化 | `org.mapstruct:mapstruct-processor` |
| 编译 | `org.projectlombok:lombok-mapstruct-binding` |
| 安全 | `io.jsonwebtoken:jjwt-api` |
| 安全 | `io.jsonwebtoken:jjwt-impl` |
| 安全 | `io.jsonwebtoken:jjwt-jackson` |
| 文档 | `org.springdoc:springdoc-openapi-starter-webmvc-ui` |
| 文档 | `com.github.xiaoymin:knife4j-openapi3-jakarta-spring-boot-starter` |
| 缓存与消息 | `org.redisson:redisson-spring-boot-starter` |
| 缓存与消息 | `org.redisson:redisson-spring-data-33` |
| 缓存与消息 | `org.apache.rocketmq:rocketmq-spring-boot-starter` |
| 缓存与消息 | `com.alicp.jetcache:jetcache-starter-redis` |
| 任务与搜索 | `com.xuxueli:xxl-job-core` |
| 工具 | `org.apache.commons:commons-lang3` |
| 工具 | `org.apache.commons:commons-collections4` |
| 工具 | `com.google.guava:guava` |
| 序列化与网络 | `com.esotericsoftware:kryo` |
| 序列化与网络 | `com.google.protobuf:protobuf-java` |
| 序列化与网络 | `com.squareup.okhttp3:okhttp` |
| 序列化与网络 | `com.squareup.retrofit2:retrofit` |
| 文件与协调 | `org.apache.poi:poi` |
| 文件与协调 | `org.apache.poi:poi-ooxml` |
| 文件与协调 | `com.itextpdf:itext-core` |
| 文件与协调 | `org.apache.curator:curator-framework` |
| 文件与协调 | `org.apache.curator:curator-recipes` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-nacos` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-mybatis` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-mybatis-processor` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-dubbo` |
| Mimir 模块 | `io.github.yggdrasil-labs:mimir-boot-starter-feign` |
| 测试 | `org.testcontainers:testcontainers` |
| 测试 | `org.testcontainers:junit-jupiter` |
| 测试 | `org.testcontainers:mysql` |
| 测试 | `org.testcontainers:postgresql` |

> 重新判定支持等级时，需以所有显式 `dependencyManagement` 条目与实际模块 POM 的直接依赖
> 做集合比对；完整 Java 17 `clean verify` 仅证明已消费模块的当前验证覆盖，不把未被直接消费的
> 托管条目提升为“已验证”。

### 当前兼容性边界

下列坐标（或同族配套声明）需注意 Maven 解析边界，不能仅依据 BOM 声明推断为已覆盖全部运行时组合：

- `com.itextpdf:itext-core` 是聚合 POM。使用 8.0.x 时，在应用的 `dependencies` 中声明该坐标和 `<type>pom</type>` 即可继承版本。原先省略类型的声明需补上类型，否则 Maven 会按 JAR 查找，无法匹配本 BOM 的托管条目。
- OkHttp 5 在 Maven/JVM 项目中，`com.squareup.okhttp3:okhttp`（仅管理）不直接提供 `okhttp3` 类；需要 Java API 的消费者应声明 `com.squareup.okhttp3:okhttp-jvm`（版本由本 BOM 管理），原有 `okhttp` 依赖声明须由消费者改为 `okhttp-jvm`，BOM 不会自动替换坐标。本 BOM 已在 `spring-boot-dependencies` 之前导入 `com.squareup.okhttp3:okhttp-bom`，使 `logging-interceptor`、`mockwebserver` 等同族模块与 `okhttp-jvm` 保持同版本，避免回落到 Spring Boot BOM 的 4.x 造成跨主版本分裂。
- `org.apache.curator:curator-recipes` 与 `org.apache.curator:curator-framework` 共用 `curator.version` 成套管理；`org.slf4j:slf4j-api` 与三个 SLF4J 桥接器（`jcl-over-slf4j`、`jul-to-slf4j`、`log4j-over-slf4j`）共用 `slf4j.version` 统一管理，防止门面与桥接器版本错位。

接入方使用“仅管理”坐标或新增组合前，应先完成独立的消费者编译或运行验证。

### Redisson 与 Boot 兼容边界

Redisson Starter 3.52.0 默认引入面向 Spring Data Redis 3.5 的 `redisson-spring-data-35`，与当前 Boot 3.3.13 管理的 Spring Data Redis 3.3.13 不匹配。本 BOM 在 Starter 的托管条目中排除 `-35`，并管理同版本的 `redisson-spring-data-33`；Redisson 核心版本仍为 3.52.0。

`dependencyManagement` 只能管理版本和排除规则，不能自动添加依赖。继承 Parent 或导入 BOM 的应用必须同时声明以下两项；原来只声明 Starter 的应用升级时须补上 `-33`，否则会缺少 Spring Data 适配器。

```xml
<dependencies>
    <dependency>
        <groupId>org.redisson</groupId>
        <artifactId>redisson-spring-boot-starter</artifactId>
    </dependency>
    <dependency>
        <groupId>org.redisson</groupId>
        <artifactId>redisson-spring-data-33</artifactId>
    </dependency>
</dependencies>
```

这遵循 [Redisson 官方适配器替换方式](https://redisson.pro/docs/integration-with-spring/#spring-boot-starter)。显式覆盖版本或引入其他 Spring Data 适配器的消费者须自行校验，避免多个适配器同时进入类路径；后续升级 Boot 或 Redisson 基线时须重新核对上游默认适配器与实际依赖树。

### Springdoc 与 Boot 兼容边界

本 BOM 将 `springdoc-openapi-starter-webmvc-ui` 默认版本从 2.9.1 调整为 2.6.0，以匹配 Spring Boot 3.3.13 / Spring Framework 6.1.21。[官方兼容矩阵](https://springdoc.org/v2/faq.html#what-is-the-compatibility-matrix-of-springdoc-openapi-with-spring-boot) 将 Boot 3.3.x 对应到 Springdoc 2.6.x；2.9.1 的 Swagger 资源解析器依赖当前基线不存在的 `LiteWebJarsResourceResolver`。

依赖声明未指定版本的消费者将使用 2.6.0；使用 2.9.1 特有 API 或行为的应用需重新编译并验证迁移。显式固定 2.9.1 的消费者需自行调整依赖声明，BOM 不会替换显式版本；不要单独覆盖 Spring MVC 到 6.2 规避缺类。

本地隔离消费者通过生成的发布 BOM，覆盖直接引入 Spring Boot Web 和与 Mimir Web Starter 联用两种方式，验证真实服务器启动、业务接口、`/v3/api-docs`、Swagger UI 配置及页面、JS/CSS 资源。该结果不覆盖目标应用自定义安全配置、代理、分组文档或其他接入方式，也不代表 CI、版本发布或发布后的消费者验证。验收证据见[实施计划](../docs/archive/v2.3.0/springdoc-boot-alignment/plan.md)。

### Elasticsearch 与 Boot 兼容边界

`elasticsearch-java` 不再由本 BOM 单独覆盖版本，而是由导入的 Spring Boot 3.3.13 BOM 管理为 8.13.4，与 Spring Data Elasticsearch 5.3.13 保持兼容。此前覆盖的 9.5.5 会使 Spring Data 范围查询转换抛出 `NoSuchMethodError`，因此移除该覆盖及 `elasticsearch.version` 属性。

消费者无需在依赖声明中填写版本；已显式固定 9.x 的应用仍需自行调整并验证。移除覆盖不修改 Elasticsearch 服务端版本，也不代表真实服务端或全部查询场景已验收。

### MongoDB 驱动兼容边界

本 BOM 不再提供 `mongodb.version` 属性或 `mongodb-driver-sync` 的单项固定版本；MongoDB 驱动族由 Spring Boot 3.3.13 BOM 管理为 5.0.1。此前的 4.11.5→5.0.1 升级可能涉及旧 API 或 ABI 不兼容，消费者应重新编译，并检查上游破坏性变更后再升级。

本次迁移以一次性本地消费者验收覆盖 BOM、Parent 和 Spring Data 三种接入方式的依赖解析、同步客户端初始化，以及 Spring Data 对 `_id`/`name` 的离线映射。验收不连接真实 MongoDB 服务端，不覆盖 CRUD，也不代表线上发布或发布后消费者已验证。若消费者显式覆盖版本，应让整个 MongoDB 驱动族使用一致版本，并由消费者自行验证；不要只覆盖 `mongodb-driver-sync`。

### 配套组件按需接入

BOM 只管理以下三个配套坐标的版本，不会把它们加入任何消费者的依赖；未声明时依赖树中不会出现。

| 坐标 | 用途 | 版本来源 | 许可证 |
|------|------|----------|--------|
| `org.projectlombok:lombok-mapstruct-binding` | 让 Lombok 生成的访问器先于 MapStruct 映射实现生成 | `lombok-mapstruct-binding.version` | MIT |
| `org.apache.poi:poi-ooxml` | 读写 `.xlsx` 等 OOXML 文档 | 与基础 `poi` 共用 `poi.version` | Apache-2.0 |
| `com.alibaba.cola:cola-component-dto` | COLA DTO（如 `PageResponse`），只托管 DTO 坐标，不导入 COLA 全量 BOM | `cola-component-dto.version` | LGPL-2.1 |

`poi-ooxml` 的传递依赖（`log4j-api`、`commons-io`、`commons-compress`、`xmlbeans`）中，已被导入的 Spring Boot BOM 管理的坐标会采用 Boot 基线版本，本 BOM 不额外覆盖；接入方应以自身 `mvn dependency:tree` 的有效版本为准。新增版本管理也可能改变原先经传递依赖获得同坐标的有效版本，升级后请核对依赖树。

两种接入方式的组件声明相同，差异如下：

| 方面 | 继承 `mimir-boot-parent` | 只 `import` `mimir-boot-bom` |
|------|--------------------------|------------------------------|
| 受管版本 | 生效 | 生效 |
| 编译器 release、注解处理配置 | 由 Parent 提供 | 不继承，需自行配置 `maven-compiler-plugin` |
| JDK 23 及以上的注解处理 | Parent 已显式开启 | 需自行开启（见下文） |
| 覆盖受管版本 | 在自身 `dependencyManagement` 显式声明同坐标 | 同左；BOM 内同名属性不保证能被 import 方覆盖 |

覆盖版本时请在自身 `dependencyManagement` 声明同一坐标及版本，或在 `dependencies` 中直接写版本（遵循 Maven 原生优先级）；覆盖后的兼容性由覆盖方负责。

#### `.xlsx` 读写

```xml
<dependency>
    <groupId>org.apache.poi</groupId>
    <artifactId>poi-ooxml</artifactId>
</dependency>
```

#### Lombok + MapStruct 处理器配套

处理器以 `provided` 范围进入 classpath，由编译器自动发现；无需配置 `annotationProcessorPaths`。

```xml
<dependencies>
    <dependency>
        <groupId>org.projectlombok</groupId>
        <artifactId>lombok</artifactId>
        <scope>provided</scope>
    </dependency>
    <dependency>
        <groupId>org.mapstruct</groupId>
        <artifactId>mapstruct</artifactId>
    </dependency>
    <dependency>
        <groupId>org.mapstruct</groupId>
        <artifactId>mapstruct-processor</artifactId>
        <scope>provided</scope>
    </dependency>
    <dependency>
        <groupId>org.projectlombok</groupId>
        <artifactId>lombok-mapstruct-binding</artifactId>
        <scope>provided</scope>
    </dependency>
</dependencies>
```

只 `import` BOM、不继承 Parent 的项目：JDK 23 起 javac 在未显式指定 `-proc` 时默认不再执行 classpath 上发现的注解处理器，Lombok 与 MapStruct 会静默不生成代码，直到引用生成内容时才以编译错误暴露。BOM 只管理版本，不会替你开启处理。推荐按构建 JDK 激活 profile，而不是无条件设置（JDK 17 的 javac 不识别 `-proc:full`）：

```xml
<profiles>
    <profile>
        <id>annotation-processing-full</id>
        <activation>
            <jdk>[23,)</jdk>
        </activation>
        <properties>
            <maven.compiler.proc>full</maven.compiler.proc>
        </properties>
    </profile>
</profiles>
```

- `maven.compiler.proc=full` 需要 `maven-compiler-plugin` 的 `proc` 参数接受 `full`；已核对 3.13.0～3.16.0 支持，更早版本未核实，旧插件可改为在 `compilerArgs` 中传 `-proc:full`。
- `<jdk>` 激活依据是运行 Maven 的 JVM。通过 Toolchains 或 `fork`/`executable` 使用其他 javac 时，请按实际 javac 版本直接配置 `compilerArgs` 或 `maven.compiler.proc`，不要依赖该 profile。

#### COLA DTO

```xml
<dependency>
    <groupId>com.alibaba.cola</groupId>
    <artifactId>cola-component-dto</artifactId>
</dependency>
```

`mimir-boot-common` 以 optional 方式依赖该坐标，只声明 Common 不会传递获得 COLA；使用 Common 的 COLA 转换工具时需自行声明上述依赖。

## 🔧 配置说明

### 版本继承

BOM 通过 `dependencyManagement` 管理版本，子项目继承父 POM 时自动生效：

```xml
<parent>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-parent</artifactId>
    <version>YOUR_RELEASE_VERSION</version> <!-- 替换为实际已发布版本 -->
</parent>

<!-- Parent POM 已自动引入 BOM，无需额外配置 -->
```

### 版本覆盖（不推荐）

如果需要覆盖某个依赖的版本，可以在项目的 `pom.xml` 中显式指定：

```xml
<dependencyManagement>
    <dependencies>
        <!-- 覆盖 Hutool 版本（不推荐） -->
        <dependency>
            <groupId>cn.hutool</groupId>
            <artifactId>hutool-all</artifactId>
            <version>YOUR_VERSION</version>
        </dependency>
    </dependencies>
</dependencyManagement>
```

**注意**：覆盖版本可能导致依赖冲突，建议使用 BOM 管理的版本。

## 💡 最佳实践

### 1. 统一使用 BOM 管理版本

✅ **推荐**：通过 BOM 管理所有依赖版本

```xml
<dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.yggdrasil-labs</groupId>
            <artifactId>mimir-boot-bom</artifactId>
            <version>YOUR_RELEASE_VERSION</version> <!-- 替换为实际已发布版本 -->
            <type>pom</type>
            <scope>import</scope>
        </dependency>
    </dependencies>
</dependencyManagement>
```

❌ **不推荐**：在依赖中显式指定版本

```xml
<dependency>
    <groupId>cn.hutool</groupId>
    <artifactId>hutool-all</artifactId>
    <version>YOUR_VERSION</version>  <!-- 不推荐：版本应由 BOM 管理 -->
</dependency>
```

### 2. 继承 Parent POM

继承 `mimir-boot-parent` 后，BOM 会自动引入，无需手动配置：

```xml
<parent>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-parent</artifactId>
    <version>YOUR_RELEASE_VERSION</version> <!-- 替换为实际已发布版本 -->
</parent>
```

### 3. 查看依赖版本

使用 Maven 命令查看依赖版本：

```bash
# 查看依赖树
mvn dependency:tree

# 查看依赖版本信息
mvn dependency:resolve

# 查看可更新的依赖
mvn versions:display-dependency-updates
```

## 📚 相关文档

- [Mimir Boot Parent](../mimir-boot-parent/README.md) - 父 POM 说明
- [Mimir Boot Common](../mimir-boot-common/README.md) - 公共组件说明
- [项目根目录 README](../README.md) - 项目总体说明
- [发布规程](../docs/engineering/release.md)

## 🔍 查看完整依赖列表

查看 `pom.xml` 文件获取完整的依赖版本列表：

```bash
cat mimir-boot-bom/pom.xml
```

或访问 [mimir-boot-bom/pom.xml](../mimir-boot-bom/pom.xml) 查看源码。

## 📝 版本更新

BOM 的版本与 Mimir Boot 主版本保持一致。当需要更新依赖版本时：

1. 修改 `mimir-boot-bom/pom.xml` 中的版本属性
2. 运行测试确保依赖兼容性
3. 发布新版本

## 🤝 贡献

欢迎提交 Issue 和 Pull Request 来改进 BOM 的依赖管理！

## 📄 许可证

本项目采用 [Apache License 2.0](../LICENSE) 许可证。
