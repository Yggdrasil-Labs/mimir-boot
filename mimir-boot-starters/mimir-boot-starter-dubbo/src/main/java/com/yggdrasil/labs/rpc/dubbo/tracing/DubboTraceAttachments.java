package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.RpcInvocation;

/** 处理 Dubbo 调用载体的大小写不敏感提取与并发安全的标准头覆写。 */
final class DubboTraceAttachments {
    private static final Object ATTACHMENTS_LOCK = new Object();

    private DubboTraceAttachments() {}

    static String read(Invocation invocation, String key) {
        String exact = invocation.getAttachment(key);
        if (exact != null) {
            return exact;
        }
        Map<String, Object> snapshot = snapshot(invocation);
        if (snapshot == null || snapshot.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, Object> entry : snapshot.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue() == null ? null : String.valueOf(entry.getValue());
            }
        }
        return null;
    }

    static void inject(Invocation invocation, Map<String, String> headers) {
        if (invocation instanceof RpcInvocation rpcInvocation) {
            injectRpcInvocation(rpcInvocation, headers);
            return;
        }
        removeIgnoreCase(invocation, "traceparent");
        removeIgnoreCase(invocation, "tracestate");
        headers.forEach(
                (key, value) -> {
                    if (key != null) {
                        removeIgnoreCase(invocation, key);
                        if (value != null) {
                            invocation.setAttachment(key, value);
                        }
                    }
                });
    }

    private static void injectRpcInvocation(
            RpcInvocation rpcInvocation, Map<String, String> headers) {
        Map<String, Object> raw = rpcInvocation.getObjectAttachments();
        if (raw instanceof ConcurrentHashMap<String, Object> concurrent) {
            if (!matchesInjectedHeaders(concurrent, headers)) {
                applyHeadersInPlace(concurrent, headers);
            }
            return;
        }
        // 只串行化非并发附件的转换；并发 Map 的后续注入不取锁，也不占用业务 Invocation 的监视器。
        synchronized (ATTACHMENTS_LOCK) {
            Map<String, Object> latestRaw = rpcInvocation.getObjectAttachments();
            if (latestRaw instanceof ConcurrentHashMap<String, Object> concurrent) {
                if (!matchesInjectedHeaders(concurrent, headers)) {
                    applyHeadersInPlace(concurrent, headers);
                }
                return;
            }
            Map<String, Object> current = rpcInvocation.copyObjectAttachments();
            Map<String, Object> updated =
                    current == null ? new LinkedHashMap<>() : new LinkedHashMap<>(current);
            updated.keySet().removeIf(existing -> shouldReplaceHeader(existing, headers));
            headers.forEach(
                    (key, value) -> {
                        if (key != null && value != null) {
                            updated.put(key, value);
                        }
                    });
            rpcInvocation.setObjectAttachments(toConcurrentSafeAttachments(updated));
        }
    }

    private static boolean matchesInjectedHeaders(
            Map<String, Object> current, Map<String, String> headers) {
        for (String existing : current.keySet()) {
            if (shouldReplaceHeader(existing, headers)
                    && (!headers.containsKey(existing) || headers.get(existing) == null)) {
                return false;
            }
        }
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key != null && value != null && !Objects.equals(current.get(key), value)) {
                return false;
            }
        }
        return true;
    }

    private static void applyHeadersInPlace(
            ConcurrentHashMap<String, Object> target, Map<String, String> headers) {
        for (String existing : List.copyOf(target.keySet())) {
            if (shouldReplaceHeader(existing, headers)
                    && (!headers.containsKey(existing) || headers.get(existing) == null)) {
                target.remove(existing);
            }
        }
        headers.forEach(
                (key, value) -> {
                    if (key != null && value != null) {
                        target.put(key, value);
                    }
                });
    }

    private static Map<String, Object> toConcurrentSafeAttachments(Map<String, Object> source) {
        for (Map.Entry<String, Object> entry : source.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                return Collections.synchronizedMap(new LinkedHashMap<>(source));
            }
        }
        return new ConcurrentHashMap<>(source);
    }

    private static boolean shouldReplaceHeader(String existing, Map<String, String> headers) {
        if (existing == null) {
            return false;
        }
        if ("traceparent".equalsIgnoreCase(existing) || "tracestate".equalsIgnoreCase(existing)) {
            return true;
        }
        for (String key : headers.keySet()) {
            if (key != null && existing.equalsIgnoreCase(key)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, Object> snapshot(Invocation invocation) {
        if (invocation instanceof RpcInvocation rpcInvocation) {
            return rpcInvocation.copyObjectAttachments();
        }
        return invocation.getObjectAttachments();
    }

    private static void removeIgnoreCase(Invocation invocation, String targetKey) {
        Map<String, Object> snapshot = snapshot(invocation);
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        List<String> keysToRemove = new ArrayList<>();
        for (String existing : snapshot.keySet()) {
            if (existing != null && existing.equalsIgnoreCase(targetKey)) {
                keysToRemove.add(existing);
            }
        }
        if (keysToRemove.isEmpty()) {
            return;
        }
        Map<String, Object> attachments = invocation.getObjectAttachments();
        if (attachments != null) {
            synchronized (attachments) {
                for (String key : keysToRemove) {
                    attachments.remove(key);
                }
            }
        }
    }
}
