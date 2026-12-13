package com.yggdrasil.labs.tracing.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class TraceObservationHandlerTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void scopeResetClosesTraceScopeAndRestoresContextAndMdc() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));

            Observation observation = Observation.start("custom.op", registry);
            Observation.Scope scope = observation.openScope();
            assertThat(Span.current().getSpanContext().isValid()).isTrue();
            assertThat(MDC.get("traceId")).isNotNull();

            scope.reset();
            assertThat(Span.current().getSpanContext().isValid()).isFalse();
            assertThat(MDC.get("traceId")).isNull();
            assertThat(MDC.get("spanId")).isNull();

            scope.close();
            observation.stop();
        }
    }

    @Test
    void nonHttpObservationStatusTagDoesNotSetHttpStatusCodeOrError() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));

            Observation.createNotStarted("biz.job", registry)
                    .lowCardinalityKeyValue("status", "500")
                    .observe(() -> {});

            assertThat(data.getFinishedSpanItems()).hasSize(1);
            var span = data.getFinishedSpanItems().get(0);
            assertThat(span.getAttributes().get(AttributeKey.longKey("http.status_code"))).isNull();
            assertThat(span.getStatus().getStatusCode()).isNotEqualTo(StatusCode.ERROR);
        }
    }

    @Test
    void traceScopeCloseIsIdempotentAndDoesNotClobberSubsequentMdc() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            var tracer = provider.get("test");
            Span first = tracer.spanBuilder("first").startSpan();
            Span second = tracer.spanBuilder("second").startSpan();
            try {
                TraceScope firstScope = new TraceScope(Context.current().with(first));
                firstScope.close();
                try (TraceScope ignored = new TraceScope(Context.current().with(second))) {
                    // 重复关闭旧作用域不得破坏新作用域的 MDC 身份。
                    firstScope.close();
                    assertThat(MDC.get("traceId")).isEqualTo(second.getSpanContext().getTraceId());
                    assertThat(MDC.get("spanId")).isEqualTo(second.getSpanContext().getSpanId());
                }
            } finally {
                second.end();
                first.end();
            }
        }
    }

    @Test
    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域由 try-with-resources 关闭。
    void closingResetScopeDoesNotCloseSubsequentObservationScopeAndMapsHttpKeys() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));

            Observation first = Observation.start("first.op", registry);
            Observation.Scope firstScope = first.openScope();
            firstScope.reset();

            Observation second =
                    Observation.createNotStarted("http.client.requests", registry)
                            .lowCardinalityKeyValue("http.request.method", "POST")
                            .lowCardinalityKeyValue("uri", "/api/orders/{id}")
                            .lowCardinalityKeyValue("status", "201")
                            .start();
            try (Observation.Scope secondScope = second.openScope()) {
                String activeTraceId = Span.current().getSpanContext().getTraceId();
                String activeSpanId = Span.current().getSpanContext().getSpanId();
                // 关闭已 reset 的旧作用域，不得误弹后续新开启的 secondScope。
                firstScope.close();
                assertThat(Span.current().getSpanContext().getTraceId()).isEqualTo(activeTraceId);
                assertThat(Span.current().getSpanContext().getSpanId()).isEqualTo(activeSpanId);
                assertThat(MDC.get("traceId")).isEqualTo(activeTraceId);
                assertThat(MDC.get("spanId")).isEqualTo(activeSpanId);
            } finally {
                second.stop();
                first.stop();
            }
            assertThat(Span.current().getSpanContext().isValid()).isFalse();
            assertThat(MDC.get("traceId")).isNull();
            var httpSpan = data.getFinishedSpanItems().get(0);
            assertThat(httpSpan.getAttributes().get(AttributeKey.stringKey("http.method")))
                    .isEqualTo("POST");
            assertThat(httpSpan.getAttributes().get(AttributeKey.stringKey("http.route")))
                    .isEqualTo("/api/orders/{id}");
            assertThat(httpSpan.getAttributes().get(AttributeKey.longKey("http.status_code")))
                    .isEqualTo(201L);
        }
    }

    @Test
    @SuppressWarnings("PMD.CloseResource") // 测试故意模拟 Micrometer reset 与乱序 close 时序。
    void nestedResetAndOutOfOrderClosePreserveActiveScopeWithoutLeakingClosedParent() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));

            // 1. 嵌套 [inner -> outer] 调用 innerScope.reset()，两层均须被 LIFO 清空。
            Observation outer1 = Observation.start("outer.reset", registry);
            Observation.Scope outerScope1 = outer1.openScope();
            Observation inner1 = Observation.start("inner.reset", registry);
            Observation.Scope innerScope1 = inner1.openScope();
            innerScope1.reset();
            assertThat(Span.current().getSpanContext().isValid()).isFalse();
            assertThat(MDC.get("traceId")).isNull();
            assertThat(MDC.get("spanId")).isNull();
            innerScope1.close();
            outerScope1.close();
            inner1.stop();
            outer1.stop();

            // 2. 嵌套 [inner -> outer] 乱序先关 outerScope2：inner 仍为当前活跃身份，且随后关 inner 回到空状态，不泄漏 outer。
            Observation outer2 = Observation.start("outer.ooo", registry);
            Observation.Scope outerScope2 = outer2.openScope();
            Observation inner2 = Observation.start("inner.ooo", registry);
            Observation.Scope innerScope2 = inner2.openScope();
            String innerSpanId = Span.current().getSpanContext().getSpanId();
            outerScope2.close();
            assertThat(Span.current().getSpanContext().getSpanId()).isEqualTo(innerSpanId);
            assertThat(MDC.get("spanId")).isEqualTo(innerSpanId);
            innerScope2.close();
            assertThat(Span.current().getSpanContext().isValid()).isFalse();
            assertThat(MDC.get("traceId")).isNull();
            assertThat(MDC.get("spanId")).isNull();
            inner2.stop();
            outer2.stop();

            // 3. 普通业务观察带 method 与 status 低基数标签，不得被误判为 HTTP 观察写入 http.method / http.status_code。
            Observation.createNotStarted("order.repository", registry)
                    .lowCardinalityKeyValue("method", "findOrder")
                    .lowCardinalityKeyValue("status", "500")
                    .observe(() -> {});
            var repoSpan = data.getFinishedSpanItems().get(data.getFinishedSpanItems().size() - 1);
            assertThat(repoSpan.getAttributes().get(AttributeKey.stringKey("http.method")))
                    .isNull();
            assertThat(repoSpan.getAttributes().get(AttributeKey.longKey("http.status_code")))
                    .isNull();
            assertThat(repoSpan.getStatus().getStatusCode()).isNotEqualTo(StatusCode.ERROR);
        }
    }
}
