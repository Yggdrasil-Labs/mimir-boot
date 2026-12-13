package com.yggdrasil.labs.tracing.tracing;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;

/** W3C Trace Context 入站提取与出站写入。 */
public final class TraceContextPropagation {
    private static final W3CTraceContextPropagator PROPAGATOR =
            W3CTraceContextPropagator.getInstance();
    private static final TextMapGetter<Function<String, String>> GETTER =
            new TextMapGetter<>() {
                @Override
                public Iterable<String> keys(Function<String, String> carrier) {
                    return List.of("traceparent", "tracestate");
                }

                @Override
                public String get(Function<String, String> carrier, String key) {
                    return carrier == null ? null : carrier.apply(key);
                }
            };

    private TraceContextPropagation() {}

    /** 从空上下文提取，只在父身份合法时接受 tracestate。 */
    public static Context extract(Function<String, String> headers) {
        return PROPAGATOR.extract(Context.root(), headers, GETTER);
    }

    /** 用本次 Span 的字段覆盖载体上已有的 W3C 身份。 */
    public static void inject(Span span, BiConsumer<String, String> headers) {
        Objects.requireNonNull(span, "span must not be null");
        Objects.requireNonNull(headers, "headers must not be null");
        headers.accept("traceparent", null);
        headers.accept("tracestate", null);
        PROPAGATOR.inject(Context.root().with(span), headers, BiConsumer::accept);
    }
}
