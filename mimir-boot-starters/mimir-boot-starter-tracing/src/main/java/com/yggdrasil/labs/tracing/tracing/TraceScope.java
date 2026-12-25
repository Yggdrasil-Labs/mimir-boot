package com.yggdrasil.labs.tracing.tracing;

import java.util.concurrent.atomic.AtomicBoolean;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;

/** 在当前线程绑定 OTel 上下文和日志身份，退出时恢复调用方状态。 */
public final class TraceScope implements AutoCloseable {
    private static final String TRACE_ID = "traceId";
    private static final String SPAN_ID = "spanId";
    private final Scope scope;
    private final TraceMdcScope mdcScope;
    private final AtomicBoolean closed = new AtomicBoolean();

    @SuppressWarnings("PMD.CloseResource") // mdcScope 由 close() 或初始化失败回滚统一关闭。
    public TraceScope(Context context) {
        TraceMdcScope captured = TraceMdcScope.capture(TRACE_ID, SPAN_ID);
        Scope opened = null;
        try {
            opened = context.makeCurrent();
            var identity = Span.fromContext(context).getSpanContext();
            String traceId = identity.isValid() ? identity.getTraceId() : null;
            String spanId = identity.isValid() ? identity.getSpanId() : null;
            // makeCurrent 会同步改写 MDC，先以 captured 保存进入前快照，再原地写入目标值。
            captured.set(TRACE_ID, traceId, SPAN_ID, spanId);
            this.scope = opened;
            this.mdcScope = captured;
        } catch (RuntimeException | Error failure) {
            rollbackOnInitFailure(opened, captured);
            throw failure;
        }
    }

    private static void rollbackOnInitFailure(Scope opened, TraceMdcScope captured) {
        try (captured;
                opened) {
            // 仅借用 try-with-resources 按逆序关闭已打开的作用域并恢复进入前 MDC。
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try (mdcScope;
                scope) {
            // 仅借用 try-with-resources 先关闭 scope 再关闭 mdcScope。
        }
    }
}
