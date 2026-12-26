package com.yggdrasil.labs.tracing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.yggdrasil.labs.tracing.core.TraceObservationHandler;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class TraceRequestLifecycleUnitTest {

    @Test
    void completedLifecycleDoesNotRetainContextFromLateDispatch() {
        var request = new MockHttpServletRequest("GET", "/orders/1");
        var response = new MockHttpServletResponse();
        var context = new ServerRequestObservationContext(request, response);
        var lifecycle = new TraceRequestLifecycle(Observation.NOOP, context, "req-late");
        lifecycle.traceContext(Context.root());

        lifecycle.finish(request, response);
        lifecycle.traceContext(Context.root());
        lifecycle.error(new IllegalStateException("late error"));
        lifecycle.finish(request, response);

        assertThat(lifecycle.observation()).isNull();
        assertThat(lifecycle.traceContext()).isNull();
        assertThat(context.getError()).isNull();
    }

    @Test
    void completionActionFailureStillStopsObservationAndRunsRemainingActions() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/orders/1");
            MockHttpServletResponse response = new MockHttpServletResponse();
            var context = new ServerRequestObservationContext(request, response);
            context.setPathPattern("/orders/{id}");
            Observation observation =
                    Observation.start("http.server.requests", () -> context, registry);

            var lifecycle = new TraceRequestLifecycle(observation, context, "req-1");
            lifecycle.captureRoute();
            lifecycle.traceContext(
                    Context.current()
                            .with(
                                    observation
                                            .getContextView()
                                            .getRequired(io.opentelemetry.api.trace.Span.class)));

            AtomicBoolean secondRan = new AtomicBoolean();
            assertThat(
                            lifecycle.onCompletion(
                                    () -> {
                                        throw new IllegalStateException("callback boom");
                                    }))
                    .isTrue();
            assertThat(lifecycle.onCompletion(() -> secondRan.set(true))).isTrue();

            assertThatThrownBy(() -> lifecycle.finish(request, response))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("callback boom");

            assertThat(secondRan).isTrue();
            assertThat(data.getFinishedSpanItems()).hasSize(1);
            assertThat(lifecycle.onCompletion(() -> {})).isFalse();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"UNMATCHED", ""})
    void unmatchedOrBlankRouteIsNotExportedOrPollutedByErrorRedispatch(String initialRoute) {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/missing-endpoint");
            MockHttpServletResponse response = new MockHttpServletResponse();
            response.setStatus(404);
            var context = new ServerRequestObservationContext(request, response);
            if (!"UNMATCHED".equals(initialRoute)) {
                context.setPathPattern(initialRoute);
            }
            Observation observation =
                    Observation.start("http.server.requests", () -> context, registry);

            var lifecycle = new TraceRequestLifecycle(observation, context, "req-404");
            lifecycle.traceContext(
                    Context.current()
                            .with(
                                    observation
                                            .getContextView()
                                            .getRequired(io.opentelemetry.api.trace.Span.class)));

            // 模拟未匹配或空白根映射进入自定义错误页 /custom-error 及其异步重派发。
            lifecycle.enterErrorDispatch();
            context.setPathPattern("/custom-error");
            lifecycle.captureRoute();
            lifecycle.restoreRoute();
            lifecycle.finish(request, response);

            assertThat(data.getFinishedSpanItems()).hasSize(1);
            var span = data.getFinishedSpanItems().get(0);
            assertThat(
                            span.getAttributes()
                                    .get(
                                            io.opentelemetry.api.common.AttributeKey.stringKey(
                                                    "http.route")))
                    .isNull();
        }
    }

    @Test
    void filterRestoresCleanWorkerMdcAfterScopeResetAndRejectsNonStandardHttpMethod()
            throws Exception {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));
            var pipeline =
                    new com.yggdrasil.labs.tracing.core.TracingPipeline(
                            provider.get("test"), registry);
            var filter =
                    new TracingServletFilter(
                            pipeline,
                            new org.springframework.http.server.observation
                                    .DefaultServerRequestObservationConvention(),
                            ctx -> true);

            org.slf4j.MDC.clear();
            MockHttpServletRequest request =
                    new MockHttpServletRequest("CUSTOM_UNTRUSTED_METHOD", "/orders");
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(
                    request,
                    response,
                    (req, res) -> {
                        assertThat(org.slf4j.MDC.get("traceId")).isNotBlank();
                        Observation.Scope current = registry.getCurrentObservationScope();
                        assertThat(current).isNotNull();
                        current.reset();
                        assertThat(org.slf4j.MDC.get("traceId")).isNull();
                    });

            assertThat(org.slf4j.MDC.get("traceId")).isNull();
            assertThat(org.slf4j.MDC.get("spanId")).isNull();
            assertThat(org.slf4j.MDC.get("requestId")).isNull();

            var lifecycle =
                    (TraceRequestLifecycle) request.getAttribute(TraceRequestLifecycle.ATTRIBUTE);
            lifecycle.finish(request, response);
            assertThat(org.slf4j.MDC.get("traceId")).isNull();
            assertThat(data.getFinishedSpanItems()).hasSize(1);
            assertThat(
                            data.getFinishedSpanItems()
                                    .get(0)
                                    .getAttributes()
                                    .get(
                                            io.opentelemetry.api.common.AttributeKey.stringKey(
                                                    "http.method")))
                    .isNull();
        } finally {
            org.slf4j.MDC.clear();
        }
    }

    @Test
    void errorHandlerFailureStillStopsObservationOnceAndCleansContext() {
        var data = InMemorySpanExporter.create();
        var meters = new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        var stopCount = new java.util.concurrent.atomic.AtomicInteger();
        var errorHandlerFailure = new IllegalStateException("onError boom");
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")))
                    .observationHandler(
                            new io.micrometer.core.instrument.observation
                                    .DefaultMeterObservationHandler(meters))
                    .observationHandler(
                            new io.micrometer.observation.ObservationHandler<
                                    Observation.Context>() {
                                @Override
                                public boolean supportsContext(Observation.Context ctx) {
                                    return true;
                                }

                                @Override
                                public void onError(Observation.Context ctx) {
                                    throw errorHandlerFailure;
                                }

                                @Override
                                public void onStop(Observation.Context ctx) {
                                    stopCount.incrementAndGet();
                                }
                            });

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/orders/2");
            MockHttpServletResponse response = new MockHttpServletResponse();
            var context = new ServerRequestObservationContext(request, response);
            Observation observation =
                    Observation.start("http.server.requests", () -> context, registry);

            var lifecycle = new TraceRequestLifecycle(observation, context, "req-err-stop");
            request.setAttribute(TraceRequestLifecycle.ATTRIBUTE, lifecycle);
            request.setAttribute(
                    org.springframework.web.filter.ServerHttpObservationFilter
                            .CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE,
                    context);
            lifecycle.traceContext(
                    Context.current()
                            .with(
                                    observation
                                            .getContextView()
                                            .getRequired(io.opentelemetry.api.trace.Span.class)));
            lifecycle.error(new IllegalArgumentException("request failure"));

            assertThatThrownBy(() -> lifecycle.finish(request, response))
                    .isSameAs(errorHandlerFailure);
            lifecycle.finish(request, response);

            assertThat(stopCount).hasValue(1);
            assertThat(data.getFinishedSpanItems()).hasSize(1);
            assertThat(meters.get("http.server.requests").timer().count()).isEqualTo(1);
            assertThat(request.getAttribute(TraceRequestLifecycle.ATTRIBUTE)).isNull();
            assertThat(
                            request.getAttribute(
                                    org.springframework.web.filter.ServerHttpObservationFilter
                                            .CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE))
                    .isNull();
            assertThat(org.slf4j.MDC.get("traceId")).isNull();
            assertThat(org.slf4j.MDC.get("spanId")).isNull();
            assertThat(org.slf4j.MDC.get("requestId")).isNull();
            assertThat(io.opentelemetry.api.trace.Span.current().getSpanContext().isValid())
                    .isFalse();
        } finally {
            org.slf4j.MDC.clear();
        }
    }

    @Test
    void multipleFailuresAcrossCompletionErrorAndStopKeepPrimaryAndSuppressOthers() {
        var data = InMemorySpanExporter.create();
        var stopCount = new java.util.concurrent.atomic.AtomicInteger();
        var callbackFailure = new IllegalStateException("callback boom");
        var errorFailure = new IllegalStateException("error boom");
        var stopFailure = new IllegalStateException("stop boom");
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")))
                    .observationHandler(
                            new io.micrometer.observation.ObservationHandler<
                                    Observation.Context>() {
                                @Override
                                public boolean supportsContext(Observation.Context ctx) {
                                    return true;
                                }

                                @Override
                                public void onError(Observation.Context ctx) {
                                    throw errorFailure;
                                }

                                @Override
                                public void onStop(Observation.Context ctx) {
                                    stopCount.incrementAndGet();
                                    throw stopFailure;
                                }
                            });

            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/orders/3");
            MockHttpServletResponse response = new MockHttpServletResponse();
            var context = new ServerRequestObservationContext(request, response);
            Observation observation =
                    Observation.start("http.server.requests", () -> context, registry);

            var lifecycle = new TraceRequestLifecycle(observation, context, "req-multi-err");
            request.setAttribute(TraceRequestLifecycle.ATTRIBUTE, lifecycle);
            lifecycle.traceContext(
                    Context.current()
                            .with(
                                    observation
                                            .getContextView()
                                            .getRequired(io.opentelemetry.api.trace.Span.class)));
            lifecycle.error(new IllegalArgumentException("request failure"));
            lifecycle.onCompletion(
                    () -> {
                        throw callbackFailure;
                    });

            assertThatThrownBy(() -> lifecycle.finish(request, response))
                    .isSameAs(callbackFailure)
                    .satisfies(
                            thrown ->
                                    assertThat(thrown.getSuppressed())
                                            .containsExactly(errorFailure, stopFailure));

            assertThat(stopCount).hasValue(1);
            assertThat(request.getAttribute(TraceRequestLifecycle.ATTRIBUTE)).isNull();
            assertThat(org.slf4j.MDC.get("traceId")).isNull();
            assertThat(org.slf4j.MDC.get("requestId")).isNull();
            assertThat(io.opentelemetry.api.trace.Span.current().getSpanContext().isValid())
                    .isFalse();
        } finally {
            org.slf4j.MDC.clear();
        }
    }
}
