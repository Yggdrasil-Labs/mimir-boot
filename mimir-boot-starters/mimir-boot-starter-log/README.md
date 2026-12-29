# Mimir Boot Starter Log

基于 Logback 的企业级日志启动器，提供统一的日志配置和最佳实践。

## 用途

提供开箱即用的日志解决方案：

- ✅ 控制台彩色输出（开发环境）
- ✅ 文件输出，自动滚动和压缩
- ✅ 错误日志单独文件存储
- ✅ 支持多环境配置（dev/test/prod）
- ✅ 异步写入，提升性能
- ✅ **敏感信息脱敏**：按配置启用密码、账号、身份证号等预置规则或自定义规则 ✨
- ✅ **TraceId & SpanId 格式支持**：输出 MDC 中的值，可与 [Tracing Starter](../mimir-boot-starter-tracing/README.md) 或 Micrometer Tracing 集成 🔍
- ✅ **访问日志**（access.log）：记录每个请求的 IP、URI、耗时、状态等信息，慢接口自动 WARN 📊

## 快速开始

### 引入依赖

```xml
<dependency>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-starter-log</artifactId>
</dependency>
```

已继承 `mimir-boot-parent` 或导入 `mimir-boot-bom` 时无需指定 `<version>`；单独引入时请补充实际发布版本号。

默认无需排除依赖，直接引入即可使用；如果项目已使用 Log4j2 等其他日志实现，请按下方冲突处理说明迁移。

### 使用示例

#### 方式1：传统方式

```java
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
public class HelloController {
    private static final Logger log = LoggerFactory.getLogger(HelloController.class);
    
    @GetMapping("/hello")
    public String hello() {
        log.info("Hello World");
        return "Hello World";
    }
}
```

#### 方式2：使用 Lombok（推荐）

```java
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
public class HelloController {
    
    @GetMapping("/hello")
    public String hello() {
        log.info("Hello World");  // log 对象由 Lombok 自动生成
        return "Hello World";
    }
}
```

**提示**：项目需要引入 Lombok 依赖：

```xml
<dependency>
    <groupId>org.projectlombok</groupId>
    <artifactId>lombok</artifactId>
    <optional>true</optional>
</dependency>
```

#### 方式3：接入链路追踪输出 TraceId / SpanId（推荐）

**标准方式：引入 [Mimir Boot Tracing Starter](../mimir-boot-starter-tracing/README.md)**（推荐，统一接管 MVC、Feign/Dubbo 与 `TracingTasks` 的 W3C `traceId`/`spanId` 并自动同步至 MDC）：

```xml
<dependency>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-starter-tracing</artifactId>
</dependency>
```

```yaml
mimir:
  boot:
    tracing:
      enabled: true
```

若应用未启用 Mimir 标准追踪、而是自行管理 Micrometer Tracing，也可直接引入 `io.micrometer:micrometer-tracing-bridge-otel` 或 `io.micrometer:micrometer-tracing-bridge-brave` 配合输出；本 Starter 仅负责从 MDC 读取 `%X{traceId}` 和 `%X{spanId}`。

**使用方式**：

```java
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
public class TraceController {

    @GetMapping("/api/user/{id}")
    public String getUser(@PathVariable String id) {
        // 启用链路追踪后，TraceId 和 SpanId 会自动同步到 MDC
        log.info("查询用户: id={}", id);

        processRequest();

        log.info("请求处理完成");
        return "success";
    }

    private void processRequest() {
        log.debug("处理业务逻辑");
    }
}
```

**日志输出示例**：

```
2024-01-01 10:00:00.123 [http-nio-8080-exec-1] INFO  [a1b2c3d4e5f6] [c7d8e9f0] com.example.TraceController - 查询用户: id=123
                                                               ^^^^^^^^^^^^^^ ^^^^^^^^^^^^^^
                                                                TraceId        SpanId
```

在已配置链路追踪且请求上下文存在时，日志会包含相同的 TraceId，方便追踪整个请求链路；本 Starter 只负责从 MDC 输出这些值。

#### Lombok 日志注解说明

Lombok 提供了多种日志注解：

| 注解 | 生成的 Logger 类型 | 说明 |
|------|-------------------|------|
| `@Slf4j` | `org.slf4j.Logger` | **推荐**，SLF4J |
| `@Log4j` | `org.apache.log4j.Logger` | Log4j 1.x |
| `@Log4j2` | `org.apache.logging.log4j.Logger` | Log4j 2.x |
| `@Log` | `java.util.logging.Logger` | Java Util Logging |

**我们的 Starter 使用 Logback + SLF4J，所以推荐使用 `@Slf4j`**。

生成的代码示例：

```java
@Slf4j
public class YourClass {
    // 等价于：
    // private static final Logger log = LoggerFactory.getLogger(YourClass.class);
    
    public void method() {
        log.info("Hello");  // log 对象自动生成
        log.debug("Debug");
        log.error("Error", e);
    }
}
```

## 配置参数

### 日志文件路径

**配置项**：`LOG_PATH` 环境变量或 Java 系统属性

**默认值**：`logs`（项目运行目录下的 logs 文件夹）

日志文件实际写入 `LOG_PATH/<spring.application.name>` 目录；未设置 `spring.application.name` 时使用 `application`。

**环境变量示例**：

```bash
export LOG_PATH=/var/log/myapp
```

**JVM 系统属性示例**：

```bash
java -DLOG_PATH=/var/log/myapp -jar app.jar
```

### 环境与日志级别

通过 `spring.profiles.active` 选择 Logback 环境配置：`dev`、`local`、`development` 使用开发配置，`test` 使用测试配置，`prod`、`produce`、`production` 使用生产配置；未指定时使用默认配置。

各环境的默认根日志级别和应用包级别由 `logback-spring.xml` 定义。需要调整级别时使用 Spring Boot 标准的 `logging.level` 配置：

```yaml
spring:
  profiles:
    active: dev
logging:
  level:
    root: INFO
    com.yggdrasil.labs: DEBUG
```

访问日志是否启用、慢接口阈值和排除路径由 `mimir.boot.log.access` 配置，详见下方“访问日志配置”。Starter 未提供统一的日志文件输出开关。

### 应用名称

**配置项**：`spring.application.name`

**默认值**：`application`

**说明**：影响日志目录名。日志 Starter 为 `info.log`、`error.log`、`access.log` 和 `sql.log` 配置 appender；其中 `access.log` 仅记录启用且未排除的 Servlet 请求，`sql.log` 仅在同时引入 MyBatis Starter 并启用 JSON SQL 日志时写入。

**示例**：

```yaml
spring:
  application:
    name: myapp
```

### 访问日志配置

**说明**：在 Servlet Web 应用中，自动记录已启用且未被排除的 HTTP 请求到独立的 `access.log` 文件。

**配置项**：`mimir.boot.log.access`

**默认值**：

- `enabled=true` - 启用访问日志
- `slowThresholdMs=3000` - 慢接口阈值（毫秒）
- 默认排除 `/actuator/**`、`/favicon.ico`、静态资源路径及 `/error`；配置 `exclude-paths` 会完整替换这份默认列表
- 访问日志仅记录请求路径，不记录 query string，避免令牌、验证码等敏感参数落盘
- 访问日志不缓存响应体，不影响 SSE、文件下载和大响应的流式写出
- 审计 IP 默认只使用 `request.getRemoteAddr()`；Starter 不会自行信任任意转发头

**示例**：

```yaml
mimir:
  boot:
    log:
      access:
        enabled: true           # 启用访问日志
        slowThresholdMs: 2000   # 慢接口阈值为 2000 毫秒（2 秒）
```

**访问日志输出示例**：

以下示例假设请求上下文已经将 TraceId 和 SpanId 写入 MDC；未写入时对应字段为空。

**成功请求（INFO 级别）**：

```
2024-01-01 10:00:00.123 [http-nio-8080-exec-1] INFO  [a1b2c3d4e5f6] [c7d8e9f0] - IP=[192.168.1.100], Method=[GET], URI=[/api/user/123], Status=[200], Outcome=[COMPLETED], ErrorType=[-], Duration=[45ms], UserAgent=[Mozilla/5.0...]
```

**慢接口（WARN 级别）**：

```
2024-01-01 10:05:00.456 [http-nio-8080-exec-2] WARN  [b2c3d4e5f6a7] [d8e9f0a1] - IP=[192.168.1.101], Method=[POST], URI=[/api/export/report], Status=[200], Outcome=[COMPLETED], ErrorType=[-], Duration=[2150ms], UserAgent=[Apache-HttpClient/4.5] [慢接口]
```

**客户端错误（4xx - WARN 级别）**：

```
2024-01-01 10:10:00.789 [http-nio-8080-exec-3] WARN  [c3d4e5f6a7b8] [e9f0a1b2] - IP=[192.168.1.102], Method=[GET], URI=[/api/user/999], Status=[404], Outcome=[COMPLETED], ErrorType=[-], Duration=[12ms], UserAgent=[Mozilla/5.0...]
```

**服务器错误（5xx - ERROR 级别）**：

```
2024-01-01 10:15:00.012 [http-nio-8080-exec-4] ERROR [d4e5f6a7b8c9] [f0a1b2c3] - IP=[192.168.1.103], Method=[POST], URI=[/api/process], Status=[500], Outcome=[COMPLETED], ErrorType=[-], Duration=[230ms], UserAgent=[Mozilla/5.0...]
```

HTTP 5xx 只决定日志级别，不等于处理链异常；只有过滤链抛出异常时，`Outcome=[ERROR]` 并记录对应的异常类型。

**特点**：

- 自动记录请求的 IP、HTTP 方法、URI、状态码、结果、错误类型、耗时、User-Agent
- 默认记录容器提供的直连 IP
- **智能日志级别**（最佳实践）：
  - 2xx/3xx 成功/重定向：INFO（慢接口为 WARN）
  - 4xx 客户端错误：WARN（如 400、401、403、404、429）
  - 5xx 服务器错误：ERROR（如 500、502、503）
- 独立的日志文件，与业务日志分离，方便分析
- 异步写入，不影响业务性能
- **各环境均可生成**：在 Servlet Web 应用中且未禁用访问日志时，dev、test、prod 都会自动记录访问日志

**可信代理边界**：只有网络入口和 Servlet 容器已配置为仅信任受控反向代理，并将可信转发信息安全改写为 `remoteAddr` 时，访问日志才会记录原始客户端地址。Tomcat 可按实际受控网段精确配置：

```yaml
server:
  tomcat:
    remoteip:
      remote-ip-header: x-forwarded-for
      protocol-header: x-forwarded-proto
      internal-proxies: "10\\.42\\.0\\.\\d{1,3}|192\\.0\\.2\\.10"
```

不要把 `internal-proxies` 配成 `.*`，并确保客户端不能绕过反向代理直连应用端口；否则伪造的转发头可能影响容器改写后的地址。

若需要 Spring MVC 处理协议、主机或客户端地址等转发信息，只有在边界反向代理已经移除客户端带来的 `Forwarded`/`X-Forwarded-*`，再写入受控转发头，并且客户端不能直连应用监听端口时，才能启用：

```yaml
server:
  forward-headers-strategy: framework
```

此模式由 Spring 的 `ForwardedHeaderFilter` 处理，不会让 Mimir Starter 自行信任任意头。普通或默认部署保持 `framework`/`NATIVE` 关闭（使用 `NONE`），访问日志仍只读取 `request.getRemoteAddr()`。若只需移除而不使用转发头，可由应用自行注册 `ForwardedHeaderFilter` 并设置 `removeOnly`；Starter 不新增该 Bean。

配置项定义见 [Spring Boot 3.3 嵌入式 Web Server 指南](https://docs.spring.io/spring-boot/3.3/how-to/webserver.html) 和 [Spring Framework 6.1 ForwardedHeaderFilter](https://docs.spring.io/spring-framework/docs/6.1.x/javadoc-api/org/springframework/web/filter/ForwardedHeaderFilter.html)。

### 敏感信息脱敏

**说明**：使用 Starter 自带的原日志配置（未选择下文的日志预设）时，默认不启用任何预置规则，可按需启用预置规则或配置自定义规则；选择日志预设时缺省启用 `password`、`token`、`secret`、`api_key` 四组，见[日志预设](#日志预设v240)。

**示例1：使用预置规则**

```yaml
mimir:
  boot:
    log:
      mask:
        enabledPatterns:                   # 启用指定的脱敏规则
          - password                        # 密码
          - token                           # Token
          - phone_number                    # 纯手机号
        replacement: "****"                # 替换字符
```

**示例2：预置规则 + 自定义规则**

```yaml
mimir:
  boot:
    log:
      mask:
        enabledPatterns:
          - password
          - phone
        customPatterns:                     # 自定义正则表达式
          - "(?i)(custom_field)\\s*[=:]\\s*['\"]?[^'\"\\s]+"
        replacement: "***"
```

**可用的预置规则**：

| 规则名称 | 说明 | 示例 |
|---------|------|------|
| `password` | 密码字段 | password=123456 |
| `token` | Token字段 | token=abc123 |
| `secret` | 密钥字段 | secret=xxx |
| `api_key` | API Key | apikey=xxx |
| `account` | 账号字段 | accountId=xxx |
| `id_card` | 证件字段 | idcard=xxx |
| `phone` | 手机号字段 | phone=13812345678 |
| `bank_card` | 银行卡字段 | bankcard=xxx |
| `email` | 邮箱字段 | email=<xxx@example.com> |
| `name` | 姓名字段 | name=张三 |
| `phone_number` | 纯手机号 | 13812345678 |
| `id_card_number` | 纯身份证号 | 110101199001011234 |
| `bank_card_number` | 纯银行卡号 | 6222021234567890 |
| `email_address` | 纯邮箱地址 | <user@example.com> |

启用后，10 组字段型预置规则——`password`、`token`、`secret`、`api_key`、`account`、`id_card`、`phone`、`bank_card`、`email`、`name`——都会扫描普通 `key=value`/`key: value` 日志和带引号键名的文本标量，例如 `{"account":"alice","tail":"sentinel"}` 会变成 `{"account":"****","tail":"sentinel"}`。该功能按日志文本边界工作，不解析或验证完整 JSON；原日志配置下默认仍不启用任何规则。

字段别名沿用不检查左边界的后缀匹配，启用 `account` 时 `not_account=alice` 也会被遮罩，而 `account_extra=alice` 保持不变。空引用值 `account=""` 会变成 `account="****"`；未加引号的空字段值（例如 `password=\nnext=1` 或紧邻下一个敏感键 `password= token=secret`）会在换行或下一个敏感键边界处停止，不会吞掉后续键值；数字、布尔值和 `null` 按文本替换，输出不保证仍是合法 JSON。未闭合的带引号值会一直脱敏到消息末尾。字段扫描后，纯值、自定义和编程式正则仍会处理完整扫描结果，因此可匹配替换文本、普通日志文本以及扫描器未完整保护的复合值残余。

对象和数组值不保证完整脱敏。例如 `{"account":["alice","bob"]}` 可能只遮住前半段并留下后续内容，也可能破坏原结构。业务代码必须在写日志前移除此类字段或预先脱敏，不能依赖转换器保护复合值。

**编程式扩展**：

```java
import com.yggdrasil.labs.log.converter.SensitiveDataConverter;

// 添加自定义规则
SensitiveDataConverter.addCustomPattern("(?i)(sensitive\\s+data)\\s*[=:]\\s*[^\\s]+");

// 获取所有可用的预置规则
List<String> allPatterns = SensitiveDataConverter.getAllPresetPatternNames();

// 清空自定义规则
SensitiveDataConverter.clearCustomPatterns();
```

### 日志预设（v2.4.0）

两个可选的 Logback 预设通过 `logging.config` 选择，通常由部署公共模板设置；不设置时仍使用 Starter 自带的原日志配置，原输出与参数不变。

| 预设 | `logging.config` | 输出 |
|---|---|---|
| 容器 | `classpath:com/yggdrasil/labs/log/logback/container.xml` | 所有事件只写标准输出，不创建日志目录或文件 |
| 服务器 | `classpath:com/yggdrasil/labs/log/logback/server.xml` | 只写 `${LOG_PATH}/${spring.application.name}` 下四类文件，不写标准输出 |

**路由**（同一事件在同一出口只出现一次）：

| Logger | 容器 | 服务器 | 默认级别 |
|---|---|---|---|
| 普通业务 | 标准输出 | `info.log`；ERROR 另归档到 `error.log` | 继承 root（INFO） |
| `access.log` | 标准输出 | `access.log` | INFO，不向 root 叠加 |
| `SQL.JSON` | 标准输出 | `sql.log` | INFO，不向 root 叠加 |
| `SQL.SLOW` | 标准输出 | `sql.log` | WARN，不向 root 叠加 |

- root 在所有 profile 下默认 INFO；`prod`、`produce`、`production` 下 13 个第三方前缀（`org.springframework`、`org.apache`、`com.alibaba`、`com.baomidou`、`org.mybatis`、`com.zaxxer`、`com.mysql`、`org.postgresql`、`org.hibernate`、`io.netty`、`io.lettuce`、`redis.clients`、`org.reflections`）为 WARN。`logging.level.*` 在 XML 之后生效，可覆盖这些级别，例如 `logging.level.org.springframework=INFO`。
- `info.log` 不设 INFO 过滤，显式调低 logger 级别后 DEBUG 也会写入；`error.log` 只收 ERROR。
- 声明 `SQL.*` Logger 不会开启 SQL 日志生产，SQL 日志开关与消息结构由 MyBatis Starter 决定。
- 运行期配置刷新（如 Spring Cloud 的 `/actuator/refresh`、配置中心推送）不会改变已发布的脱敏规则和预设参数；修改日志预设或 mask 配置需要重启生效。
- 早期处理器以最低优先级执行，以便读取配置中心等处理器加入的 `logging.config` 与参数；若其他处理器同样以最低优先级加入这些配置，二者先后不作保证，建议由部署模板或 `application.yml` 提供。
- 识别规则：只接受大小写敏感的 `classpath:` 前缀（其后可带一个 `/`）和首尾空白。复制的 XML、`classpath*:`、`file:`、文件系统路径、无前缀或前缀大小写不同的写法都不会启用预设缺省规则和预设参数；其中以预设文件名结尾的写法会在启动日志输出一条 INFO 提示。
- 两个预设依赖 Logback。应用改用其他日志后端（或禁用 Boot 日志系统）且未选择预设时，启动不受影响；显式选择预设时启动失败并提示需要 Logback 后端。
- 配置资源不存在或 XML 错误时由 Boot 报错终止启动，不会静默回退到其他配置。新预设不屏蔽 Logback 状态输出，便于发现文件权限等可检测故障。

**服务器参数**（仅服务器预设绑定与校验；容器预设不读取，挂载的服务器专用值不影响容器启动）：

| 属性 | 默认值 | 范围 / 说明 |
|---|---|---|
| `mimir.boot.log.file.max-size` | `100MB` | 四类文件单文件上限，1MB–1GB |
| `mimir.boot.log.file.max-history` | `30` | info/access/sql 保留天数，1–3650 |
| `mimir.boot.log.file.total-size-cap` | `10GB` | info/access/sql 各自总量（不是三者合计），不小于 max-size，最大 10TB |
| `mimir.boot.log.file.error-max-history` | `60` | error 保留天数，1–3650 |
| `mimir.boot.log.file.error-total-size-cap` | `5GB` | error 总量，不小于 max-size，最大 10TB |
| `mimir.boot.log.async.queue-size` | `1024` | 四个异步队列各自容量，1–1048576 |
| `mimir.boot.log.async.never-block` | `false` | 队列满时默认等待；`true` 时不阻塞，**包括 ERROR 在内的事件都可能丢失** |
| `mimir.boot.log.async.max-flush-time` | `1s` | 每个异步 appender 停止时的排空等待，1ms–60s |

越界或无法绑定时启动失败，诊断只包含属性名与合法范围，不回显配置值。默认策略保留日志、可能阻塞业务线程；队列满且输出端持续阻塞时没有延迟上界。停机等待不保证进程被强杀或介质故障时全部排空。

```yaml
# 服务器部署模板示例
logging:
  config: classpath:com/yggdrasil/labs/log/logback/server.xml
mimir:
  boot:
    log:
      file:
        max-size: 50MB
        max-history: 7
      async:
        queue-size: 2048
```

**预设下的脱敏**：

- 未配置 `mimir.boot.log.mask.enabled-patterns` 时缺省启用 `password`、`token`、`secret`、`api_key` 四组，从日志正式初始化后（早于业务 Bean 创建）即生效，异常消息与原因链同样处理。
- 显式列表整体替换缺省值（例如只配 `password` 就只遮蔽 password），显式空列表（YAML `[]`、空字符串）关闭预置规则；`custom-patterns` 与预置规则相加。以上对 `SpringApplication.setDefaultProperties` 中的单规则、空列表、索引写法同样适用，更高优先级配置源的显式列表整体覆盖默认属性中的列表。
- 预设下未知规则名、非法正则，或自定义规则/替换字符含无法解析的 `${...}` 占位符会让启动失败，诊断只包含属性名与序号（替换字符只含属性名）；原日志配置沿用既有处理（忽略未知名、告警并跳过非法正则）。需要匹配字面 `${` 时请写作 `\$\{`。
- 预设的规则由 XML 在日志初始化时写入 LoggerContext 属性，转换器从中读取。业务 Bean 创建期间调用 `reloadConfig`、`addCustomPattern`、`clearCustomPatterns` 不会丢失四组缺省。
- 显式空列表或空替换字符与同名 camelCase 系统属性（如 `-Dmimir.boot.log.mask.enabledPatterns=...`）同时存在时，上下文刷新前及之后调用 `reloadConfig` 会回退到该系统属性的规则，刷新发布后为空列表；请避免同时设置。
- 上下文刷新后直接调用 `publishConfiguration` 发布的规则，若之后运行期新建了含 `%mask` 的 layout，可能被 LoggerContext 中刷新时写入的规则替换；请优先通过 mask 配置调整规则。
- 在 logback.xml `<property>` 或系统属性中以逗号分隔多条规则时，`()`、`{}`、`[]` 内的逗号（如 `\d{15,18}`）不会被拆分；需要匹配字面逗号的顶层位置请写作 `\,`。
- 启动失败时 Boot 输出的“Application run failed”堆栈及关闭阶段日志仍按本次规则脱敏；预设配置校验失败时，进程中已生效的规则保持不变。
- 下一次选择预设的独立启动只使用自身配置；改回原日志配置时，在其上下文刷新前可能沿用上一应用的规则，刷新后为自身规则（与 2.3.0 一致）。
- 未开启 legacy bootstrap 时，运行期配置刷新（`ConfigDataContextRefresher`）推送非法预设规则会使该次刷新失败，当前规则不变。
- `ApplicationStartingEvent`、ConfigData 加载期间的日志和标准错误原始输出不在保护范围内。

**同一 JVM 中的多个应用**：

- 父应用管理唯一的日志生命周期。普通子上下文应在 `refresh` 前 `setParent(parent)` 复用父日志，并先关闭子上下文再关闭父应用；子上下文刷新、失败或关闭不改变父应用的级别、输出和脱敏规则。同一类加载器中另行 `SpringApplication.run` 启动的子应用有自己的 Boot 日志生命周期，其启动、失败与重试不受此保护；需要独立日志生命周期时请使用独立进程。
- 测试框架缓存多个配置不同、均未关闭的应用时，启动不会失败，各应用的配置绑定与校验按自身执行；脱敏规则对整个 JVM 生效，以最后完成上下文刷新的应用为准：
  - 未引入 Spring Cloud 上下文组件时，后者沿用首个应用已加载的日志输出与文件/队列参数，只有其 `logging.level.*` 会作用于共享的 LoggerContext；其刷新前仍为首个应用的规则。
  - 引入 `spring-cloud-context`（包括经 Feign Starter 传递引入）时，后者按自身 `logging.config` 与参数重新加载输出；选择预设时重新加载后即为其规则。
  - 需要不同日志配置或稳定输出断言的测试请使用 `@DirtiesContext` 关闭前序上下文，或放在独立 JVM 中运行。
- 开启 Spring Cloud legacy bootstrap（`spring.cloud.bootstrap.enabled`、`spring.config.use-legacy-processing` 或 `spring-cloud-starter-bootstrap`）时，规则按主应用最终 Environment（含 `application.yml`）选择并发布，bootstrap 应用不发布；bootstrap 阶段的输出不在承诺的保护范围内。`logging.config` 经系统属性、环境变量等 bootstrap 可见的源指定时，bootstrap 阶段以预设默认文件/队列参数加载，并按四组缺省脱敏。判定依据是名为 `bootstrap` 的属性源，应用自行注册同名属性源会被视为 bootstrap 应用。

**输出故障**：容器预设经 `System.out` 输出，底层写入错误可能被 `PrintStream` 吞掉而没有 Logback 错误状态；服务器预设保留 Logback 实际检测到的文件错误。两者都不会切换到其他输出作为备用。没有错误状态不代表日志已写出或已被采集，采集是否成功需在采集端核对。

**性能**：字段型规则只在 `=`/`:` 分隔符附近检查字段名，开销随分隔符数量与消息长度增长。本地基准（Temurin 17、Ryzen 9 8945HX）中，四组规则的纯转换开销约为：1KiB 消息 0.3–0.6µs、64KiB 约 12µs、8KiB 异常栈文本约 16µs；在同步文件输出的完整链路中，1KiB 消息吞吐约为关闭规则时的 89%–90%（5 轮中位数）。实际开销取决于消息内容与输出链路，高吞吐场景请结合实际部署压测。

### JSON 日志（v2.4.0）

选择容器或服务器预设并设置 `mimir.boot.log.format=json`，即可将各出口改为每事件一行 JSON。未配置时保持文本输出；日志级别、四类文件路由、滚动与异步策略沿用所选预设。服务器的 ERROR 业务事件在 `info.log`、`error.log` 中各出现一次。

应用须显式声明编码器依赖，其版本由 Mimir BOM 统一管理；Starter 将该依赖标记为 optional，默认文本消费者不会因此引入编码器及其 Jackson 依赖。

```xml
<dependency>
    <groupId>net.logstash.logback</groupId>
    <artifactId>logstash-logback-encoder</artifactId>
</dependency>
```

```yaml
spring:
  application:
    name: order-service
logging:
  config: classpath:com/yggdrasil/labs/log/logback/container.xml
mimir:
  boot:
    log:
      format: json
      environment: prod-east
      instance: order-01
      json:
        exclude-mdc-keys: [internalDebug]
        field-length-limits:
          "[/message]": 4096
          "[/attributes/a~1b]": 128
```

| 属性 | 默认值 | 行为 |
|---|---|---|
| `mimir.boot.log.format` | `text` | `text` / `json`（忽略大小写及首尾空白）；仅未配置时默认 text，空白或标点变体启动失败；JSON 格式要求 container、server 预设与 Logback 后端 |
| `mimir.boot.log.environment` | 未设置 | 空白按未设置处理；否则优先于 Profile；仅一个 active Profile 时自动取其名称，多 Profile 或只有 default Profile 时省略 |
| `mimir.boot.log.instance` | 未设置 | 空白省略；可通过 `MIMIR_BOOT_LOG_INSTANCE` 设置 |
| `mimir.boot.log.json.exclude-mdc-keys` | 空列表 | 从 `context` 排除的 MDC 键，区分大小写 |
| `mimir.boot.log.json.field-length-limits` | 空 Map | JSON Pointer → 正整数，限制字符串的 Unicode 码点数；路径需用 `[...]` 配置以保留 `/` |

路径遵循 RFC 6901：`~1` 表示键中的 `/`，`~0` 表示 `~`；点号不分层。指向不存在字段或非字符串值的路径会被忽略。处理顺序为 MDC 排除、脱敏、截断、编码，截断不会切断表情字符的代理对。配置仅在启动时读取，运行期配置刷新不更新这些设置；非法格式、非法路径或非正整数限制会使启动失败，诊断不回显配置原值。`json.*` 即使使用旧配置、自定义 XML 或其他后端也会校验。

未选择预设却设置 `format=json`、使用非 Logback 后端或缺少编码器/Jackson 时，启动失败，不会回退文本。自定义 XML 按下方公开编码器方式接入，不设置 `format=json`。

#### 字段与类型

| 字段 | 类型与来源 |
|---|---|
| `timestamp` | 带时区偏移的 ISO 8601 字符串，精确到毫秒，采用 JVM 默认时区 |
| `level`、`thread`、`logger`、`message` | 原事件的级别、线程名、完整 Logger 名及格式化消息；消息仍是字符串，内嵌 JSON 不展开 |
| `service` | `spring.application.name`，缺省 `application` |
| `environment`、`instance` | 上表解析出的可选字符串，缺失时省略 |
| `traceId`、`spanId` | MDC 同名非空值，提升到顶层后从 `context` 移除；不创建链路或 Span |
| `context` | 其余 MDC 的字符串 Map，排除并脱敏后写出，空时省略 |
| `attributes` | 事件键值对与扩展字段的合并结果，保留数字、布尔、数组、对象和 null 类型，空时省略 |
| `exception` | 携带异常时包含 `type`、可选 `message`、`stackTrace`；异常栈含原因链与 suppressed 异常并经过脱敏 |
| `processing` | 发生加工时包含 `truncatedFields` 或 `errors`，两者均空时省略 |

访问日志保留原文本 `message`，并在 `attributes` 中增加下列字段；路径仍不含 query string，状态码、级别与终态归并沿用文本模式。

| 字段 | JSON 类型 |
|---|---|
| `method`、`path`、`clientIp`、`userAgent`、`outcome` | 字符串 |
| `statusCode`、`durationMs` | 整数；耗时非负，单位毫秒 |
| `slow` | 布尔 |
| `errorType` | 可选字符串，成功终态省略；异步超时为 `ASYNC_TIMEOUT` |

`SQL.JSON`、`SQL.SLOW` 保留 MyBatis Starter 已生成并预脱敏的消息字符串，不再解析其内容。例如普通业务事件：

```json
{"timestamp":"2026-11-15T10:20:30.120+08:00","level":"INFO","service":"order-service","thread":"main","logger":"com.example.OrderService","message":"开始处理请求","traceId":"4bf9","spanId":"00f0","context":{"tenantId":"t1"},"attributes":{"orderId":7,"ok":true}}
```

JSON 沿用 `mimir.boot.log.mask.*` 规则。消息和异常按原文本规则处理；`context`、`attributes` 按键名后缀规则递归脱敏，再应用值正则。字段名命中时整个值（包括对象或数组）替换为替换串；数字、布尔命中值正则后变为脱敏字符串。旧文本自定义正则不会自动转换为字段名规则。**JSON 模式下 MDC 开始参与脱敏**，依赖 MDC 原文检索的接入方需核对规则与查询。

#### 事件键值对与字段扩展

业务可直接使用 SLF4J 2 键值对：

```java
log.atInfo().addKeyValue("orderId", 7).addKeyValue("ok", true).log("开始处理请求");
```

支持 `null`、`String`、`Boolean`、`Integer`/`Long`/`Short`/`Byte`/`BigInteger`/`BigDecimal`、有限的 `Float`/`Double`、`List` 和字符串键的 `Map`。嵌套深度上限为 32；不反射遍历 JavaBean，不调用不支持对象的 `toString()`。数组、Set、枚举、Character、自定义 Number 等不支持；NaN、Infinity、非法 Map 键和循环引用会隔离对应字段。日志调用时会复制容器，返回后修改原容器不影响排队事件。

通过 `com.yggdrasil.labs.log.field.LogFieldProvider` Bean 为 `attributes` 补充字段：

```java
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import com.yggdrasil.labs.log.field.LogFieldProvider;

@Configuration(proxyBeanMethods = false)
class OrderLogConfiguration {
    @Bean
    @Order(10)
    LogFieldProvider orderFields() {
        return event -> Map.of("component", "orders", "sourceService", event.service());
    }
}
```

SPI 仅依赖 JDK 类型，接口为 `Map<String, Object> provide(LogEventView event)`；返回 null 或空 Map 表示无补充。`LogEventView` 提供：

| 方法 | 类型与含义 |
|---|---|
| `timestamp()`、`level()`、`service()` | `Instant`、`String`、`String` |
| `environment()`、`instance()`、`message()`、`traceId()`、`spanId()` | `Optional<String>`；消息为格式化后、脱敏前全文 |
| `logger()`、`thread()` | `String`，Logger 与线程名 |
| `context()` | `Map<String,String>`，排除与脱敏前的全部 MDC |
| `attributes()` | `Map<String,Object>`，仅含事件自带且通过类型检查的键值对 |
| `exception()` | `Optional<LogExceptionView>`；该视图仅有 `String type()`、`Optional<String> message()`，不提供原始异常对象 |

扩展在产生日志的线程上对每事件最多执行一次，ERROR 的两个出口复用同一快照；应保持轻量，不阻塞、不执行 I/O。全部扩展读取同一个不可变视图，看不到其他扩展结果。排序遵循 Spring 顺序（含 `Ordered`、类与 `@Bean` 方法上的 `@Order`），同序按 Bean 名升序。优先扩展覆盖事件同名字段，后续扩展不覆盖已成功补充的字段。

扩展在所有事件中均不能声明与 14 个顶层字段同名的键；在 `access.log` 事件中，访问日志的九个结构化字段同样受保护（全局无条件返回同名键的扩展会在访问日志事件上报 `protected_field`）。抛出异常、修改只读视图或返回非法值时，会记录错误并继续输出基础事件；扩展内部再次打日志时跳过扩展调用。仅主应用上下文的 Bean 生效：刷新完成后注册，开始关闭时清空；启动早期与关闭阶段不调用扩展。普通子上下文的扩展不注册，Spring Cloud legacy bootstrap 的主应用仍可注册。

`processing.truncatedFields` 使用 JSON Pointer 标记截断路径。`processing.errors` 条目包含 `reason`、可选的 `field` 路径和扩展 Bean 名 `provider`，不含失败对象或异常消息。原因码为 `unsupported_type`、`invalid_value`、`circular_reference`、`protected_field`、`provider_error`、`field_error`；一个字段失败不会丢弃基础事件或改变级别。

#### 自定义 XML

声明同一编码器依赖，在 Spring Boot 的 `logging.config` 中指定自定义 XML，并保持 `format` 未设置或为 `text`。公开接入点为 `com.yggdrasil.labs.log.json.MimirJsonEncoder`、`LogFieldCaptureAppender` 和 `json-support.xml`：

```xml
<configuration>
    <include resource="com/yggdrasil/labs/log/logback/json-support.xml"/>
    <appender name="MIMIR_LOG_FIELDS" class="com.yggdrasil.labs.log.json.LogFieldCaptureAppender"/>
    <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
        <encoder class="com.yggdrasil.labs.log.json.MimirJsonEncoder"/>
    </appender>
    <root level="INFO">
        <appender-ref ref="MIMIR_LOG_FIELDS"/>
        <appender-ref ref="CONSOLE"/>
    </root>
</configuration>
```

捕获出口必须位于**同一 Logger 的其他出口之前**，尤其必须在 AsyncAppender 之前；其 `active` 缺省为 true，不输出内容。未声明捕获出口时，编码器仍输出基础字段、事件键值对与 MDC，但不调用扩展。`json.*`、环境与实例配置和预设一致；非预设的脱敏规则沿用原刷新发布时机，刷新前事件使用当时有效规则。缺少编码器依赖时，自定义 XML 加载会抛缺类错误并使启动失败。

#### 手工基准

`LogJsonEncoderBenchmark` 不参与默认测试集，不设置性能门槛。手工执行：

```bash
./mvnw -pl mimir-boot-starters/mimir-boot-starter-log -am test \
  -Dtest=LogJsonEncoderBenchmark -Dsurefire.failIfNoSpecifiedTests=false
```

基准覆盖 text/json × 0/3 扩展 × 同步 ConsoleAppender/异步 RollingFileAppender，文件出口沿用 server 的按天与 100MB 滚动、30 天及 10GB 保留策略，测量期不触发滚动；为完整排空使用 `maxFlushTime=0`。默认每组 3 轮，每轮预热 5000 条、测量 20000 条。可用 `-Dmimir.boot.log.json.benchmark.samples=...`、`.warmup=...`、`.events=...` 调整。`write-p95`/`write-p99` 从事件创建前计时到真实出口写入和 flush 返回，包含异步排队，另报生产线程调用延迟；写入返回不等于介质持久化。吞吐包含最终异步排空与出口关闭；控制台标准输出重定向到临时文件，不包含终端渲染成本。text 模式保持捕获关闭，注册扩展不被调用。基准结果取决于 JVM、消息与存储环境，不能替代真实部署压测。

### 日志格式说明

**默认日志格式**：

```
2024-01-01 10:00:00.123 [http-nio-8080-exec-1] INFO  [a1b2c3d4e5f6] [c7d8e9f0] com.example.Service - 查询用户
├────────┬─────────────────┬─────┬──────────┬──────────┬────────────────┐
│  时间  │     线程名       │级别 │ TraceId  │ SpanId   │   日志内容     │
│        │                 │     │          │          │               │
│        │                 │     │          │          │               │
```

**TraceId 和 SpanId**：

- 本 Starter 不负责生成或注入 TraceId、SpanId；应用或 Micrometer Tracing 等组件可将它们写入 MDC
- 日志格式中通过 `%X{traceId}` 和 `%X{spanId}` 输出，MDC 中没有值时对应字段为空
- 接入 Micrometer Tracing 后可自动填充 MDC，无需额外修改日志格式

### MDC 扩展支持

**说明**：如需在日志中显示额外信息，可以通过 MDC 手动设置

**可用的工具类**：

- `MdcUtil.setUserId(String)` - 设置用户ID
- `MdcUtil.setRequestId(String)` - 设置请求ID
- `MdcUtil.setOperation(String)` - 设置操作名称
- `MdcUtil.setIp(String)` - 设置IP地址
- `MdcUtil.setTenantId(String)` - 设置租户ID
- `MdcUtil.put(String, String)` - 自定义字段：
  - `value` 为 `null` 或空字符串 `""` 时静默跳过、不覆盖已有键。
  - `value` 非空时，`key` 为 `null` 会由底层 `MDC.put` 抛出 `IllegalArgumentException`，`key` 为 `""` 仍会写入空键（`putAll` 会额外跳过 `null` 键）。
  - 需要请求或任务级自动恢复时，推荐使用 `MdcScope`。
- `MdcUtil.putAll(Map)` - 批量合并写入，不清除已有键；需要整体替换时使用 `MdcUtil.setContextMap(Map)`

**使用示例**：

```java
import com.yggdrasil.labs.log.util.MdcUtil;

@Slf4j
@RestController
public class UserController {

    @GetMapping("/api/user/{id}")
    public User getUser(@PathVariable String id) {
        // 若已接入 Micrometer Tracing，TraceId 和 SpanId 会注入 MDC
        log.info("查询用户: id={}", id);

        User user = userService.getById(id);

        // 业务代码中手动设置额外信息
        MdcUtil.setUserId(String.valueOf(user.getId()));
        MdcUtil.setOperation("getUserById");

        log.info("用户查询成功: id={}, name={}", id, user.getName());

        return user;
    }
}
```

**跨线程传播（v2.4.0）**：`MdcUtil` 本身不负责跨线程传递。Boot 自动配置的默认业务执行器（`applicationTaskExecutor`，覆盖 `execute`/`submit` 及使用它的 `@Async` 方法）在显式开启 `mimir.boot.log.mdc.enabled=true` 后会传递提交时的完整 MDC，任务结束后恢复工作线程原上下文（默认关闭）；其他执行器请显式使用统一入口：

```java
import com.yggdrasil.labs.log.task.MdcTasks;

// 在提交处包装：捕获当前全部 MDC 键，执行后整体恢复
executor.execute(MdcTasks.wrap(() -> doWork()));
Future<Result> future = executor.submit(MdcTasks.wrap(() -> compute()));

// 自建 ThreadPoolTaskExecutor：业务装饰器在内层，MDC 在最外层
@Bean
ThreadPoolTaskExecutor orderExecutor(ObjectProvider<TaskDecorator> decorators) {
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setTaskDecorator(MdcTasks.compose(decorators.getIfUnique()));
    return executor;
}
```

- 默认执行器的自动接入只在以下条件全部满足时生效：未声明任何 `Executor` Bean，未自定义 `ThreadPoolTaskExecutorBuilder`/`TaskExecutorBuilder`，平台线程模式，且显式配置 `mimir.boot.log.mdc.enabled=true`。默认 `false`（不配置时完全沿用 Boot 默认执行器，避免升级后静默改变 `@Async` 任务的 MDC 行为）。
- `mimir.boot.log.mdc.enabled` 统一按 Spring Boot Binder 的布尔规则解析：`true`、`on`、`yes`、`1` 开启，`false`、`off`、`no`、`0` 关闭；非法值在 Log Starter 生效时启动失败，与是否启用 Tracing 无关。升级注意：过去仅使用 Log 时被忽略的 `on`、`yes`、`1` 现在会开启完整 MDC 传播；需要保持关闭的应用请改为 `false` 或删除配置。
- 业务装饰器的选择与 Boot 一致：唯一 `TaskDecorator` 或唯一 `@Primary` 会与 MDC 组合执行一次；存在多个且没有唯一候选时，与 Boot 一样不执行任何业务装饰器，只传播 MDC。不会按顺序自动组合全部装饰器。
- 存在其他执行器定制器（新式 `ThreadPoolTaskExecutorCustomizer` 或旧式 `TaskExecutorCustomizer`，包括只调整线程池参数的）时，自动接入保守退让，不改变业务定制，并在启动日志输出一条 INFO。需要传播时在你的定制器里调用 `MdcTasks.compose(existing)`：

```java
@Bean
ThreadPoolTaskExecutorCustomizer mdcAwareCustomizer(ObjectProvider<TaskDecorator> decorators) {
    return executor -> {
        executor.setCorePoolSize(16);
        executor.setTaskDecorator(MdcTasks.compose(decorators.getIfUnique()));
    };
}
```

- 虚拟线程模式（`spring.threads.virtual.enabled=true`）下不自动接入，启动日志输出一条 INFO。原生 `Thread`、调度任务、自定义 `AsyncConfigurer` 或具名 `@Async` 执行器不会自动传播。
- 自动接入只作用于 `applicationTaskExecutor` 这一个 Bean；注入 Boot 的 Builder 自建线程池（包括显式设置 `taskDecorator`）不受影响，需要传播时请自行 `MdcTasks.compose`。选定一种接入方式后不要再对同一任务重复 `wrap`；同一包装任务重复执行会重用最初捕获的快照。
- 只传播 MDC，不创建或恢复 tracing Span；MDC 的实际行为取决于所用日志后端的实现。
- 同时引入 [Tracing Starter](../mimir-boot-starter-tracing/README.md) 并设置 `mimir.boot.tracing.enabled=true` 时，Boot 默认平台执行器由 `TracingTasks` 统一接管并组合追踪身份（同时开启 `mimir.boot.log.mdc.enabled=true` 时自动保留全 MDC 外层），原 `MdcTaskExecutionAutoConfiguration` 自动退让；自建线程池或定制器请使用注入的 `TracingTasks.wrap` / `TracingTasks.compose`。`TracingTasks` Bean 仅在 `mimir.boot.tracing.enabled=true` 时注册，若应用需兼容关闭追踪的模式，请使用 `ObjectProvider<TracingTasks>` 可选注入并在其为 `null` 时回退 `MdcTasks`（示例见 [Tracing Starter 异步任务与导出边界](../mimir-boot-starter-tracing/README.md#异步任务与导出边界)）。
- 新版 Tracing 与旧版 Log 混用时保留原有 MDC 开关读取行为；需要上述统一语义时请同步升级 Log。Tracing 未引入 Log 时忽略该 MDC 配置。

**扩展方向**：

- 可以通过拦截器记录容器已经确认的 HTTP 请求信息（IP、路径、方法等）
- 应由各 MDC 键的所有者恢复自身上下文，避免全局清除
- 可以根据业务需求自定义额外的 MDC 字段

---

## 默认行为

### 日志输出

1. **控制台输出**：
   - 彩色日志格式
   - 开发、测试和默认环境的应用日志、访问日志与 SQL 日志输出到控制台
   - 生产环境仅根 Logger 的 WARN 及以上日志输出到控制台；`com.yggdrasil.labs`、访问日志和 SQL 日志只写文件

2. **文件输出**：
   - 位置：`./logs/application/`（默认值；实际为 `LOG_PATH/<spring.application.name>/`）
   - 通用日志：`info.log`
   - 错误日志：`error.log`
   - 访问日志：`access.log`（仅记录已启用且未被排除的 Servlet 请求）
   - SQL 日志：`sql.log`（仅在 MyBatis Starter 启用 JSON SQL 日志时写入）

3. **环境差异**：
   - 开发环境（`dev`/`local`/`development`）：默认 `logback-spring.xml` 中 `root` 为 INFO，仅 `com.yggdrasil.labs` 为 DEBUG（业务包如需输出 DEBUG 须按包名显式配置），访问日志与 SQL 日志为 INFO；且默认 `FILE_INFO`（`info.log`）带有 `INFO` `ThresholdFilter`，DEBUG 日志仅输出到控制台而不写入 `info.log`（区别于不设 `INFO` 过滤的 `server.xml` 预设）
   - 测试环境：应用日志、访问日志与 SQL 日志均为 INFO
   - 生产环境：控制台 root 为 WARN；应用、访问与 SQL 文件日志为 INFO

### 日志滚动策略

- **按日期**：每天生成新日志文件
- **按大小**：单个文件超过 100MB 自动滚动
- **总容量**：
  - 通用日志：不超过 10GB
  - 访问日志：不超过 10GB
  - SQL 日志（`sql.log`）：不超过 10GB
  - 错误日志：不超过 5GB
- **保留天数**：
  - 通用日志：30 天
  - 访问日志：30 天
  - SQL 日志（`sql.log`）：30 天
  - 错误日志：60 天
- **归档目录**：压缩包按月份目录组织（如 `logs/application/2026-11/info-2026-11-09-0.log.gz`），月目录不影响按天滚动；v2.4.0 之前实际按月滚动、保留期以月计，升级影响见[升级和兼容性](#升级和兼容性)

### 日志格式

默认文本格式包含时间、线程名、级别、`[traceId]`、`[spanId]`、Logger 名与消息体，详细字段说明见[日志格式说明](#日志格式说明)。接入 [Tracing Starter](../mimir-boot-starter-tracing/README.md) 或其他 Micrometer Tracing 桥接后会自动填充 MDC 中的 `traceId`/`spanId`；未设置时对应括号为空。

## 异常处理

### 问题1：日志文件未生成

**症状**：

- 控制台有日志，但 `logs` 目录下没有文件

**可能原因**：

1. 目录权限不足
2. 配置被覆盖
3. 访问日志未启用、日志级别过滤了事件，或自定义 Logback 配置覆盖了默认 appender

**解决方案**：

1. **检查目录权限**：

   ```bash
   # Linux/Mac
   ls -la ./logs/
   mkdir -p logs && chmod 755 logs

   # Windows
   # 确保有写入权限
   ```

2. **检查日志路径配置**：

   ```bash
   # 未设置时使用 ./logs/application；实际目录为 LOG_PATH/<spring.application.name>
   echo "${LOG_PATH:-logs}/${SPRING_APPLICATION_NAME:-application}"
   ```

3. **查看启动日志**：

   ```java
   import ch.qos.logback.classic.LoggerContext;
   import ch.qos.logback.classic.spi.ILoggingEvent;
   import ch.qos.logback.core.Appender;
   import java.util.Iterator;
   import org.slf4j.LoggerFactory;

   // 在启动时添加日志检查
   @PostConstruct
   public void checkLog() {
       LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
       context.getLoggerList().forEach(logger -> {
           Iterator<Appender<ILoggingEvent>> it = logger.iteratorForAppenders();
           while (it.hasNext()) {
               Appender<ILoggingEvent> appender = it.next();
               System.out.println("Appender: " + appender.getName() + ", " + appender);
           }
       });
   }
   ```

### 问题2：日志级别不生效

**症状**：

- 配置了 `DEBUG` 级别，但看不到 DEBUG 日志

**可能原因**：

1. 环境配置覆盖
2. 日志框架选择错误

**解决方案**：

1. **检查环境配置**：

   ```yaml
   # application-dev.yml（默认 logback-spring.xml 中 root 为 INFO，业务包需按包名显式调低级别；
   # 若需在 info.log 文件中保留 DEBUG，请切换 server.xml 预设或自定义无 INFO 过滤器的 appender）
   logging:
     level:
       com.example: DEBUG
   ```

2. **检查使用正确的日志框架**：

   ```java
   import org.slf4j.Logger;  // ✅ 正确
   import org.slf4j.LoggerFactory;  // ✅ 正确

   // 不要使用
   import java.util.logging.Logger;  // ❌ 错误
   import org.apache.log4j.Logger;  // ❌ 错误
   ```

### 问题3：日志文件过大

**症状**：

- 日志文件快速增长，磁盘空间不足

**解决方案**：

1. **调整日志级别**：

   ```yaml
   logging:
     level:
       root: WARN  # 减少日志输出
   ```

2. **调整滚动参数（优先使用服务器预设）**：

   Starter 内置的 `logback-spring.xml` 封装在 JAR 内，不应原地修改。优先启用 `server.xml` 预设并通过配置属性调整单文件大小与保留天数：

   ```yaml
   logging:
     config: classpath:com/yggdrasil/labs/log/logback/server.xml
   mimir:
     boot:
       log:
         file:
           max-size: 50MB
           max-history: 7
   ```

   若使用自定义 Logback XML，可在复制到应用 `src/main/resources/` 并在 `logging.config` 指向的 XML 中修改 `<maxFileSize>` 与 `<maxHistory>`。

### 问题4：控制台日志过多

**症状**：

- 控制台日志刷屏，影响开发

**解决方案**：

1. **调整日志级别**：

   ```yaml
   # application-dev.yml（收紧具体包级别，或将 root 调为 WARN）
   logging:
     level:
       com.yggdrasil.labs: INFO
       com.example: INFO
   ```

2. **关闭控制台输出**：
   - 服务器部署推荐直接选择 `server.xml` 预设（默认只写文件，不写标准输出）；
   - 或在应用自定义的 Logback XML 中移除 `<appender-ref ref="CONSOLE"/>`。

## 冲突处理

### 场景1：项目中已使用 Log4j2

**症状**：

- 引入后出现 `SLF4J: Class path contains multiple SLF4J bindings`

**解决方案**：

1. **移除 Log4j2 依赖**（推荐）：

   ```xml
   <!-- 移除这些依赖 -->
   <dependency>
       <groupId>org.springframework.boot</groupId>
       <artifactId>spring-boot-starter-web</artifactId>
       <exclusions>
           <exclusion>
               <groupId>org.springframework.boot</groupId>
               <artifactId>spring-boot-starter-log4j2</artifactId>
           </exclusion>
       </exclusions>
   </dependency>
   ```

2. **如果业务或三方库仍直接调用 Log4j 2 API（`org.apache.logging.log4j.LogManager`）**：在完成上述排除（同时确保不存在 `log4j-slf4j2-impl` / `log4j-slf4j-impl` 绑定）后，再引入 `log4j-to-slf4j` 将 Log4j 2 API 转发到 SLF4J/Logback（Starter 已自带的 `log4j-over-slf4j` 仅用于 Log4j 1.x，不能解决 Log4j 2 绑定冲突）：

   ```xml
   <!-- 先排除 spring-boot-starter-log4j2 / log4j-slf4j2-impl，再按需桥接 Log4j 2 API -->
   <dependency>
       <groupId>org.apache.logging.log4j</groupId>
       <artifactId>log4j-to-slf4j</artifactId>
   </dependency>
   ```

### 场景2：Apache Commons Logging 冲突

**症状**：

- 日志输出混乱，出现 `commons-logging` 相关异常

**解决方案**：

```xml
<!-- 在引入旧版三方库的依赖中排除 commons-logging（Spring 6 的 spring-core 已使用 spring-jcl，不再传递 commons-logging） -->
<dependency>
    <groupId>commons-beanutils</groupId>
    <artifactId>commons-beanutils</artifactId>
    <exclusions>
        <exclusion>
            <groupId>commons-logging</groupId>
            <artifactId>commons-logging</artifactId>
        </exclusion>
    </exclusions>
</dependency>
```

**或者**，Starter 已经自动处理，无需额外配置。

### 场景3：用户有自定义 logback.xml

**症状**：

- 用户的配置覆盖了 Starter 的配置

**解决方案**：

1. **删除用户的自定义配置**（推荐）：

   ```bash
   rm src/main/resources/logback.xml
   rm src/main/resources/logback-spring.xml
   ```

2. **或者**，修改 Spring 配置的优先级：

   ```yaml
   # application.yml
   logging:
     config: classpath:logback-spring.xml  # 明确指定使用我们的配置
   ```

### 场景4：第三方库使用了其他日志框架

**症状**：

- 某些第三方库的日志无法输出

**解决方案**：

Starter 已经包含了桥接器，自动将其他日志框架桥接到 SLF4J：

- `jcl-over-slf4j` - Apache Commons Logging
- `jul-to-slf4j` - Java Util Logging
- `log4j-over-slf4j` - Log4j

如果仍有问题，检查依赖树：

```bash
mvn dependency:tree | grep log
```

## 最佳实践

### 1. 日志命名

- 优先使用 Lombok `@Slf4j`（完整示例见[快速开始](#快速开始)）；手动声明时统一使用小写 `private static final Logger log = LoggerFactory.getLogger(YourClass.class);`，避免使用大写 `LOGGER`。

### 2. 日志级别使用

```java
// TRACE - 最详细的跟踪信息
log.trace("详细调试信息");

// DEBUG - 开发调试
log.debug("调试：用户ID={}", userId);

// INFO - 重要业务流程
log.info("用户登录成功：username={}", username);

// WARN - 警告，不影响业务
log.warn("用户连续失败登录5次：username={}", username);

// ERROR - 错误，需关注
log.error("用户登录失败：username={}", username, e);
```

### 3. 敏感信息处理

- 生产与共享环境优先启用[日志预设](#日志预设v240)（缺省开启 `password`、`token`、`secret`、`api_key` 四组脱敏），或按需配置 `mimir.boot.log.mask.enabled-patterns`（完整配置与规则表见[敏感信息脱敏](#敏感信息脱敏)）。
- 原日志配置默认不启用任何预置规则，且对象/数组字段值不保证完整保护；记录日志前应避免直接输出明文敏感字段，复合结构须先移除或预先脱敏：

```java
// ❌ 不要直接输出敏感明文
log.info("用户密码：{}", password);
log.info("银行账号：{}", bankAccount);

// ✅ 仅记录必要标识
log.info("用户登录成功：userId={}", userId);
```

### 4. 性能优化

```java
// ❌ 性能问题：即使日志关闭也会执行字符串拼接
log.debug("User: " + user);

// ✅ 推荐：使用占位符
log.debug("User: {}", user);

// ✅ 需要复杂计算时使用 SLF4J 2 Fluent API 延迟求值
log.atDebug()
        .addArgument(() -> expensiveOperation())
        .log("Complex: {}");
```

## 升级和兼容性

### v2.4.0

**可选 JSON 与自定义 XML 的键值对兼容性**

- 默认文本输出不变；JSON 需显式依赖与格式设置。JSON 的 MDC 开始参与脱敏，规则见上方说明。
- 访问日志新增最多九个 SLF4J 键值对。内置文本预设和旧默认 XML 不显示这些字段，但自定义 `%kvp`、logstash `LogstashEncoder` 或 Logback `JsonEncoder` 配置会看到它们，即使没有启用 Mimir JSON；成功终态没有 `errorType`。
- JSON 捕获出口占用保留键 `mimir.log.fields`，业务不要写入该键。其他出口仅看到固定字符串 `[mimir-fields]`，不会展开内部快照。需要过滤时，自定义 logstash 编码器可配置：

```xml
<encoder class="net.logstash.logback.encoder.LogstashEncoder">
    <excludeKeyValueKeyName>mimir.log.fields</excludeKeyValueKeyName>
</encoder>
```

**旧日志配置改为按天滚动（未选择新预设、使用 Starter 自带 `logback-spring.xml` 的应用）**

旧配置此前按月滚动，`maxHistory` 30/60 实际以月计。v2.4.0 修正为按天滚动，保留 30 天（错误日志 60 天），目录结构与文件名格式不变。升级时注意：

- **升级前请备份或确认采集**：Logback 按文件名中的日期清理归档，而按月滚动时同一月目录中的文件名日期往往早于其实际内容。升级后的首次滚动（含按大小滚动）会删除文件名日期在"保留天数 + 1"至"保留天数 + 32"天内的归档，即使其中仍有未满保留期的日志；文件名日期仍在保留期内的遗留归档（如当月目录，以及错误日志的上月目录）也会在文件名日期满保留期时被删除，早于其中最新内容满保留期的时间。请在升级前确认采集端已收集完毕，或先备份内容仍在保留期内的全部月目录，即从"升级日减去保留天数"所在月份到当月（普通日志 30 天、错误日志 60 天分别计算；例如 3 月 1 日升级时，普通日志需备份 1 月至 3 月，错误日志需备份 12 月至 3 月）。
- **更早的遗留归档不会自动清理**：早于"保留天数 + 32 天"的归档不会被删除，也不计入总量上限。请按月目录和文件修改时间（不要按文件名日期）判断，手工清理修改时间早于保留期的归档。
- **需要更长保留期**：建议使用自定义日志配置。改用服务器预设（`logging.config`）也能调整保留期，但会同时改变 root 级别和标准输出路由。

**`MdcUtil.putAll` 改为合并语义**

- 不再清除未出现在输入中的已有键，traceId、spanId 等会保留；同名键被覆盖。
- 输入中的 null 键、null 值和空串值会被跳过，不再写入，也不会清掉原有键。
- 风险示例：线程池任务中用 `putAll(snapshot)` 恢复上下文、却没有在 finally 中清理时，合并语义会把工作线程上一个任务残留的键带入下一个任务。这类用法请改用 `MdcUtil.setContextMap(Map)` 整体替换，或使用 `MdcTasks` 统一传播。

## 技术栈

- **Logback**
- **SLF4J API**
- **Spring Boot**: 3.3.13+
- **Java**: 17+

## 📚 相关文档

- [Mimir Boot 项目主页](../../README.md) - 项目总体说明
- [Mimir Boot Common](../../mimir-boot-common/README.md) - 公共组件说明
- [Mimir Boot Parent](../../mimir-boot-parent/README.md) - 父 POM 说明
- [Mimir Boot Starter Tracing](../mimir-boot-starter-tracing/README.md) - 可选链路追踪启动器（标准 W3C MDC 与异步任务传播）
- [Mimir Boot Starter MyBatis](../mimir-boot-starter-mybatis/README.md) - 持久层启动器（`SQL.JSON` / `SQL.SLOW` 日志生产者）

## 许可证

Apache License 2.0

## 作者

Yggdrasil Labs
