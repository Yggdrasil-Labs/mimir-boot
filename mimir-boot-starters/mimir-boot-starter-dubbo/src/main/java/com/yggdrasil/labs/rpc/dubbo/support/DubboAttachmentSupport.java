package com.yggdrasil.labs.rpc.dubbo.support;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.RpcInvocation;

/** Dubbo 调用附件快照与并发安全的大小写不敏感覆写/移除辅助工具。 */
public final class DubboAttachmentSupport {

    private static final int RPC_ATTACHMENT_LOCK_STRIPES = 64;
    private static final Object[] RPC_ATTACHMENT_LOCKS = createAttachmentLocks();

    private DubboAttachmentSupport() {
        // 工具类，禁止实例化
    }

    private static Object[] createAttachmentLocks() {
        Object[] locks = new Object[RPC_ATTACHMENT_LOCK_STRIPES];
        for (int index = 0; index < locks.length; index++) {
            locks[index] = new Object();
        }
        return locks;
    }

    private static Object attachmentLockFor(RpcInvocation rpcInvocation) {
        int hash = System.identityHashCode(rpcInvocation);
        return RPC_ATTACHMENT_LOCKS[(hash ^ (hash >>> 16)) & (RPC_ATTACHMENT_LOCK_STRIPES - 1)];
    }

    /**
     * 获取调用附件的当前快照。
     *
     * @param invocation Dubbo 调用对象
     * @return 附件映射快照，可能为 {@code null}
     */
    public static Map<String, Object> snapshot(Invocation invocation) {
        if (invocation instanceof RpcInvocation rpcInvocation) {
            return rpcInvocation.copyObjectAttachments();
        }
        return invocation.getObjectAttachments();
    }

    /**
     * 按大小写不敏感方式移除指定附件键。
     *
     * @param invocation Dubbo 调用对象
     * @param targetKey 目标键名
     */
    public static void removeIgnoreCase(Invocation invocation, String targetKey) {
        if (targetKey == null) {
            return;
        }
        replaceHeaders(invocation, Map.of(), targetKey);
    }

    /**
     * 按大小写不敏感方式覆写或移除指定附件键。
     *
     * @param invocation Dubbo 调用对象
     * @param key 目标键名；为 {@code null} 时忽略
     * @param value 目标值；为 {@code null} 时仅移除所有大小写变体
     */
    public static void putOrRemoveIgnoreCase(Invocation invocation, String key, String value) {
        if (key == null) {
            return;
        }
        if (value == null) {
            replaceHeaders(invocation, Map.of(), key);
            return;
        }
        replaceHeaders(invocation, Map.of(key, value));
    }

    /**
     * 原子替换一组头信息，并按大小写不敏感方式清理指定键与同名异大小写旧键。
     *
     * @param invocation Dubbo 调用对象
     * @param headers 待写入头信息；键或值为 {@code null} 的条目不写入，但非空键的旧值仍会被清理
     * @param clearKeysIgnoreCase 无论是否出现在 {@code headers} 中都需要按大小写不敏感清理的键名
     */
    public static void replaceHeaders(
            Invocation invocation, Map<String, String> headers, String... clearKeysIgnoreCase) {
        Map<String, String> safeHeaders = headers == null ? Map.of() : headers;
        if (invocation instanceof RpcInvocation rpcInvocation) {
            replaceRpcAttachments(rpcInvocation, safeHeaders, clearKeysIgnoreCase);
            return;
        }
        replaceGenericAttachments(invocation, safeHeaders, clearKeysIgnoreCase);
    }

    private static void replaceRpcAttachments(
            RpcInvocation rpcInvocation,
            Map<String, String> headers,
            String... clearKeysIgnoreCase) {
        // 按 RpcInvocation 身份哈希分段加锁并以写时复制维护标准 SynchronizedMap(LinkedHashMap)：
        // 避免单把全局锁串行化无关 RPC 调用，同时兼顾不争用调用对象自身监视器、Dubbo 序列化白名单、
        // null 键值契约与 ForkingCluster 无锁遍历零 ConcurrentModificationException。
        Object lock = attachmentLockFor(rpcInvocation);
        synchronized (lock) {
            Map<String, Object> current = rpcInvocation.copyObjectAttachments();
            if (!needsUpdate(current, headers, clearKeysIgnoreCase)) {
                return;
            }
            Map<String, Object> updated =
                    current == null ? new LinkedHashMap<>() : new LinkedHashMap<>(current);
            updated.keySet()
                    .removeIf(existing -> shouldClearKey(existing, headers, clearKeysIgnoreCase));
            putNonNullEntries(updated, headers);
            rpcInvocation.setObjectAttachments(Collections.synchronizedMap(updated));
        }
    }

    private static void replaceGenericAttachments(
            Invocation invocation, Map<String, String> headers, String... clearKeysIgnoreCase) {
        Map<String, Object> attachments = invocation.getObjectAttachments();
        if (attachments != null && !attachments.isEmpty()) {
            List<String> keysToRemove = new ArrayList<>();
            for (String existing : attachments.keySet()) {
                if (shouldClearKey(existing, headers, clearKeysIgnoreCase)
                        && !hasExactNonNullEntry(headers, existing)) {
                    keysToRemove.add(existing);
                }
            }
            if (!keysToRemove.isEmpty()) {
                synchronized (attachments) {
                    keysToRemove.forEach(attachments::remove);
                }
            }
        }
        headers.forEach(
                (key, value) -> {
                    if (key != null && value != null) {
                        invocation.setAttachment(key, value);
                    }
                });
    }

    private static boolean needsUpdate(
            Map<String, Object> current,
            Map<String, String> headers,
            String... clearKeysIgnoreCase) {
        return hasKeysToRemove(current, headers, clearKeysIgnoreCase)
                || hasEntriesToWrite(current, headers);
    }

    private static boolean hasKeysToRemove(
            Map<String, Object> current,
            Map<String, String> headers,
            String... clearKeysIgnoreCase) {
        if (current == null || current.isEmpty()) {
            return false;
        }
        for (String existing : current.keySet()) {
            if (shouldClearKey(existing, headers, clearKeysIgnoreCase)
                    && !hasExactNonNullEntry(headers, existing)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasEntriesToWrite(
            Map<String, Object> current, Map<String, String> headers) {
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key == null || value == null) {
                continue;
            }
            if (current == null
                    || !current.containsKey(key)
                    || !Objects.equals(current.get(key), value)) {
                return true;
            }
        }
        return false;
    }

    private static boolean shouldClearKey(
            String existing, Map<String, String> headers, String... clearKeysIgnoreCase) {
        if (existing == null) {
            return false;
        }
        if (matchesAnyIgnoreCase(existing, clearKeysIgnoreCase)) {
            return true;
        }
        for (String key : headers.keySet()) {
            if (key != null && existing.equalsIgnoreCase(key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesAnyIgnoreCase(String existing, String... targets) {
        if (targets == null) {
            return false;
        }
        for (String target : targets) {
            if (target != null && existing.equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasExactNonNullEntry(Map<String, String> headers, String key) {
        return key != null && headers.containsKey(key) && headers.get(key) != null;
    }

    private static void putNonNullEntries(Map<String, Object> target, Map<String, String> headers) {
        headers.forEach(
                (key, value) -> {
                    if (key != null && value != null) {
                        target.put(key, value);
                    }
                });
    }
}
