import { performance } from 'node:perf_hooks';
import { checkLinks, existingTarget } from './links.mjs';
import { isNavigationExempt, isNavigationRoot } from '../policy.mjs';
import { createCheck } from '../../quality/results.mjs';

export async function checkNavigation({ root, files, policy, linkResult = null }) {
    const startedAt = performance.now();
    const resolvedLinkResult = linkResult || await checkLinks({ root, files, policy });
    if (resolvedLinkResult.check?.status === 'error') {
        return {
            check: createCheck({
                id: 'navigation',
                status: 'error',
                exitCode: 2,
                reason: resolvedLinkResult.check.reason || 'Markdown 文件读取失败，无法验证文档导航',
                durationMs: Math.max(0, Math.round(performance.now() - startedAt)),
            }),
            findings: [],
        };
    }
    const documents = resolvedLinkResult.documents;
    const candidates = new Set(
        documents
            .filter((document) => !isNavigationExempt(document.path, policy))
            .map((document) => document.path),
    );
    if (candidates.size === 0) {
        return {
            check: createCheck({
                id: 'navigation',
                status: 'not_applicable',
                required: false,
                reason: null,
                durationMs: Math.max(0, Math.round(performance.now() - startedAt)),
            }),
            findings: [],
        };
    }

    const incoming = new Map([...candidates].map((candidate) => [candidate, 0]));
    const adjacency = new Map([...candidates].map((candidate) => [candidate, new Set()]));
    const linksBySource = new Map();
    for (const document of documents) {
        linksBySource.set(document.path, document.links);
    }
    for (const document of documents) {
        for (const link of document.links) {
            if (link.href.startsWith('#') || /^(?:[a-z][a-z\d+.-]*:|\/\/)/iu.test(link.href.trim())) {
                continue;
            }
            const target = await existingTarget(root, document.path, link.href);
            if (target.path && incoming.has(target.path)) {
                incoming.set(target.path, incoming.get(target.path) + 1);
                if (adjacency.has(document.path)) {
                    adjacency.get(document.path).add(target.path);
                }
            }
        }
    }

    const reachable = new Set();
    const queue = [...candidates].filter((candidate) => isNavigationRoot(candidate, policy));
    while (queue.length > 0) {
        const current = queue.shift();
        if (reachable.has(current)) {
            continue;
        }
        reachable.add(current);
        for (const next of adjacency.get(current) || []) {
            if (!reachable.has(next)) {
                queue.push(next);
            }
        }
    }

    const findings = [];
    for (const candidate of candidates) {
        if (isNavigationRoot(candidate, policy)) {
            continue;
        }
        if (!reachable.has(candidate)) {
            findings.push({
                severity: 'error',
                rule: 'navigation-unreachable',
                path: candidate,
                line: 1,
                message: `文档未从导航根可达：${candidate}`,
            });
        }
    }
    return {
        check: createCheck({
            id: 'navigation',
            status: findings.length > 0 ? 'failed' : 'passed',
            exitCode: findings.length > 0 ? 1 : 0,
            reason: findings.length > 0 ? '存在未从导航根可达的文档' : null,
            durationMs: Math.max(0, Math.round(performance.now() - startedAt)),
        }),
        findings,
        linksBySource,
    };
}
