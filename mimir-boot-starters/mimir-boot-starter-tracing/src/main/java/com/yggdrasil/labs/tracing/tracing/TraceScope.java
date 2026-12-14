package com.yggdrasil.labs.tracing.tracing;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.MDC;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

/** 在当前线程绑定 OTel 上下文和日志身份，退出时恢复调用方状态。 */
public final class TraceScope implements AutoCloseable {
    private static final String TRACE_ID = "traceId";
    private static final String SPAN_ID = "spanId";
    private final Scope scope;
    private final String previousTraceId;
    private final String previousSpanId;
    private final AtomicBoolean closed = new AtomicBoolean();

    public TraceScope(Context context) {
        previousTraceId = MDC.get(TRACE_ID);
        previousSpanId = MDC.get(SPAN_ID);
        scope = context.makeCurrent();
        try {
            var identity = Span.fromContext(context).getSpanContext();
            putOrRemove(TRACE_ID, identity.isValid() ? identity.getTraceId() : null);
            putOrRemove(SPAN_ID, identity.isValid() ? identity.getSpanId() : null);
        } catch (RuntimeException | Error failure) {
            rollbackOnInitFailure();
            throw failure;
        }
    }

    private void rollbackOnInitFailure() {
        try {
            scope.close();
        } finally {
            restoreMdcSafely();
        }
    }

    private void restoreMdcSafely() {
        try {
            putOrRemove(TRACE_ID, previousTraceId);
        } finally {
            putOrRemove(SPAN_ID, previousSpanId);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            scope.close();
        } finally {
            putOrRemove(TRACE_ID, previousTraceId);
            putOrRemove(SPAN_ID, previousSpanId);
        }
    }

    private static void putOrRemove(String key, String value) {
        if (value == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, value);
        }
    }
}
