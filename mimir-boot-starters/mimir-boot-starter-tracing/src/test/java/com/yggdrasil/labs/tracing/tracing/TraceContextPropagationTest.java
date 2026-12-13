package com.yggdrasil.labs.tracing.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.samplers.Sampler;

class TraceContextPropagationTest {
    private static final String TRACE_ID = "0102030405060708090a0b0c0d0e0f00";
    private static final String SPAN_ID = "0102030405060708";
    private static final String PARENT = "00-" + TRACE_ID + "-" + SPAN_ID + "-";

    @Test
    void validParentRetainsItsIdentityAndSamplingWhenStateIsMalformed() {
        var parent =
                TraceContextPropagation.extract(
                        Map.of(
                                        "traceparent",
                                        PARENT + "00",
                                        "tracestate",
                                        "broken",
                                        "baggage",
                                        "key=value")
                                ::get);
        var identity = Span.fromContext(parent).getSpanContext();
        assertThat(identity.getTraceId()).isEqualTo(TRACE_ID);
        assertThat(identity.getSpanId()).isEqualTo(SPAN_ID);
        assertThat(identity.getTraceState().isEmpty()).isTrue();
        assertThat(identity.isSampled()).isFalse();

        try (var provider =
                SdkTracerProvider.builder()
                        .setSampler(Sampler.parentBased(Sampler.alwaysOn()))
                        .build()) {
            var span =
                    provider.get("test")
                            .spanBuilder("server")
                            .setSpanKind(SpanKind.SERVER)
                            .setParent(parent)
                            .startSpan();
            try {
                assertThat(span.getSpanContext().getTraceId()).isEqualTo(TRACE_ID);
                assertThat(span.getSpanContext().isSampled()).isFalse();
                var fields = new HashMap<String, String>();
                fields.put("tracestate", "stale=value");
                TraceContextPropagation.inject(
                        span,
                        (key, value) -> {
                            if (value == null) {
                                fields.remove(key);
                            } else {
                                fields.put(key, value);
                            }
                        });
                assertThat(fields).containsOnlyKeys("traceparent");
            } finally {
                span.end();
            }
        }
    }

    @Test
    void invalidParentDiscardsStateAndDoesNotContinueWorkerContext() {
        var parent =
                TraceContextPropagation.extract(
                        Map.of("traceparent", "invalid", "tracestate", "vendor=value")::get);
        assertThat(parent).isSameAs(Context.root());
    }

    @Test
    void validRemoteSamplingAndStateSurviveClientPropagation() {
        var parent =
                TraceContextPropagation.extract(
                        Map.of("traceparent", PARENT + "01", "tracestate", "vendor=value")::get);
        try (var provider =
                SdkTracerProvider.builder()
                        .setSampler(Sampler.parentBased(Sampler.alwaysOff()))
                        .build()) {
            var span = provider.get("test").spanBuilder("client").setParent(parent).startSpan();
            try {
                var fields = new HashMap<String, String>();
                TraceContextPropagation.inject(span, fields::put);
                assertThat(fields).containsEntry("tracestate", "vendor=value");
                assertThat(fields.get("traceparent"))
                        .startsWith("00-" + TRACE_ID + "-")
                        .endsWith("-01");
            } finally {
                span.end();
            }
        }
    }
}
