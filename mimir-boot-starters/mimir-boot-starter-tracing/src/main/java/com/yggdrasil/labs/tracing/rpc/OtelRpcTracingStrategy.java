package com.yggdrasil.labs.tracing.rpc;

import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.tracing.tracing.TraceContextPropagation;
import com.yggdrasil.labs.tracing.tracing.TraceScope;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;

/** 按协议的调用边界创建 Span，传播 W3C 身份并只提交一次终态。 */
public final class OtelRpcTracingStrategy implements RpcTracingStrategy {
    private static final Logger LOGGER = LoggerFactory.getLogger(OtelRpcTracingStrategy.class);
    private final Tracer tracer;

    public OtelRpcTracingStrategy(Tracer tracer) {
        this.tracer = Objects.requireNonNull(tracer, "tracer must not be null");
    }

    @Override
    @SuppressWarnings("java:S1181") // 必须确保 Error 路径也结束 Span，防止泄漏。
    public RpcTraceCall startClient(RpcCallMetadata call, BiConsumer<String, String> writeHeader) {
        Objects.requireNonNull(call, "call must not be null");
        Objects.requireNonNull(writeHeader, "writeHeader must not be null");
        Span span;
        try {
            span = start(call, SpanKind.CLIENT, Context.current());
        } catch (RuntimeException failure) {
            traceFailure("startClient", failure);
            return RpcTraceCall.noop();
        }
        try {
            TraceContextPropagation.inject(span, writeHeader);
            return new Call(span, SpanKind.CLIENT);
        } catch (RuntimeException failure) {
            endFailedStart(span);
            traceFailure("startClient.inject", failure);
            return RpcTraceCall.noop();
        } catch (Throwable failure) {
            endFailedStart(span);
            throw failure;
        }
    }

    @Override
    public RpcTraceCall startServer(RpcCallMetadata call, Function<String, String> readHeader) {
        Objects.requireNonNull(call, "call must not be null");
        Objects.requireNonNull(readHeader, "readHeader must not be null");
        try {
            return new Call(
                    start(call, SpanKind.SERVER, TraceContextPropagation.extract(readHeader)),
                    SpanKind.SERVER);
        } catch (RuntimeException failure) {
            traceFailure("startServer", failure);
            return RpcTraceCall.noop();
        }
    }

    private static void endFailedStart(Span span) {
        try {
            span.setStatus(StatusCode.ERROR);
        } catch (RuntimeException failure) {
            traceFailure("startClient.setStatus", failure);
        } finally {
            try {
                span.end();
            } catch (RuntimeException failure) {
                traceFailure("startClient.end", failure);
            }
        }
    }

    private static void traceFailure(String phase, RuntimeException failure) {
        LOGGER.debug(
                "Mimir RPC 追踪内部故障，已降级保持业务继续: phase={}, type={}",
                phase,
                failure.getClass().getSimpleName());
    }

    private Span start(RpcCallMetadata call, SpanKind kind, Context parent) {
        String protocol = StringUtils.hasText(call.getProtocol()) ? call.getProtocol() : "rpc";
        return tracer.spanBuilder(call.getService() + "/" + call.getMethod())
                .setParent(parent)
                .setSpanKind(kind)
                .setAttribute("rpc.system", protocol)
                .setAttribute("rpc.service", call.getService())
                .setAttribute("rpc.method", call.getMethod())
                .startSpan();
    }

    private static final class Call implements RpcTraceCall {
        private final Span span;
        private final SpanKind kind;
        private final AtomicBoolean finished = new AtomicBoolean();

        Call(Span span, SpanKind kind) {
            this.span = span;
            this.kind = kind;
        }

        @Override
        @SuppressWarnings("PMD.CloseResource") // 所有权交给返回的 RpcTraceScope，由调用方在当前线程关闭。
        public RpcTraceScope openScope() {
            try {
                var scope = new TraceScope(Context.current().with(span));
                return () -> {
                    try {
                        scope.close();
                    } catch (RuntimeException failure) {
                        traceFailure("scope.close", failure);
                    }
                };
            } catch (RuntimeException failure) {
                traceFailure("scope.open", failure);
                return RpcTraceScope.noop();
            }
        }

        @Override
        public void finish(RpcCallResult result, OptionalInt httpStatus) {
            if (!finished.compareAndSet(false, true)) {
                return;
            }
            OptionalInt status = httpStatus == null ? OptionalInt.empty() : httpStatus;
            try {
                if (status.isPresent()) {
                    span.setAttribute("http.status_code", status.getAsInt());
                }
                if ((result != null && !result.isSuccess())
                        || status.orElse(0) >= (kind == SpanKind.CLIENT ? 400 : 500)) {
                    span.setStatus(StatusCode.ERROR);
                }
                if (result != null) {
                    result.getError()
                            .ifPresent(
                                    error ->
                                            span.addEvent(
                                                    "exception",
                                                    Attributes.of(
                                                            AttributeKey.stringKey(
                                                                    "exception.type"),
                                                            error.getClass().getName())));
                }
            } catch (RuntimeException failure) {
                traceFailure("finish.record", failure);
            } finally {
                try {
                    span.end();
                } catch (RuntimeException failure) {
                    traceFailure("finish.end", failure);
                }
            }
        }
    }
}
