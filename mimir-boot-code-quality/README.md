# Mimir Boot Code Quality

本模块提供 PMD 7.17.0 的 Java 质量规则，资源路径为 `mimir-boot/pmd/main-ruleset.xml` 和 `mimir-boot/pmd/test-ruleset.xml`。它采用 `jar` 打包，不含 Java 类，发布 POM 不声明依赖，不进入 BOM。普通依赖不会引入 PMD。

同一个 jar 还提供独立 Maven 插件入口：从官方 `org.apache.maven.plugins:maven-pmd-plugin:3.28.0` 生成描述符，保留原四个目标，并派生 `test-pmd`、`test-check`、`test-cpd`、`test-cpd-check`，使用 `mimir-quality` 前缀。测试入口将分析根绑定到 Maven 实际测试源码根，并保留测试类路径；所有目标仍复用官方实现。请使用生命周期绑定或完整坐标，不依赖短前缀自动解析。

## 继承 Parent

继承同版本 `mimir-boot-parent` 后执行：

```bash
mvn -Pprecheck verify

# 单独运行，并选中已配置的 execution
mvn io.github.yggdrasil-labs:mimir-boot-code-quality:YOUR_RELEASE_VERSION:check@pmd -Dpmd.skip=false
mvn io.github.yggdrasil-labs:mimir-boot-code-quality:YOUR_RELEASE_VERSION:test-check@test-pmd -Dpmd.skip=false
mvn io.github.yggdrasil-labs:mimir-boot-code-quality:YOUR_RELEASE_VERSION:cpd-check@cpd -Dcpd.skip=false
mvn io.github.yggdrasil-labs:mimir-boot-code-quality:YOUR_RELEASE_VERSION:test-cpd-check@test-cpd -Dcpd.skip=false
```

默认和 `dev`、`prod` 模式跳过两类检查；`precheck`、`ci` 模式运行并逐条报告，默认不因违规失败。设置 `pmd.failOnViolation=true`、`cpd.failOnViolation=true` 可分别阻断。PMD 分析错误是否阻断由 `pmd.skipPmdError` 控制，严格模式应设为 `false`。

XML 报告在 `target/mimir-quality/pmd.xml`（主源码）、`target/mimir-quality/tests/pmd.xml`（测试）、`target/mimir-quality/cpd.xml`（主源码）和 `target/mimir-quality/tests/cpd.xml`（测试）。下游已有官方插件使用各自报告目录；不要将两套插件指向相同位置。开关及已有官方插件的迁移方式见 [Parent 说明](../mimir-boot-parent/README.md#pmdcpd-检查与升级)。

## 只导入 BOM

BOM 不管理插件依赖版本，也不自动启用检查。以下为仅检查主源码的独立接入示例，自行声明官方插件并显式指定规则 jar 版本：

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-pmd-plugin</artifactId>
    <version>3.28.0</version>
    <dependencies>
        <dependency>
            <groupId>io.github.yggdrasil-labs</groupId>
            <artifactId>mimir-boot-code-quality</artifactId>
            <version>YOUR_RELEASE_VERSION</version>
        </dependency>
    </dependencies>
    <configuration>
        <rulesets><ruleset>mimir-boot/pmd/main-ruleset.xml</ruleset></rulesets>
        <targetJdk>17</targetJdk>
        <includeTests>false</includeTests>
        <excludeRoots><excludeRoot>${project.build.directory}/generated-sources</excludeRoot></excludeRoots>
        <linkXRef>false</linkXRef>
        <analysisCache>true</analysisCache>
        <printFailingErrors>true</printFailingErrors>
        <failurePriority>5</failurePriority>
        <minimumTokens>100</minimumTokens>
    </configuration>
    <executions>
        <execution>
            <id>pmd</id>
            <phase>verify</phase>
            <goals><goal>check</goal></goals>
        </execution>
        <execution>
            <id>cpd</id>
            <phase>verify</phase>
            <goals><goal>cpd-check</goal></goals>
        </execution>
    </executions>
</plugin>
```

此例只使用官方插件，插件级参数供其分叉目标共享；报告默认为 `target/pmd.xml`、`target/cpd.xml`。是否跳过或阻断使用官方原生属性自行设置，例如 `-Dpmd.failOnViolation=false -Dcpd.failOnViolation=false`。

## 规则边界与替换

`main-ruleset.xml` 直接定义 51 条生产规则，检查公开类型和方法的 Javadoc、Java 命名和常见坏味道。`CognitiveComplexity` 的 `reportLevel` 为 16、`CyclomaticComplexity` 的方法报告阈值为 15；PMD 从 16 起报告认知复杂度，阈值贴近 Sonar 允许 15 的设置，但不代表两者规则或计算结果全面等价。`AvoidDuplicateLiterals` 仅对长度至少 5、重复达到 3 次的字面量报告，并跳过注解。`UncommentedEmptyMethodBody` 与 `UncommentedEmptyConstructor` 检查空方法体/构造器体内是否有注释；这是方法体内注释检查，与 Javadoc 要求不同，private 构造器默认排除。另启用 `UseTryWithResources`。扫描范围由 Maven 实际源码根决定，支持自定义目录与追加源码根；规则 XML 不过滤路径。默认排除 `target/generated-sources`，CPD 阈值为 100 tokens。

`test-ruleset.xml` 通过 `test-pmd` 入口检查 Maven 实际测试源码根，排除 `target/generated-test-sources`，启用 16 条规则。新增空方法体/构造器体内注释检查和 `UseTryWithResources`；测试规则集不启用 `AvoidDuplicateLiterals` 与复杂度规则。

以下 XPath 规则随原有规则集生效，使用 PMD 7.17.0 的 Java 语法树和类型解析。仓库的严格模式会阻断命中，消费者继续沿用各自的 PMD 失败策略。

| 范围 | 规则 | 检查边界 |
|---|---|---|
| 主源码 | `AvoidPlaceholderParameter` | 补查私有方法和构造器中以 `unused`、`ignored` 开头的形参。仅在声明体内找不到同名变量读取时报告，普通赋值的左值不算读取 |
| 主源码 | `AvoidVolatileReference` | 报告 `volatile` 数组及对象引用，排除基本类型、字符串和基本类型包装类。根据共享状态选择不可变快照、原子操作或锁，单独使用原子引用也不能保护对象内容 |
| 主源码 | `AvoidParameterMonitor` | 报告直接用当前方法或构造器形参加锁的同步块，保留私有监视器 |
| 主源码 | `AvoidClassNameComparison` | 报告 `Class.getName()` 与字符串字面量直接调用 `equals` 的两种方向。可选依赖应在可见的类加载器内解析后比较类型 |
| 主源码 | `AvoidWallClockElapsedTime` | 报告 `System.currentTimeMillis()` 参与数值加减运算的耗时或超时计算；日历时间戳赋值和字符串拼接不受影响，拼接中嵌套的数值运算仍检查。请改用 `System.nanoTime()` |
| 主源码 | `AvoidDirectMdcMutation` | 报告直接调用 `org.slf4j.MDC` 的全部 7 个写方法（`put`/`putCloseable`/`remove`/`clear`/`setContextMap`/`pushByKey`/`popByKey`）及对应方法引用。请改用 `com.yggdrasil.labs.common.util.MdcScope`（无 `common` 依赖的 `starter-tracing` 内部由 `TraceMdcScope` 承载），底层门面与兼容入口须加行级豁免说明 |
| 测试源码 | `AvoidPlaceholderParameter` | 与主源码相同，检查私有测试辅助方法和构造器，排除 lambda 参数和非私有入口 |
| 测试源码 | `AvoidSelfAssertion` | 报告 AssertJ `Assertions.assertThat(x)` 直接对同一变量调用 `isEqualTo`、`isNotEqualTo`、`isSameAs` 或 `isNotSameAs` |
| 测试源码 | `AvoidUnrelatedObjectAssertion` | 报告 AssertJ 对具体类型的值与 `new Object()` 直接做相等或不等断言。验证代理的 `equals` 契约时应实际调用该方法 |
| 测试源码 | `AvoidWallClockElapsedTime` | 报告测试中 `System.currentTimeMillis()` 参与数值加减运算的耗时或超时计算；排除字符串拼接，保留其中嵌套的数值运算检查。请改用 `System.nanoTime()` 或固定 `Clock` |

主、测试源码均以 `AvoidUnusedPrivateParameter` 为规则名运行 PMD 的 `UnusedFormalParameter`，沿用默认私有范围。类、方法、构造器及参数上的通用 `@SuppressWarnings("unused")` 不再跳过形参检查，常量引用和字符串拼接同样适用。按规则名筛选报告时请改用新名称。旧的 `@SuppressWarnings("PMD.UnusedFormalParameter")` 字面量仍生效，常量或表达式形式的旧规则名需迁移至 `PMD.AvoidUnusedPrivateParameter`。

两条形参规则均保留普通 `Serializable` 类的非静态 `private void readObject(ObjectInputStream)` 和 `private void writeObject(ObjectOutputStream)`。此豁免不适用于 `Externalizable` 类或仅方法名相同的重载。补充规则按变量名匹配，嵌套类的同名访问可能遮蔽问题。接口适配可使用 lambda 接收固定签名。必须保留的其他私有回调需注明签名来源，必要时仅对具体规则做局部抑制。

上述规则只检查列出的写法。测试使用 `allSatisfy` 时应保证集合非空，已有独立长度断言的情况不额外要求链式断言。跨语句分析和新代码可靠性评级仍由 SonarCloud 执行。

- 测试断言与声明：`UnnecessaryBooleanAssertion`、`DetachedTestCase`、`SimplifiableTestAssertion`、`JUnit5TestShouldBePackagePrivate`。
- 通用错误与资源管理：`AvoidUnusedPrivateParameter`（基于 `UnusedFormalParameter`）、`UnusedLocalVariable`、`BrokenNullCheck`、`EmptyCatchBlock`、`ImplicitSwitchFallThrough`、`UncommentedEmptyMethodBody`、`UncommentedEmptyConstructor`、`UseTryWithResources`。

Parent 的两个 PMD 执行共用 `pmd.skip` 与 `pmd.failOnViolation`：默认跳过，启用后默认只报告；CPD 的主、测试检查也共用 `cpd.skip` 与 `cpd.failOnViolation`，分别比较各自源码，阈值均为 100 tokens。仅关闭测试检查时，分别将 `test-pmd`、`test-cpd` execution 的 `phase` 设为 `none`。

Javadoc 要求不覆盖构造器、`@Override` 方法、getter/setter、protected 方法、字段及有效可见性非 public 的类型或方法。record 和注解类型本身暂无类型级检查；不核对 `@param` 等标签与签名的一致性、不检查首句或标签描述是否为空，也没有 record 组件命名规则。

替换主源码规则时覆盖独立插件的 `pmd` execution；替换测试规则时覆盖 `test-pmd`。以下为主源码示例：

```xml
<plugin>
    <groupId>io.github.yggdrasil-labs</groupId>
    <artifactId>mimir-boot-code-quality</artifactId>
    <executions>
        <execution>
            <id>pmd</id>
            <configuration>
                <rulesets combine.self="override"><ruleset>config/pmd.xml</ruleset></rulesets>
            </configuration>
        </execution>
    </executions>
</plugin>
```

只使用官方插件时覆盖其 `<rulesets>`。IDE 的 PMD 插件可从本 jar 提取规则文件，或将 jar 加入插件的规则 classpath；IDE 必须支持 PMD 7.17.0 的规则和 XPath，具体接入入口以对应 IDE 插件为准。

## 版本、仓库与构建

Parent 发布时把 `mimir-boot-code-quality.version` 固定为 Parent 的实际版本。下游只可覆盖为**描述符来源版本同为 3.28.0** 的规则制品；跨来源升级必须升级 Parent 与整套质量组件。不支持单独覆盖官方实现版本，也不支持在插件依赖中替换 PMD 版本。

内网镜像需同步 `io.github.yggdrasil-labs:mimir-boot-code-quality`、官方 `org.apache.maven.plugins:maven-pmd-plugin:3.28.0` 及其传递依赖。插件解析使用插件仓库，只有 `<repositories>` 不够；请配置镜像或对应的 `<pluginRepositories>`。

```bash
# 不带 -am 构建其他单模块前，先安装规则制品
./mvnw -pl mimir-boot-code-quality clean install
```

构建会校验官方描述符 SHA-256、来源 POM 元信息与根节点坐标，并检查生成坐标。来源版本与摘要在本模块 POM 中，生成元信息位于 `META-INF/mimir-boot/pmd-source.properties`；升级时必须同步 Parent 官方实现。生成过程保留 Apache LICENSE、NOTICE 并注明修改。主 jar 不包含官方实现类；源码与[Javadoc 说明](./src/main/javadoc/README.md)附件随模块发布。
