import { readFileSync } from 'node:fs';
import path from 'node:path';
import { DOMParser } from '@xmldom/xmldom';
import { projectRoot, writeText } from './runtime.mjs';

const MAVEN_NAMESPACE = 'http://maven.apache.org/POM/4.0.0';
const TEST_STARTER_ARTIFACT = 'mimir-boot-starter-test';

/** 从 mimir-boot-starters/pom.xml 读取 Starter 模块列表，作为全仓唯一事实源。 */
export function readStarterArtifacts(root = projectRoot) {
    const startersPomPath = path.join(root, 'mimir-boot-starters', 'pom.xml');
    const source = readFileSync(startersPomPath, 'utf8');
    const document = new DOMParser({
        onError: (level, message) => {
            if (level === 'error' || level === 'fatalError') {
                throw new Error(`解析 ${startersPomPath} 失败：${message}`);
            }
        },
    }).parseFromString(source, 'application/xml');
    const modules = [];
    for (const node of Array.from(document.getElementsByTagNameNS(MAVEN_NAMESPACE, 'module'))) {
        const name = (node.textContent || '').trim();
        if (name) modules.push(name);
    }
    if (modules.length === 0) {
        throw new Error(`${startersPomPath} 未声明任何 <module>`);
    }
    return modules;
}

export const starterArtifacts = readStarterArtifacts(projectRoot);

function escapeXml(value) {
    return String(value)
        .replaceAll('&', '&amp;')
        .replaceAll('<', '&lt;')
        .replaceAll('>', '&gt;')
        .replaceAll('"', '&quot;')
        .replaceAll("'", '&apos;');
}

function repositoryXml(repositoryDir) {
    return `<repository><id>fixture</id><url>file://${escapeXml(repositoryDir)}</url></repository>`;
}

function pluginRepositoryXml(repositoryDir) {
    return `<pluginRepository><id>fixture</id><url>file://${escapeXml(repositoryDir)}</url></pluginRepository>`;
}

export function createPom(artifact, version = '2.2.2') {
    return `<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>io.github.yggdrasil-labs</groupId>
  <artifactId>${escapeXml(artifact)}</artifactId>
  <version>${escapeXml(version)}</version>
</project>
`;
}

const consumerTest = `package io.github.yggdrasil.labs.fixture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IsolatedConsumerTest {

    @Test
    void startsContextWithPublishedTestDependencies() {
        assertEquals("fixture", new ParentQualityContract().value());
        assertEquals(1225, firstCpdContractSum());
        assertEquals(1225, secondCpdContractSum());
        new ApplicationContextRunner().run(context -> assertTrue(context.isRunning()));
    }

    // 两段相同计算仅用于证明发布 Parent 的测试 CPD 确实扫描并报告重复。
    private int firstCpdContractSum() {
        return java.util.stream.IntStream.of(
                0, 1, 2, 3, 4, 5, 6, 7, 8, 9,
                10, 11, 12, 13, 14, 15, 16, 17, 18, 19,
                20, 21, 22, 23, 24, 25, 26, 27, 28, 29,
                30, 31, 32, 33, 34, 35, 36, 37, 38, 39,
                40, 41, 42, 43, 44, 45, 46, 47, 48, 49).sum();
    }

    private int secondCpdContractSum() {
        return java.util.stream.IntStream.of(
                0, 1, 2, 3, 4, 5, 6, 7, 8, 9,
                10, 11, 12, 13, 14, 15, 16, 17, 18, 19,
                20, 21, 22, 23, 24, 25, 26, 27, 28, 29,
                30, 31, 32, 33, 34, 35, 36, 37, 38, 39,
                40, 41, 42, 43, 44, 45, 46, 47, 48, 49).sum();
    }
}
`;

const lifecycleIntegrationTest = `package io.github.yggdrasil.labs.fixture;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ParentLifecycleIT {

    @Test
    void isExecutedByThePublishedParentFailsafeConfiguration() {
        // 同时作为 PMD 测试扫描及默认只报告契约的已知违规。
        assertTrue(true);
    }
}
`;

const failingIntegrationTest = `package io.github.yggdrasil.labs.fixture;

import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

class AlwaysFailIT {

    @Test
    void alwaysFailsToProveFailsafeIsAnEffectiveGate() {
        fail("intentional consumer gate failure");
    }
}
`;

// 发布 Parent 的生命周期契约需要真实主源码，避免 PMD/CPD 因无输入而空跑。
const consumerMain = `package io.github.yggdrasil.labs.fixture;

/** 发布 Parent 的质量生命周期样例。 */
public final class ParentQualityContract {

    // 保留一个可预测的公开方法注释违规，用于验证发布 Parent 的只报告默认行为。
    public String value() {
        return "fixture";
    }
}
`;

export function renderConsumerPom(revision, repositoryDir, artifacts = starterArtifacts) {
    if (!artifacts.includes(TEST_STARTER_ARTIFACT)) {
        throw new Error(`Starter 清单缺少 ${TEST_STARTER_ARTIFACT}，无法生成消费者测试依赖`);
    }
    const dependencies = [
        ...artifacts.map((artifact) => artifact === TEST_STARTER_ARTIFACT
            ? `        <dependency><groupId>io.github.yggdrasil-labs</groupId><artifactId>${artifact}</artifactId><scope>test</scope></dependency>`
            : `        <dependency><groupId>io.github.yggdrasil-labs</groupId><artifactId>${artifact}</artifactId></dependency>`),
        '        <dependency><groupId>org.apache.rocketmq</groupId><artifactId>rocketmq-spring-boot-starter</artifactId></dependency>',
        '        <dependency><groupId>co.elastic.clients</groupId><artifactId>elasticsearch-java</artifactId></dependency>',
    ].join('\n');
    return `<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>io.github.yggdrasil-labs</groupId>
        <artifactId>mimir-boot-parent</artifactId>
        <version>${escapeXml(revision)}</version>
        <relativePath/>
    </parent>
    <groupId>io.github.yggdrasil-labs.fixture</groupId>
    <artifactId>mimir-suite-consumer</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <repositories>
        ${repositoryXml(repositoryDir)}
    </repositories>
    <pluginRepositories>
        ${pluginRepositoryXml(repositoryDir)}
    </pluginRepositories>
    <build>
        <sourceDirectory>code/main</sourceDirectory>
        <testSourceDirectory>code/tests</testSourceDirectory>
    </build>
    <dependencies>
${dependencies}
    </dependencies>
</project>
`;
}

function bomConsumerPom(revision, repositoryDir) {
    return `<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <groupId>io.github.yggdrasil-labs.fixture</groupId>
    <artifactId>mimir-bom-only-consumer</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <repositories>
        ${repositoryXml(repositoryDir)}
    </repositories>
    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>io.github.yggdrasil-labs</groupId>
                <artifactId>mimir-boot-bom</artifactId>
                <version>${escapeXml(revision)}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>
    <dependencies>
        <dependency>
            <groupId>io.github.yggdrasil-labs</groupId>
            <artifactId>mimir-boot-starter-log</artifactId>
        </dependency>
        <dependency>
            <groupId>org.apache.rocketmq</groupId>
            <artifactId>rocketmq-spring-boot-starter</artifactId>
        </dependency>
        <dependency>
            <groupId>co.elastic.clients</groupId>
            <artifactId>elasticsearch-java</artifactId>
        </dependency>
    </dependencies>
</project>
`;
}

function failureConsumerPom(revision, repositoryDir) {
    return `<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <parent>
        <groupId>io.github.yggdrasil-labs</groupId>
        <artifactId>mimir-boot-parent</artifactId>
        <version>${escapeXml(revision)}</version>
        <relativePath/>
    </parent>
    <groupId>io.github.yggdrasil-labs.fixture</groupId>
    <artifactId>mimir-failure-consumer</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <repositories>
        ${repositoryXml(repositoryDir)}
    </repositories>
    <pluginRepositories>
        ${pluginRepositoryXml(repositoryDir)}
    </pluginRepositories>
    <dependencies>
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <scope>test</scope>
        </dependency>
    </dependencies>
</project>
`;
}

export async function writeConsumerFixture(directory, revision, repositoryDir) {
    await writeText(path.join(directory, 'pom.xml'), renderConsumerPom(revision, repositoryDir));
    await writeText(path.join(directory, 'code/main/io/github/yggdrasil/labs/fixture/ParentQualityContract.java'), consumerMain);
    const testDirectory = path.join(directory, 'code/tests/io/github/yggdrasil/labs/fixture');
    await writeText(path.join(testDirectory, 'IsolatedConsumerTest.java'), consumerTest);
    await writeText(path.join(testDirectory, 'ParentLifecycleIT.java'), lifecycleIntegrationTest);
}

export async function writeBomConsumerFixture(directory, revision, repositoryDir) {
    await writeText(path.join(directory, 'pom.xml'), bomConsumerPom(revision, repositoryDir));
}

export async function writeFailureConsumerFixture(directory, revision, repositoryDir) {
    await writeText(path.join(directory, 'pom.xml'), failureConsumerPom(revision, repositoryDir));
    await writeText(path.join(directory, 'src/test/java/io/github/yggdrasil/labs/fixture/AlwaysFailIT.java'), failingIntegrationTest);
}

export { projectRoot };
