package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.util.Map;

import org.apache.dubbo.rpc.Invocation;

import com.yggdrasil.labs.rpc.dubbo.support.DubboAttachmentSupport;

/** 处理 Dubbo 调用载体的大小写不敏感提取与并发安全的标准头覆写。 */
final class DubboTraceAttachments {

    private DubboTraceAttachments() {}

    static String read(Invocation invocation, String key) {
        String exact = invocation.getAttachment(key);
        if (exact != null) {
            return exact;
        }
        Map<String, Object> snapshot = DubboAttachmentSupport.snapshot(invocation);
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
        DubboAttachmentSupport.replaceHeaders(invocation, headers, "traceparent", "tracestate");
    }
}
