import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { mkdir, mkdtemp, readdir, readFile, rm, writeFile } from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { DOMParser } from '@xmldom/xmldom';
import { parse } from 'acorn';
import { ancestor, make as makeWalker } from 'acorn-walk';
import { analyze } from 'eslint-scope';
import { load as loadYaml } from 'js-yaml';
import { declaredMavenCoordinates, parsePom, recursiveReactorPoms } from '../quality/verify-build-model.mjs';
import { assertFixturePublishedArtifact } from './artifact-contract.mjs';
import { copyThirdPartyMavenCache } from './maven-cache.mjs';
import { readStarterArtifacts, renderConsumerPom, starterArtifacts } from './fixture-consumer.mjs';
import { verifyPublic } from './public.mjs';
import { parsePortalState } from './portal-state.mjs';
import { runMaven as runSigningMaven } from './signing.mjs';
import { backfillMavenCache, finalizeConsumer } from './consumer.mjs';
import { errorExitCode, isTransientMavenTransferFailure, runMavenStage, toolEnvironmentError } from './runtime.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../../../..');
const normalize = (text) => text.split('\n').map((line) => line.trim()).filter(Boolean).join('\n');

function block(source, heading) {
    const lines = source.split('\n');
    const start = lines.indexOf(heading);
    assert.notEqual(start, -1, `缺少工作流块：${heading.trim()}`);
    const indent = heading.search(/\S/u);
    let end = start + 1;
    while (end < lines.length && (!lines[end].trim() || lines[end].search(/\S/u) > indent)) end++;
    return lines.slice(start + 1, end).join('\n');
}

function command(executable, args, env = process.env) {
    return new Promise((resolve, reject) => {
        const child = spawn(executable, args, { cwd: root, env, stdio: 'inherit' });
        child.on('error', (error) => reject(toolEnvironmentError(executable, error)));
        child.on('exit', (code, signal) => code === 0 ? resolve() : reject(new Error(`${executable} exit=${code}, signal=${signal}`)));
    });
}

async function verifyWorkflow(directory) {
    const workflow = await readFile(path.join(root, '.github/workflows/release.yml'), 'utf8');
    const ci = await readFile(path.join(root, '.github/workflows/ci.yml'), 'utf8');
    const shared = 'run: bash scripts/engineering.sh quality --mode full --source worktree --report "${RUNNER_TEMP}/mimir-quality/quality-report.json"';
    assert.ok(block(ci, '  build:').includes(shared), 'CI 必须执行共享完整门禁');
    assert.ok(block(workflow, '  release-consumer-verify:').includes(shared), '发布前必须执行同一完整门禁');
    assert.match(await readFile(path.join(root, 'pom.xml'), 'utf8'), /<waitUntil>published<\/waitUntil>/u);
    const conditions = {
        'verify-maven-central-public': `\${{ always()
          && needs.release-verify.result == 'success'
          && needs['release-consumer-verify'].result == 'success'
          && (needs['publish-maven-central'].result == 'success'
              || (github.event_name == 'workflow_dispatch'
                  && needs['publish-maven-central'].result == 'skipped'
                  && (github.event.inputs.finalize_github_release == 'true'
                      || github.event.inputs.update_dev_version == 'true'))) }}`,
        'create-github-release': `\${{ always()
          && needs.release-verify.result == 'success'
          && needs['release-consumer-verify'].result == 'success'
          && (needs['publish-gpr'].result == 'success' || needs['publish-gpr'].result == 'skipped')
          && (needs['publish-maven-central'].result == 'success' || needs['publish-maven-central'].result == 'skipped')
          && needs['verify-maven-central-public'].result == 'success'
          && (github.event_name != 'workflow_dispatch' || github.event.inputs.finalize_github_release == 'true') }}`,
        'update-dev-version': `\${{ always()
          && needs['release-consumer-verify'].result == 'success'
          && needs['verify-maven-central-public'].result == 'success'
          && ((github.event_name != 'workflow_dispatch'
               && needs['create-github-release'].result == 'success')
              || (github.event_name == 'workflow_dispatch'
                  && github.event.inputs.update_dev_version == 'true'
                  && (github.event.inputs.publish_gpr != 'true'
                      || needs['publish-gpr'].result == 'success')
                  && (github.event.inputs.publish_maven_central != 'true'
                      || needs['publish-maven-central'].result == 'success')
                  && (github.event.inputs.finalize_github_release != 'true'
                      || needs['create-github-release'].result == 'success')
                  && (needs['create-github-release'].result == 'success'
                      || needs['create-github-release'].result == 'skipped'))) }}`,
    };
    for (const [job, expected] of Object.entries(conditions)) {
        const content = block(workflow, `  ${job}:`);
        assert.equal(normalize(block(content, '    if: >-')), normalize(expected), `${job} 发布约束发生变化`);
        if (job !== 'verify-maven-central-public') assert.match(content, /^    needs:.*[ ,]verify-maven-central-public[ ,]/mu);
    }
    const publicJob = block(workflow, '  verify-maven-central-public:');
    assert.doesNotMatch(publicJob, /^\s*continue-on-error:/mu);
    assert.equal(normalize(block(block(publicJob, '      - name: Verify public Maven Central artifacts'), '        run: |')),
        'set -euo pipefail\nbash scripts/engineering.sh public "${VERSION#v}"');
    const publish = block(workflow, '  publish-maven-central:');
    assert.ok(publish.includes('publish_status=${PIPESTATUS[0]}'), '上传失败必须保留 Maven 退出码');
    assert.ok(publish.includes('PORTAL_OBSERVE_OUTCOME:'), '必须保留 Portal 观察结果');
    const observe = block(publish, '      - name: Observe Maven Central deployment');
    assert.match(observe, /^        continue-on-error: true$/mu, 'Portal 必须保持辅助信号');
    const observeCommand = block(observe, '        run: |').split('\n').map((line) => line.replace(/^          /u, '')).join('\n');
    // 执行真实工作流命令；仅替换网络请求，防止契约验证接触发布账户。
    const fixtureCommand = `curl() {
  [[ "$PORTAL_FIXTURE" != timeout ]] || return 28
  while [[ "$#" -gt 1 ]]; do
    if [[ "$1" == --output ]]; then
      printf '{"deploymentState":"PUBLISHING"}\\n' >"$2"
      return 0
    fi
    shift
  done
  return 2
}
export -f curl
${observeCommand}`;
    const env = { ...process.env, RUNNER_TEMP: directory, GITHUB_OUTPUT: path.join(directory, 'portal.output'),
        GITHUB_STEP_SUMMARY: path.join(directory, 'portal.summary'), DEPLOYMENT_ID: '00000000-0000-0000-0000-000000000001',
        MAVEN_CENTRAL_USERNAME: 'fixture', MAVEN_CENTRAL_PASSWORD: 'fixture', PORTAL_FIXTURE: 'PUBLISHING' };
    await command('bash', ['-c', fixtureCommand], env);
    assert.match(await readFile(env.GITHUB_OUTPUT, 'utf8'), /^portal_state=PUBLISHING$/mu);
    await assert.rejects(command('bash', ['-c', fixtureCommand], { ...env, PORTAL_FIXTURE: 'timeout' }));
    assert.equal(parsePortalState('{"deploymentState":"PUBLISHING"}'), 'PUBLISHING');
    for (const value of ['{}', '{"deploymentState":null}', '{"deploymentState":"x\\ninjected=y"}', 'invalid']) assert.throws(() => parsePortalState(value));
}

async function verifyArtifactLayout(directory) {
    const repository = path.join(directory, 'repository');
    const artifactDir = (version) => path.join(repository, 'io/github/yggdrasil-labs/mimir-boot', version);
    for (const version of ['2.2.1', '2.2.1-SNAPSHOT']) {
        await mkdir(artifactDir(version), { recursive: true });
        await writeFile(path.join(artifactDir(version), `mimir-boot-${version}.pom`), '<project/>');
    }
    await assertFixturePublishedArtifact(repository, '2.2.1', 'mimir-boot');
    await assert.rejects(assertFixturePublishedArtifact(repository, '2.2.1', 'missing-pom'));
    await assert.rejects(assertFixturePublishedArtifact(repository, '2.2.1-SNAPSHOT', 'mimir-boot'));
    await writeFile(path.join(artifactDir('2.2.1-SNAPSHOT'), 'maven-metadata.xml'), '<metadata/>');
    await assertFixturePublishedArtifact(repository, '2.2.1-SNAPSHOT', 'mimir-boot');
}

async function verifyMavenCacheFixture(directory) {
    const source = path.join(directory, 'maven-seed');
    const target = path.join(directory, 'maven-target');
    const dependency = path.join(source, 'org/example/dependency/1.0.0');
    const excluded = path.join(source, 'io/github/yggdrasil-labs/mimir-boot/2.2.2');
    await mkdir(dependency, { recursive: true });
    await mkdir(excluded, { recursive: true });
    await writeFile(path.join(dependency, 'dependency-1.0.0.jar'), 'third-party');
    await writeFile(path.join(dependency, 'dependency-1.0.0.jar.sha1'), 'checksum');
    await writeFile(path.join(dependency, '_remote.repositories'), '#NOTE\ndependency-1.0.0.jar>maven-central=\n');
    await writeFile(path.join(dependency, 'dependency-1.0.0.jar.lastUpdated'), 'transient failure');
    await writeFile(path.join(dependency, 'dependency-1.0.0.pom.part'), 'partial');
    await writeFile(path.join(dependency, 'resolver-status.properties'), 'stale failure');
    await writeFile(path.join(source, 'org/example/maven-metadata-maven-central.xml'), '<metadata/>');
    await writeFile(path.join(excluded, 'mimir-boot-2.2.2.jar'), 'must not leak');

    const copied = await copyThirdPartyMavenCache(source, target, { repositoryId: 'central' });
    assert.ok(copied.files > 0, '第三方 Maven 缓存应复制有效制品');
    assert.equal(await readFile(path.join(target, 'org/example/dependency/1.0.0/dependency-1.0.0.jar'), 'utf8'), 'third-party');
    assert.match(await readFile(path.join(target, 'org/example/dependency/1.0.0/_remote.repositories'), 'utf8'), />central=/u);
    await assert.rejects(readFile(path.join(target, 'io/github/yggdrasil-labs/mimir-boot/2.2.2/mimir-boot-2.2.2.jar')));
    await assert.rejects(readFile(path.join(target, 'org/example/dependency/1.0.0/dependency-1.0.0.jar.lastUpdated')));
    await assert.rejects(readFile(path.join(target, 'org/example/dependency/1.0.0/dependency-1.0.0.pom.part')));
    await assert.rejects(readFile(path.join(target, 'org/example/dependency/1.0.0/resolver-status.properties')));
    assert.equal(await readFile(path.join(target, 'org/example/maven-metadata-central.xml'), 'utf8'), '<metadata/>');
    assert.ok(await readFile(path.join(target, 'org/example/maven-metadata-central.xml.sha1'), 'utf8'));

    await writeFile(path.join(dependency, 'dependency-1.0.0.pom'), '<project/>');
    await writeFile(path.join(dependency, '_remote.repositories'), 'dependency-1.0.0.pom>maven-central=\n');
    await copyThirdPartyMavenCache(source, target, { repositoryId: 'central', overwrite: false });
    const mergedMarkers = await readFile(path.join(target, 'org/example/dependency/1.0.0/_remote.repositories'), 'utf8');
    assert.match(mergedMarkers, /dependency-1\.0\.0\.jar>central=/u);
    assert.match(mergedMarkers, /dependency-1\.0\.0\.pom>central=/u, '增量回填必须合并新增制品的来源标记');

    assert.equal(isTransientMavenTransferFailure('Remote host terminated the handshake'), true);
    assert.equal(isTransientMavenTransferFailure('Could not transfer artifact: Connection reset'), true);
    assert.equal(isTransientMavenTransferFailure('Tests run: 1, Failures: 1'), false);
    assert.equal(isTransientMavenTransferFailure('status code: 401'), false);
    assert.equal(isTransientMavenTransferFailure('Could not transfer artifact example:private:jar:1.0.0 from/to central: status code: 401'), false);
    assert.equal(isTransientMavenTransferFailure('Could not find artifact example:missing:jar:1.0.0'), false);
    assert.equal(isTransientMavenTransferFailure('Could not find artifact example:missing:jar:1.0.0 in fixture\nCould not transfer artifact example:missing:jar:1.0.0 from/to central: Remote host terminated the handshake'), true);
}

async function verifyConsumerCacheFlow() {
    const source = await readFile(path.join(root, 'tools/engineering/src/release/consumer.mjs'), 'utf8');
    for (const cache of ['producerCacheDirectory', 'consumerCacheDirectory', 'bomConsumerCacheDirectory', 'failureConsumerCacheDirectory']) {
        assert.ok(source.includes(`backfillMavenCache({ targetDirectory: sharedCacheDirectory, sourceDirectories: [${cache}]`), `${cache} 必须回填到共享缓存`);
    }
}

function verifyTransferClassification() {
    assert.equal(isTransientMavenTransferFailure('Non-resolvable parent POM: Could not transfer artifact example:parent:pom:1.0: Remote host terminated the handshake'), true);
    for (const reason of ['status code: 400', 'status code: 401', 'status code: 403', 'status code: 404', 'Checksum validation failed', 'PKIX path building failed']) {
        assert.equal(isTransientMavenTransferFailure(`Could not transfer artifact example:artifact:jar:1.0: ${reason}`), false, reason);
    }
    assert.equal(isTransientMavenTransferFailure('Could not transfer artifact example:artifact:jar:401: Connection reset'), true);
    assert.equal(isTransientMavenTransferFailure('Non-resolvable parent POM: Could not find artifact example:parent:pom:1.0'), false);
}

async function verifySigningRetry(directory) {
    const executable = path.join(directory, 'maven-retry-fixture');
    await writeFile(executable, '#!/usr/bin/env bash\nif [[ ! -f "$MIMIR_CONTRACT_RETRY_FILE" ]]; then\n  touch "$MIMIR_CONTRACT_RETRY_FILE"\n  echo "Remote host terminated the handshake" >&2\n  exit 1\nfi\n[[ "${1:-}" == "-U" ]]\n', { mode: 0o700 });
    const result = await runSigningMaven(executable, [], 'signing-retry-contract', {
        logsDirectory: path.join(directory, 'signing-retry'),
        env: { MIMIR_CONTRACT_RETRY_FILE: path.join(directory, 'signing-attempt') },
        maxAttempts: 3,
        retryArgs: ['-U'],
    });
    assert.equal(result.attempts, 2, '签名重试必须透传 -U');
}

async function verifyConsumerRecovery(directory) {
    const workDirectory = path.join(directory, 'failed-consumer');
    const cache = path.join(workDirectory, 'stage-cache');
    await mkdir(path.join(cache, 'org/example'), { recursive: true });
    await writeFile(path.join(cache, 'org/example/download.jar'), 'completed-download');
    const shared = path.join(directory, 'shared-cache');
    await backfillMavenCache({ targetDirectory: shared, sourceDirectories: [cache], announce: false });
    assert.equal(await readFile(path.join(shared, 'org/example/download.jar'), 'utf8'), 'completed-download');
    const invalidSeed = path.join(directory, 'seed-is-file');
    await writeFile(invalidSeed, 'not-a-directory');
    const original = new Error('原始 Maven 失败');
    await assert.rejects(async () => {
        try { throw original; } finally {
            await finalizeConsumer({ completed: false, seedCacheDirectory: invalidSeed, cacheDirectories: [cache], externalLogsDirectory: directory, logsDirectory: directory, workDirectory });
        }
    }, (error) => error === original, '回填异常不得覆盖原始失败');
    if (process.env.MIMIR_KEEP_WORKDIR !== '1') await assert.rejects(readFile(path.join(cache, 'org/example/download.jar')), { code: 'ENOENT' });
}

async function verifyMavenRetryFixture(directory) {
    const logsDirectory = path.join(directory, 'maven-retry-logs');
    const attemptFile = path.join(directory, 'maven-retry-attempt');
    const script = `import { readFile, writeFile } from 'node:fs/promises';
const file = process.env.MIMIR_CONTRACT_RETRY_FILE;
const attempt = Number(await readFile(file, 'utf8').catch(() => '0')) + 1;
await writeFile(file, String(attempt));
if (attempt === 1) {
    await new Promise((resolve) => process.stderr.write('Remote host terminated the handshake\\n', resolve));
    process.exitCode = 1;
} else {
    process.stdout.write('retry recovered\\n');
}`;
    const result = await runMavenStage('transient-maven-fixture', [process.execPath, '--input-type=module', '--eval', script], {
        logsDirectory,
        env: { MIMIR_CONTRACT_RETRY_FILE: attemptFile },
        maxAttempts: 3,
    });
    assert.equal(result.attempts, 2);
    assert.match(await readFile(path.join(logsDirectory, 'transient-maven-fixture.attempt-1.log'), 'utf8'), /handshake/u);
    assert.match(await readFile(path.join(logsDirectory, 'transient-maven-fixture.attempt-2.log'), 'utf8'), /retry recovered/u);

    await assert.rejects(runMavenStage('timeout-maven-fixture', [process.execPath, '--eval', 'setTimeout(() => {}, 2000)'], {
        logsDirectory,
        timeoutMs: 50,
    }), /超时/u);
}

async function verifyPublicFixture(directory) {
    const version = '2.2.2';
    const artifactPath = (artifact, extension) => `/io/github/yggdrasil-labs/${artifact}/${version}/${artifact}-${version}.${extension}`;
    const rootPath = artifactPath('mimir-boot', 'pom');
    const pomPath = artifactPath('mimir-boot-starter-web', 'pom');
    const jarPath = artifactPath('mimir-boot-starter-web', 'jar');
    const qualityPomPath = artifactPath('mimir-boot-code-quality', 'pom');
    const qualityJarPath = artifactPath('mimir-boot-code-quality', 'jar');
    const pom = (artifact) => `<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>io.github.yggdrasil-labs</groupId><artifactId>${artifact}</artifactId><version>${version}</version></project>`;
    const content = new Map([[rootPath, pom('mimir-boot')], [pomPath, pom('mimir-boot-starter-web')],
        [qualityPomPath, pom('mimir-boot-code-quality')]]);
    const jarContent = path.join(directory, 'jar-content');
    await mkdir(jarContent);
    await writeFile(path.join(jarContent, 'fixture.txt'), 'fixture');
    const jar = path.join(directory, 'fixture.jar');
    await command('jar', ['--create', '--file', jar, '-C', jarContent, '.']);
    const validJar = await readFile(jar);
    content.set(jarPath, validJar);
    content.set(qualityJarPath, validJar);
    let requests = [];
    let mode = 'normal';
    const server = createServer((request, response) => {
        const requested = new URL(request.url, 'http://127.0.0.1').pathname;
        requests.push(requested);
        const unavailable = requested === jarPath && (mode === 'jar-404-always'
            || mode === 'jar-404-once' && requests.filter((item) => item === jarPath).length === 1);
        if (unavailable || !content.has(requested)) { response.writeHead(404); response.end(); }
        else response.end(content.get(requested));
    });
    await new Promise((resolve, reject) => { server.once('error', reject); server.listen(0, '127.0.0.1', resolve); });
    const run = (attempts) => verifyPublic(version, { MIMIR_MAVEN_CENTRAL_BASE_URL: `http://127.0.0.1:${server.address().port}`,
        MIMIR_PUBLIC_VERIFY_ATTEMPTS: String(attempts), MIMIR_PUBLIC_VERIFY_INTERVAL_SECONDS: '0' });
    try {
        await run(1);
        for (const file of [qualityPomPath, qualityJarPath]) assert.equal(requests.filter((item) => item === file).length, 1);
        for (const invalid of [pom('unexpected-artifact'), '<project>']) {
            content.set(rootPath, invalid);
            await assert.rejects(run(1));
        }
        content.set(rootPath, pom('mimir-boot'));
        content.set(jarPath, 'not a JAR');
        await assert.rejects(run(1));
        content.delete(jarPath);
        await assert.rejects(run(1));
        content.set(jarPath, validJar);
        mode = 'jar-404-once'; requests = [];
        await run(2);
        for (const file of [rootPath, pomPath, jarPath]) assert.equal(requests.filter((item) => item === file).length, 2);
        mode = 'jar-404-always'; requests = [];
        await assert.rejects(run(3));
        for (const file of [rootPath, pomPath, jarPath]) assert.equal(requests.filter((item) => item === file).length, 3);
    } finally {
        server.closeAllConnections();
        await new Promise((resolve, reject) => server.close((error) => error ? reject(error) : resolve()));
    }
}

async function walkFiles(directory, { skipDirectories = new Set() } = {}) {
    const results = [];
    const entries = await readdir(directory, { withFileTypes: true });
    for (const entry of entries) {
        if (entry.isDirectory()) {
            if (skipDirectories.has(entry.name)) continue;
            results.push(...await walkFiles(path.join(directory, entry.name), { skipDirectories }));
        } else if (entry.isFile()) {
            results.push(path.join(directory, entry.name));
        }
    }
    return results;
}

async function verifyToolsRetentionScope() {
    const toolsDir = path.join(root, 'tools');
    const skip = new Set(['node_modules', 'target', '.maven-node']);
    const files = await walkFiles(toolsDir, { skipDirectories: skip });
    const forbiddenDir = /^(?:test|tests|__tests__|spec|specs|fixtures|__fixtures__)$/iu;
    const forbiddenFile = /(?:\.test|\.spec)\.[^./]+$/iu;
    const violations = [];
    for (const file of files) {
        const relative = path.relative(root, file).replaceAll('\\', '/');
        const segments = relative.split('/');
        const baseName = segments.at(-1);
        const dirSegments = segments.slice(0, -1);
        if (forbiddenFile.test(baseName) || dirSegments.some((segment) => forbiddenDir.test(segment))) {
            violations.push(relative);
        }
    }
    assert.equal(
        violations.length,
        0,
        `tools/ 目录禁止保留独立 test/spec 脚本、测试目录或专用 fixture：\n  - ${violations.join('\n  - ')}\n请将功能回归测试放入所属模块 src/test/java，临时验证脚本与 fixture 放入运行时临时目录；准入约束见 tools/engineering/README.md#保留范围。`,
    );
}

// acorn-walk 和 eslint-scope 都只默认遍历 import() 的第一个参数。
const scriptWalker = makeWalker({
    ImportExpression(node, state, visit) {
        visit(node.source, state, 'Expression');
        if (node.options) visit(node.options, state, 'Expression');
    },
});

function assignmentResultUsed(parents) {
    // 逗号、分支和短路表达式的结果可能继续被丢弃，沿父节点找到实际使用位置。
    for (let index = parents.length - 2; index >= 0; index -= 1) {
        const parent = parents[index];
        const child = parents[index + 1];
        if (parent.type === 'SequenceExpression') {
            if (parent.expressions.at(-1) !== child) return false;
        } else if (parent.type === 'ConditionalExpression' && parent.test !== child) continue;
        else if (parent.type === 'LogicalExpression' && parent.right === child) continue;
        else if (parent.type === 'UnaryExpression') return parent.operator !== 'void';
        else if (parent.type === 'ForStatement') return parent.test === child;
        else return parent.type !== 'ExpressionStatement';
    }
    return false;
}

function unusedFunctions(ast) {
    const { scopes } = analyze(ast, {
        ecmaVersion: 2024,
        sourceType: 'module',
        childVisitorKeys: { ImportExpression: ['source', 'options'] },
    });
    const assignments = new Map();
    ancestor(ast, {
        AssignmentExpression(node, _, parents) {
            if (node.operator === '=' && node.left.type === 'Identifier'
                && ['FunctionExpression', 'ArrowFunctionExpression'].includes(node.right.type)) {
                assignments.set(node.left, { node, valueUsed: assignmentResultUsed(parents) });
            }
        },
    }, scriptWalker);
    // 直接导出没有本地读取节点；单独的 export { local as alias } 由作用域分析识别。
    const exported = new Set(ast.body.map((node) => node.declaration).filter(Boolean));
    const unused = [];
    for (const scope of scopes) {
        for (const variable of scope.variables) {
            const definitions = variable.defs.filter(({ type, node }) =>
                type === 'Variable' || (type === 'FunctionName' && node.type === 'FunctionDeclaration'));
            if (!definitions.length || definitions.some(({ node, parent }) => exported.has(node) || exported.has(parent))) continue;
            const functions = [];
            for (const { type, node } of definitions) {
                if (type === 'FunctionName') functions.push(node);
                else if (node.id.type === 'Identifier'
                    && ['FunctionExpression', 'ArrowFunctionExpression'].includes(node.init?.type)) functions.push(node.init);
            }
            const assigned = variable.references.map((ref) => assignments.get(ref.identifier)).filter(Boolean);
            functions.push(...assigned.map(({ node: assignment }) => assignment.right));
            if (functions.length === 0) continue;
            // 只在函数体内自递归，或只给变量重新赋值，都不能证明外部有调用方。
            const outsideDefinition = (id) => functions.every((fn) => id.start < fn.start || id.start >= fn.end);
            const used = variable.references.some((ref) => ref.isRead()
                && outsideDefinition(ref.identifier))
                // 赋值结果被返回、传参或另存时，函数也有定义之外的使用方。
                || assigned.some(({ node: assignment, valueUsed }) => valueUsed && outsideDefinition(assignment.left));
            if (!used) unused.push(definitions[0].name);
        }
    }
    return unused;
}

function stripJavaCommentsPreserveLines(source) {
    let result = '';
    let inLineComment = false;
    let inBlockComment = false;
    let inTextBlock = false;
    let inString = false;
    let inChar = false;
    for (let index = 0; index < source.length; index += 1) {
        const ch = source[index];
        const next = source[index + 1];
        if (inLineComment) {
            if (ch === '\n') {
                inLineComment = false;
                result += '\n';
            } else {
                result += ' ';
            }
        } else if (inBlockComment) {
            if (ch === '*' && next === '/') {
                inBlockComment = false;
                result += '  ';
                index += 1;
            } else {
                result += ch === '\n' ? '\n' : ' ';
            }
        } else if (inTextBlock) {
            if (ch === '\\' && index + 1 < source.length) {
                result += ch + next;
                index += 1;
            } else if (ch === '"' && next === '"' && source[index + 2] === '"') {
                inTextBlock = false;
                result += '"""';
                index += 2;
            } else {
                result += ch;
            }
        } else if (inString) {
            result += ch;
            if (ch === '\\' && index + 1 < source.length) {
                result += next;
                index += 1;
            } else if (ch === '"') {
                inString = false;
            }
        } else if (inChar) {
            result += ch;
            if (ch === '\\' && index + 1 < source.length) {
                result += next;
                index += 1;
            } else if (ch === '\'') {
                inChar = false;
            }
        } else if (ch === '/' && next === '/') {
            inLineComment = true;
            result += '  ';
            index += 1;
        } else if (ch === '/' && next === '*') {
            inBlockComment = true;
            result += '  ';
            index += 1;
        } else if (ch === '"' && next === '"' && source[index + 2] === '"') {
            inTextBlock = true;
            result += '"""';
            index += 2;
        } else {
            if (ch === '"') inString = true;
            else if (ch === '\'') inChar = true;
            result += ch;
        }
    }
    return result;
}

function hasNonEmptyBlockComment(text) {
    for (const match of text.matchAll(/\/\*([\s\S]*?)\*\//gu)) {
        const raw = match[0];
        // Javadoc（/** ... */）属于 API 文档，不作为 @SuppressWarnings 抑制理由。
        if (raw.startsWith('/**')) continue;
        if (/[^\s*]/u.test(match[1])) return true;
    }
    return false;
}

function collectModuleExportsAndImports(ast, file, srcDir) {
    const srcPrefix = srcDir.endsWith(path.sep) ? srcDir : `${srcDir}${path.sep}`;
    const localSpecifiers = [];
    const imports = [];
    const resolveLocalTarget = (sourceValue) => {
        if (typeof sourceValue !== 'string' || !sourceValue.startsWith('.')) return null;
        const target = path.resolve(path.dirname(file), sourceValue);
        return target.startsWith(srcPrefix) ? target : null;
    };
    for (const node of ast.body) {
        if (node.type === 'ExportNamedDeclaration') {
            if (node.source) {
                const target = resolveLocalTarget(node.source.value);
                if (target) {
                    const names = (node.specifiers || []).map((specifier) => specifier.local.name);
                    if (names.length > 0) imports.push({ target, names });
                }
            } else {
                for (const specifier of node.specifiers || []) {
                    if (specifier.local?.name && specifier.exported?.name) {
                        localSpecifiers.push({
                            localName: specifier.local.name,
                            exportedName: specifier.exported.name,
                            node: specifier,
                        });
                    }
                }
            }
        } else if (node.type === 'ExportAllDeclaration' && node.source) {
            const target = resolveLocalTarget(node.source.value);
            if (target) imports.push({ target, names: ['*'] });
        } else if (node.type === 'ImportDeclaration') {
            const target = resolveLocalTarget(node.source.value);
            if (!target) continue;
            const names = [];
            for (const specifier of node.specifiers) {
                if (specifier.type === 'ImportSpecifier') names.push(specifier.imported.name);
                else if (specifier.type === 'ImportNamespaceSpecifier') names.push('*');
                else if (specifier.type === 'ImportDefaultSpecifier') names.push('default');
            }
            imports.push({ target, names });
        }
    }
    ancestor(ast, {
        ImportExpression(node) {
            if (node.source.type === 'Literal') {
                const target = resolveLocalTarget(node.source.value);
                if (target) imports.push({ target, names: ['*'] });
            }
        },
    }, scriptWalker);
    return { localSpecifiers, imports };
}

function deadExportedFunctions(ast, localSpecifiers, importedNames, cliEntries) {
    const { scopes } = analyze(ast, {
        ecmaVersion: 2024,
        sourceType: 'module',
        childVisitorKeys: { ImportExpression: ['source', 'options'] },
    });
    const exportedDecl = new Set(ast.body.map((node) => node.declaration).filter(Boolean));
    const specifierByLocal = new Map();
    for (const spec of localSpecifiers) {
        if (!specifierByLocal.has(spec.localName)) specifierByLocal.set(spec.localName, []);
        specifierByLocal.get(spec.localName).push(spec);
    }
    const dead = [];
    for (const scope of scopes) {
        if (scope.type !== 'module') continue;
        for (const variable of scope.variables) {
            const defs = variable.defs.filter(({ type, node }) =>
                type === 'Variable' || (type === 'FunctionName' && node.type === 'FunctionDeclaration'));
            if (!defs.length) continue;
            const directExport = defs.some(({ node, parent }) => exportedDecl.has(node) || exportedDecl.has(parent));
            const localName = defs[0].name.name;
            const specs = specifierByLocal.get(localName) || [];
            if (!directExport && specs.length === 0) continue;
            const exportedAliases = directExport
                ? [localName, ...specs.map((spec) => spec.exportedName)]
                : specs.map((spec) => spec.exportedName);
            if (importedNames.has('*') || exportedAliases.some((name) => cliEntries.has(name) || importedNames.has(name))) continue;
            const fns = [];
            for (const { type, node } of defs) {
                if (type === 'FunctionName') fns.push(node);
                else if (['FunctionExpression', 'ArrowFunctionExpression'].includes(node.init?.type)) fns.push(node.init);
            }
            if (!fns.length) continue;
            const outside = (id) => fns.every((fn) => id.start < fn.start || id.start >= fn.end);
            const insideExportSpec = (id) => specs.some(({ node: spec }) => id.start >= spec.start && id.end <= spec.end);
            const readLocally = variable.references.some((ref) =>
                ref.isRead() && outside(ref.identifier) && !insideExportSpec(ref.identifier));
            if (!readLocally) dead.push(defs[0].name);
        }
    }
    return dead;
}

async function verifyEngineeringScripts() {
    const srcDir = path.join(root, 'tools', 'engineering', 'src');
    const files = (await walkFiles(srcDir)).filter((file) => file.endsWith('.mjs'));
    const violations = [];
    const unused = [];
    const parsedFiles = [];
    const importedByTarget = new Map();
    const cliEntryExports = new Set(['verifyContracts', 'runDocsCheck', 'runJavaQuality', 'runQuality', 'verifyBuildModel']);

    // 加号两侧任一表达式明确为字符串时属于拼接，仍逐层检查其内部的数值运算。
    function isString(node) {
        return (node.type === 'Literal' && typeof node.value === 'string')
            || node.type === 'TemplateLiteral'
            || (node.type === 'CallExpression' && node.callee.name === 'String')
            || (node.type === 'BinaryExpression' && node.operator === '+' && (isString(node.left) || isString(node.right)));
    }

    for (const file of files) {
        const relative = path.relative(root, file).replaceAll(/\\/gu, '/');
        const source = await readFile(file, 'utf8');
        const ast = parse(source, { ecmaVersion: 'latest', sourceType: 'module', locations: true, ranges: true });
        const { localSpecifiers, imports } = collectModuleExportsAndImports(ast, file, srcDir);
        parsedFiles.push({ file, relative, ast, localSpecifiers });
        for (const entry of imports) {
            if (!importedByTarget.has(entry.target)) importedByTarget.set(entry.target, new Set());
            const bucket = importedByTarget.get(entry.target);
            for (const name of entry.names) bucket.add(name);
        }
        for (const id of unusedFunctions(ast)) unused.push(`${relative}:${id.loc.start.line}: ${id.name}`);
        ancestor(ast, {
            CallExpression(node, _, parents) {
                const method = node.callee;
                if (method.type !== 'MemberExpression' || method.object.name !== 'Date'
                    || (method.computed ? method.property.value : method.property.name) !== 'now') return;
                for (let index = parents.length - 2; index >= 0; index -= 1) {
                    const parent = parents[index];
                    if (parent.type !== 'BinaryExpression') break;
                    if (parent.operator === '-' || (parent.operator === '+' && !isString(parent))) {
                        violations.push(`${relative}:${node.loc.start.line}: ${source.slice(parent.start, parent.end)}`);
                        break;
                    }
                }
            },
        }, scriptWalker);
    }
    for (const { file, relative, ast, localSpecifiers } of parsedFiles) {
        const importedNames = importedByTarget.get(path.resolve(file)) || new Set();
        for (const id of deadExportedFunctions(ast, localSpecifiers, importedNames, cliEntryExports)) {
            unused.push(`${relative}:${id.loc.start.line}: export ${id.name}`);
        }
    }
    assert.equal(unused.length, 0, `工程脚本存在未引用的内部或导出函数：\n  - ${unused.join('\n  - ')}`);
    assert.equal(
        violations.length,
        0,
        `检测到使用墙钟 Date.now 参与耗时或超时运算：\n  - ${violations.join('\n  - ')}\n请改用 node:perf_hooks 中的 performance.now() 计算 durationMs 或超时截止时间；运行 ID 请复用 src/quality/results.mjs 的 createRunId。`,
    );
}

async function verifyStarterInventoryContracts() {
    const mavenNs = 'http://maven.apache.org/POM/4.0.0';
    const declared = readStarterArtifacts(root);
    assert.ok(declared.length > 0, 'mimir-boot-starters/pom.xml 未声明任何 Starter');
    assert.equal(new Set(declared).size, declared.length, `mimir-boot-starters/pom.xml 存在重复模块：${declared.join(', ')}`);
    assert.deepEqual(
        starterArtifacts,
        declared,
        'fixture-consumer.mjs 导出的 starterArtifacts 必须与 mimir-boot-starters/pom.xml 的 <modules> 完全一致',
    );

    const bomPath = path.join(root, 'mimir-boot-bom', 'pom.xml');
    const bomDoc = new DOMParser({
        onError: (level, message) => {
            if (level === 'error' || level === 'fatalError') throw new Error(`解析 ${bomPath} 失败：${message}`);
        },
    }).parseFromString(await readFile(bomPath, 'utf8'), 'application/xml');
    const bomArtifacts = new Set();
    const management = bomDoc.getElementsByTagNameNS(mavenNs, 'dependencyManagement')[0];
    assert.ok(management, 'mimir-boot-bom/pom.xml 缺少 <dependencyManagement>');
    for (const dep of Array.from(management.getElementsByTagNameNS(mavenNs, 'dependency'))) {
        const groupId = dep.getElementsByTagNameNS(mavenNs, 'groupId')[0]?.textContent?.trim();
        const artifactId = dep.getElementsByTagNameNS(mavenNs, 'artifactId')[0]?.textContent?.trim();
        if (groupId === 'io.github.yggdrasil-labs' && artifactId) bomArtifacts.add(artifactId);
    }
    const missingInBom = ['mimir-boot-common', ...declared].filter((artifact) => !bomArtifacts.has(artifact));
    assert.equal(
        missingInBom.length,
        0,
        `以下模块未在 mimir-boot-bom/pom.xml 的 <dependencyManagement> 登记：${missingInBom.join(', ')}。请在 mimir-boot-bom/pom.xml 补齐坐标管理（见 docs/engineering/new-starter.md）。`,
    );

    for (const artifact of declared) {
        const moduleDir = path.join(root, 'mimir-boot-starters', artifact);
        const pomPath = path.join(moduleDir, 'pom.xml');
        const pomText = await readFile(pomPath, 'utf8');
        for (const requiredProp of [
            '<pmd.failOnViolation>true</pmd.failOnViolation>',
            '<cpd.failOnViolation>true</cpd.failOnViolation>',
            '<pmd.skipPmdError>false</pmd.skipPmdError>',
        ]) {
            assert.ok(
                pomText.includes(requiredProp),
                `mimir-boot-starters/${artifact}/pom.xml 缺少严格质量配置 ${requiredProp}（见 docs/engineering/new-starter.md）。`,
            );
        }
        const testSrcDir = path.join(moduleDir, 'src', 'test', 'java');
        const testFiles = await walkFiles(testSrcDir);
        assert.ok(
            testFiles.some((file) => file.endsWith('ArchitectureTest.java')),
            `mimir-boot-starters/${artifact}/src/test/java 缺少 *ArchitectureTest.java 依赖方向与包循环测试（见 docs/engineering/new-starter.md）。`,
        );
    }

    const rootPomModel = parsePom(await readFile(path.join(root, 'pom.xml'), 'utf8'));
    const revision = childText(
        Array.from(rootPomModel.getElementsByTagNameNS(mavenNs, 'properties'))[0],
        'revision',
        mavenNs,
    );
    assert.ok(revision, '根 pom.xml 缺少 <revision>');
    const reorderedPom = renderConsumerPom(revision, '/tmp/repo', ['mimir-boot-starter-test', 'mimir-boot-starter-web']);
    assert.ok(
        reorderedPom.includes('<artifactId>mimir-boot-starter-test</artifactId><scope>test</scope>'),
        'renderConsumerPom 必须按制品身份为 mimir-boot-starter-test 赋予 test scope，不依赖清单末项顺序',
    );
    assert.ok(
        reorderedPom.includes('<artifactId>mimir-boot-starter-web</artifactId></dependency>'),
        'renderConsumerPom 必须将非测试 Starter 保持为默认 compile scope',
    );
}

function parseXmlDocument(xmlText, filePath) {
    return new DOMParser({
        onError: (level, message) => {
            if (level === 'error' || level === 'fatalError') throw new Error(`解析 ${filePath} 失败：${message}`);
        },
    }).parseFromString(xmlText, 'application/xml');
}

function childText(element, tagName, namespace) {
    for (const child of Array.from(element.childNodes)) {
        if (child.nodeType === 1 && child.localName === tagName && (!namespace || child.namespaceURI === namespace)) {
            return (child.textContent || '').trim();
        }
    }
    return '';
}

function resolveVersionProperty(rawVersion, properties) {
    const match = rawVersion.match(/^\$\{([^}]+)\}$/u);
    if (match && properties.has(match[1])) return properties.get(match[1]);
    return rawVersion;
}

async function verifyDependabotMavenIgnores(rootPomPath) {
    const config = loadYaml(await readFile(path.join(root, '.github', 'dependabot.yml'), 'utf8'));
    const ignores = config.updates
        .filter((update) => update['package-ecosystem'] === 'maven')
        .flatMap((update) => update.ignore ?? []);
    const declared = new Set();
    for (const pom of await recursiveReactorPoms(rootPomPath)) {
        const model = parsePom(await readFile(pom, 'utf8'));
        for (const coordinate of declaredMavenCoordinates(model)) declared.add(coordinate);
    }
    for (const rule of ignores) {
        const name = rule['dependency-name'];
        assert.ok(typeof name === 'string' && name.trim(), '.github/dependabot.yml 的 Maven ignore 条目必须填写 dependency-name');
    }
    const stale = ignores.map((rule) => rule['dependency-name'])
        .filter((name) => !name.includes('*') && !declared.has(name));
    assert.equal(
        stale.length,
        0,
        `.github/dependabot.yml 的 Maven ignore 坐标未在 Reactor POM 中声明：${stale.join(', ')}。请对照 mimir-boot-bom/pom.xml、mimir-boot-parent/pom.xml 或模块 POM 更新 dependency-name，已移除或交由上游 BOM 管理的坐标请删除对应的精确忽略项。`,
    );
    return ignores;
}

async function verifyBomCompatibilityContracts() {
    const mavenNs = 'http://maven.apache.org/POM/4.0.0';
    const rootPomPath = path.join(root, 'pom.xml');
    const bomPath = path.join(root, 'mimir-boot-bom', 'pom.xml');
    const rootDoc = parseXmlDocument(await readFile(rootPomPath, 'utf8'), rootPomPath);
    const bomDoc = parseXmlDocument(await readFile(bomPath, 'utf8'), bomPath);
    const rootProps = new Map();
    const rootPropsEl = rootDoc.getElementsByTagNameNS(mavenNs, 'properties')[0];
    if (rootPropsEl) {
        for (const node of Array.from(rootPropsEl.childNodes)) {
            if (node.nodeType === 1 && node.localName) rootProps.set(node.localName, (node.textContent || '').trim());
        }
    }
    const bomProps = new Map(rootProps);
    const bomPropsEl = bomDoc.getElementsByTagNameNS(mavenNs, 'properties')[0];
    if (bomPropsEl) {
        for (const node of Array.from(bomPropsEl.childNodes)) {
            if (node.nodeType === 1 && node.localName) bomProps.set(node.localName, (node.textContent || '').trim());
        }
    }
    const management = bomDoc.getElementsByTagNameNS(mavenNs, 'dependencyManagement')[0];
    assert.ok(management, 'mimir-boot-bom/pom.xml 缺少 <dependencyManagement>');
    const managed = new Map();
    for (const dep of Array.from(management.getElementsByTagNameNS(mavenNs, 'dependency'))) {
        const groupId = childText(dep, 'groupId', mavenNs);
        const artifactId = childText(dep, 'artifactId', mavenNs);
        if (!groupId || !artifactId) continue;
        const version = resolveVersionProperty(childText(dep, 'version', mavenNs), bomProps);
        const exclusions = [];
        for (const ex of Array.from(dep.getElementsByTagNameNS(mavenNs, 'exclusion'))) {
            exclusions.push(`${childText(ex, 'groupId', mavenNs)}:${childText(ex, 'artifactId', mavenNs)}`);
        }
        managed.set(`${groupId}:${artifactId}`, { version, exclusions });
    }

    const forbiddenOverrides = [];
    for (const coord of managed.keys()) {
        if (coord.startsWith('org.mongodb:mongodb-driver-')
            || coord === 'co.elastic.clients:elasticsearch-java'
            || coord === 'org.elasticsearch.client:elasticsearch-java') {
            forbiddenOverrides.push(coord);
        }
    }
    assert.equal(
        forbiddenOverrides.length,
        0,
        `mimir-boot-bom/pom.xml 不得单项覆盖已交回 Spring Boot BOM 管理的驱动/客户端族：${forbiddenOverrides.join(', ')}。请移除覆盖并交由 Spring Boot BOM 管理（见 mimir-boot-bom/README.md）。`,
    );

    const pairedFamilies = [
        { groupId: 'com.squareup.okhttp3', artifacts: ['okhttp-bom', 'okhttp', 'okhttp-jvm'] },
        { groupId: 'org.apache.curator', artifacts: ['curator-framework', 'curator-recipes'] },
        { groupId: 'org.slf4j', artifacts: ['slf4j-api', 'jcl-over-slf4j', 'jul-to-slf4j', 'log4j-over-slf4j'] },
        { groupId: 'org.apache.poi', artifacts: ['poi', 'poi-ooxml'] },
        { groupId: 'org.mapstruct', artifacts: ['mapstruct', 'mapstruct-processor'] },
        { groupId: 'io.jsonwebtoken', artifacts: ['jjwt-api', 'jjwt-impl', 'jjwt-jackson'] },
        { groupId: 'org.redisson', artifacts: ['redisson-spring-boot-starter', 'redisson-spring-data-33'] },
    ];
    for (const family of pairedFamilies) {
        const entries = family.artifacts.map((artifact) => {
            const coord = `${family.groupId}:${artifact}`;
            const entry = managed.get(coord);
            assert.ok(
                entry,
                `mimir-boot-bom/pom.xml 缺少配套坐标 ${coord}；同族坐标 [${family.artifacts.join(', ')}] 必须成套管理并保持同版（见 mimir-boot-bom/README.md）。`,
            );
            return { coord, version: entry.version };
        });
        const versions = new Set(entries.map((item) => item.version));
        assert.equal(
            versions.size,
            1,
            `mimir-boot-bom/pom.xml 配套坐标族 ${family.groupId} 版本不一致：${entries.map((i) => `${i.coord}=${i.version}`).join(', ')}。请复用同一版本属性。`,
        );
    }
    const redissonStarter = managed.get('org.redisson:redisson-spring-boot-starter');
    assert.ok(
        redissonStarter.exclusions.includes('org.redisson:redisson-spring-data-35'),
        'mimir-boot-bom/pom.xml 中的 org.redisson:redisson-spring-boot-starter 必须排除 org.redisson:redisson-spring-data-35，以匹配 Boot 3.3 的 Spring Data 3.3 适配器（见 mimir-boot-bom/README.md）。',
    );

    const ignores = await verifyDependabotMavenIgnores(rootPomPath);
    const bootVersion = rootProps.get('spring.boot.version') || '';
    const springdocVersion = bomProps.get('springdoc.version') || '';
    if (bootVersion.startsWith('3.3.')) {
        assert.ok(
            springdocVersion.startsWith('2.6.'),
            `Spring Boot 基线为 ${bootVersion}，但 mimir-boot-bom/pom.xml 的 springdoc.version=${springdocVersion} 不是兼容的 2.6.x 系列；请恢复为 2.6.x（见 mimir-boot-bom/README.md#springdoc-与-boot-兼容边界）。`,
        );
        assert.ok(
            ignores.some((rule) => rule['dependency-name'] === 'org.springdoc:springdoc-openapi-starter-webmvc-ui'
                && rule['update-types']?.includes('version-update:semver-minor')),
            '.github/dependabot.yml 必须保留对 org.springdoc:springdoc-openapi-starter-webmvc-ui 的 version-update:semver-minor 忽略规则（见 mimir-boot-bom/README.md#springdoc-与-boot-兼容边界）。',
        );
    }

    await verifyBomSupportTierDocs(rootPomPath, managed);
}

async function verifyBomSupportTierDocs(rootPomPath, managed) {
    const mavenNs = 'http://maven.apache.org/POM/4.0.0';
    const reactorConsumers = new Set();
    for (const pom of await recursiveReactorPoms(rootPomPath)) {
        if (path.relative(root, pom).replaceAll('\\', '/') === 'mimir-boot-bom/pom.xml') continue;
        const doc = parseXmlDocument(await readFile(pom, 'utf8'), pom);
        const sections = [doc.documentElement, ...Array.from(doc.getElementsByTagNameNS(mavenNs, 'profile'))];
        for (const section of sections) {
            const depsEl = Array.from(section.childNodes).find(
                (node) => node.nodeType === 1 && node.localName === 'dependencies' && node.namespaceURI === mavenNs,
            );
            if (!depsEl) continue;
            for (const dep of Array.from(depsEl.getElementsByTagNameNS(mavenNs, 'dependency'))) {
                const groupId = childText(dep, 'groupId', mavenNs);
                const artifactId = childText(dep, 'artifactId', mavenNs);
                if (groupId && artifactId) reactorConsumers.add(`${groupId}:${artifactId}`);
            }
        }
    }
    const expectedVerified = [...managed.keys()].filter((coord) => reactorConsumers.has(coord)).sort();
    const expectedManagedOnly = [...managed.keys()].filter((coord) => !reactorConsumers.has(coord)).sort();
    const readme = await readFile(path.join(root, 'mimir-boot-bom/README.md'), 'utf8');
    const parseSection = (headingPrefix) => {
        const headingRegex = new RegExp(`^### ${headingPrefix}（(\\d+) 项）\\r?$`, 'mu');
        const match = readme.match(headingRegex);
        assert.ok(match, `mimir-boot-bom/README.md 缺少“### ${headingPrefix}（N 项）”标题`);
        const declaredCount = Number(match[1]);
        const afterHeading = readme.slice(match.index + match[0].length);
        const nextSection = afterHeading.search(/^#{2,3}\s/mu);
        const body = nextSection >= 0 ? afterHeading.slice(0, nextSection) : afterHeading;
        const coords = [];
        for (const line of body.split(/\r?\n/u)) {
            if (!line.startsWith('|')) continue;
            const coordMatch = line.match(/^\|\s*[^|]+\|\s*`([^`]+:[^`]+)`/u);
            if (coordMatch) coords.push(coordMatch[1]);
        }
        assert.equal(declaredCount, coords.length, `mimir-boot-bom/README.md 的“${headingPrefix}”标题计数（${declaredCount}）与表行数（${coords.length}）不一致`);
        return coords.sort();
    };
    assert.deepEqual(
        parseSection('已验证'),
        expectedVerified,
        'mimir-boot-bom/README.md 的“已验证”坐标列表与 mimir-boot-bom/pom.xml 及 Reactor 直接消费集合不一致',
    );
    assert.deepEqual(
        parseSection('仅管理'),
        expectedManagedOnly,
        'mimir-boot-bom/README.md 的“仅管理”坐标列表与 mimir-boot-bom/pom.xml 不一致',
    );
}

function parseRulesetSummary(xmlText, filePath) {
    const doc = parseXmlDocument(xmlText, filePath);
    const rules = Array.from(doc.getElementsByTagName('rule'));
    const xpathNames = [];
    for (const rule of rules) {
        if (rule.getAttribute('class') === 'net.sourceforge.pmd.lang.rule.xpath.XPathRule') {
            const name = rule.getAttribute('name');
            if (name) xpathNames.push(name);
        }
    }
    return { total: rules.length, xpathNames: xpathNames.sort() };
}

async function verifyCodeQualityRulesetDocsContract() {
    const mainXmlPath = path.join(root, 'mimir-boot-code-quality/src/main/resources/mimir-boot/pmd/main-ruleset.xml');
    const testXmlPath = path.join(root, 'mimir-boot-code-quality/src/main/resources/mimir-boot/pmd/test-ruleset.xml');
    const readmePath = path.join(root, 'mimir-boot-code-quality/README.md');
    const archPath = path.join(root, 'docs/design-docs/arch-code-quality-toolchain.md');
    const mainSummary = parseRulesetSummary(await readFile(mainXmlPath, 'utf8'), mainXmlPath);
    const testSummary = parseRulesetSummary(await readFile(testXmlPath, 'utf8'), testXmlPath);
    const totalXPath = mainSummary.xpathNames.length + testSummary.xpathNames.length;
    const readme = await readFile(readmePath, 'utf8');
    const archDoc = await readFile(archPath, 'utf8');

    assert.ok(
        readme.includes(`直接定义 ${mainSummary.total} 条生产规则`),
        `mimir-boot-code-quality/README.md 中的生产规则数与 main-ruleset.xml 不一致：应为“直接定义 ${mainSummary.total} 条生产规则”。请同步更新该文件。`,
    );
    assert.ok(
        readme.includes(`启用 ${testSummary.total} 条规则`),
        `mimir-boot-code-quality/README.md 中的测试规则数与 test-ruleset.xml 不一致：应为“启用 ${testSummary.total} 条规则”。请同步更新该文件。`,
    );
    const docMainXPath = Array.from(readme.matchAll(/^\|\s*主源码\s*\|\s*`([^`]+)`\s*\|/gmu), (m) => m[1]).sort();
    const docTestXPath = Array.from(readme.matchAll(/^\|\s*测试源码\s*\|\s*`([^`]+)`\s*\|/gmu), (m) => m[1]).sort();
    assert.deepEqual(
        docMainXPath,
        mainSummary.xpathNames,
        `mimir-boot-code-quality/README.md 主源码 XPath 规则表与 main-ruleset.xml 不一致；文档=${JSON.stringify(docMainXPath)}，XML=${JSON.stringify(mainSummary.xpathNames)}。请同步更新表格。`,
    );
    assert.deepEqual(
        docTestXPath,
        testSummary.xpathNames,
        `mimir-boot-code-quality/README.md 测试源码 XPath 规则表与 test-ruleset.xml 不一致；文档=${JSON.stringify(docTestXPath)}，XML=${JSON.stringify(testSummary.xpathNames)}。请同步更新表格。`,
    );
    assert.ok(
        archDoc.includes(`主源码使用 ${mainSummary.total} 条生产规则，测试使用 ${testSummary.total} 条测试规则`),
        `docs/design-docs/arch-code-quality-toolchain.md 规则总数与 XML 不一致：应为“主源码使用 ${mainSummary.total} 条生产规则，测试使用 ${testSummary.total} 条测试规则”。请同步更新该文件。`,
    );
    assert.ok(
        archDoc.includes(`其中 ${totalXPath} 条 XPath 规则`),
        `docs/design-docs/arch-code-quality-toolchain.md 中的 XPath 规则总数与 XML 不一致：应为“其中 ${totalXPath} 条 XPath 规则”。请同步更新该文件。`,
    );
}

async function verifyProductionSuppressionRationale() {
    const starterDirs = readStarterArtifacts(root).map((artifact) => path.join(root, 'mimir-boot-starters', artifact, 'src', 'main', 'java'));
    const roots = [path.join(root, 'mimir-boot-common', 'src', 'main', 'java'), ...starterDirs];
    const violations = [];
    for (const srcRoot of roots) {
        let javaFiles = [];
        try {
            javaFiles = (await walkFiles(srcRoot)).filter((file) => file.endsWith('.java'));
        } catch {
            continue;
        }
        for (const file of javaFiles) {
            const relative = path.relative(root, file).replaceAll('\\', '/');
            const rawSource = await readFile(file, 'utf8');
            const lines = rawSource.split(/\r?\n/u);
            const codeLines = stripJavaCommentsPreserveLines(rawSource).split(/\r?\n/u);
            for (let index = 0; index < codeLines.length; index += 1) {
                if (!codeLines[index].includes('@SuppressWarnings')) continue;
                let end = index;
                let codeAnnotation = codeLines[index];
                let rawAnnotation = lines[index];
                while (end < codeLines.length && !codeLines[end].includes(')')) {
                    end += 1;
                    if (end < codeLines.length) {
                        codeAnnotation += `\n${codeLines[end]}`;
                        rawAnnotation += `\n${lines[end]}`;
                    }
                }
                const tokens = Array.from(codeAnnotation.matchAll(/"([^"]+)"/gu), (m) => m[1]);
                const broad = tokens.filter((token) => token.toLowerCase() === 'all' || token === 'PMD');
                if (broad.length > 0) {
                    violations.push(`${relative}:${index + 1}: 禁止使用广谱抑制 ${JSON.stringify(broad)}，请缩小到具体规则或修复根因`);
                    continue;
                }
                const requiresReason = tokens.some((token) => token.startsWith('PMD.') || token.startsWith('java:S'));
                if (!requiresReason) continue;
                let hasComment = /\/\/\s*\S+/u.test(rawAnnotation) || hasNonEmptyBlockComment(rawAnnotation);
                if (!hasComment) {
                    let cursor = index - 1;
                    while (cursor >= 0 && (codeLines[cursor].trim().startsWith('@') || lines[cursor].trim() === '')) cursor -= 1;
                    if (cursor >= 0) {
                        const prevTrimmed = lines[cursor].trim();
                        if (/^\/\/\s*\S+/u.test(prevTrimmed)) {
                            hasComment = true;
                        } else if (prevTrimmed.endsWith('*/')) {
                            let blockStart = cursor;
                            while (blockStart >= 0 && !lines[blockStart].includes('/*')) blockStart -= 1;
                            if (blockStart >= 0) {
                                hasComment = hasNonEmptyBlockComment(lines.slice(blockStart, cursor + 1).join('\n'));
                            }
                        }
                    }
                }
                if (!hasComment) {
                    violations.push(`${relative}:${index + 1}: @SuppressWarnings(${tokens.join(', ')}) 缺少原因注释`);
                }
            }
        }
    }
    assert.equal(
        violations.length,
        0,
        `生产源码存在不合规的 @SuppressWarnings 抑制：\n  - ${violations.join('\n  - ')}\n请优先修复根因；确需保留时在注解同行或紧邻上方用 // 注明原因（见 docs/standards/reliability.md）。`,
    );
}

export async function verifyContracts() {
    const directory = await mkdtemp(path.join(os.tmpdir(), 'mimir-release-contracts-'));
    try {
        await verifyToolsRetentionScope();
        await verifyEngineeringScripts();
        await verifyStarterInventoryContracts();
        await verifyBomCompatibilityContracts();
        await verifyCodeQualityRulesetDocsContract();
        await verifyProductionSuppressionRationale();
        await verifyWorkflow(directory);
        await verifyArtifactLayout(directory);
        await verifyConsumerCacheFlow();
        await verifyConsumerRecovery(directory);
        verifyTransferClassification();
        await verifySigningRetry(directory);
        await verifyMavenCacheFixture(directory);
        await verifyMavenRetryFixture(directory);
        await verifyPublicFixture(directory);
        process.stdout.write('工程准入、脚本函数引用、单调时钟、Starter 清单、BOM 兼容、Dependabot 坐标、PMD 文档一致性、抑制理由、发布工作流、制品目录、Portal 观察和公开制品重试契约均通过。\n');
    } finally {
        await rm(directory, { recursive: true, force: true });
    }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    try { await verifyContracts(); }
    catch (error) {
        process.stderr.write(`发布契约验证失败：${error.stack}\n`);
        process.exitCode = errorExitCode(error, 1);
    }
}
