package com.yggdrasil.labs.tracing.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

import com.yggdrasil.labs.log.task.MdcTasks;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.observation.transport.SenderContext;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class TracingTasksTest {
    private static final SpanContext SUBMITTER =
            SpanContext.create(
                    "11111111111111111111111111111111",
                    "2222222222222222",
                    TraceFlags.getSampled(),
                    TraceState.getDefault());
    private static final SpanContext WORKER =
            SpanContext.create(
                    "33333333333333333333333333333333",
                    "4444444444444444",
                    TraceFlags.getSampled(),
                    TraceState.getDefault());
    private final ObservationRegistry registry = ObservationRegistry.create();
    private final TracingTasks tasks = new TracingTasks(registry);

    @Test
    void legacyMdcSnapshotUsesCurrentSpanAndRestoresBothThreads() {
        TaskDecorator wrapped =
                MdcTasks.compose(
                        task ->
                                () -> {
                                    assertThat(MDC.get("traceId"))
                                            .isEqualTo(SUBMITTER.getTraceId());
                                    assertThat(MDC.get("tenantId")).isEqualTo("submitter");
                                    task.run();
                                });
        Map<String, String> original = Map.of("traceId", "stale", "tenantId", "submitter");
        Runnable decorated;
        Scope submitter = Span.wrap(SUBMITTER).makeCurrent();
        try (submitter) {
            // 原生桥可能在 makeCurrent 时同步 MDC，进入作用域后再模拟已有的过期身份。
            MDC.setContextMap(original);
            decorated =
                    tasks.composeLegacyMdc(wrapped)
                            .decorate(
                                    () -> {
                                        assertThat(Span.current().getSpanContext())
                                                .isEqualTo(SUBMITTER);
                                        assertThat(MDC.get("spanId"))
                                                .isEqualTo(SUBMITTER.getSpanId());
                                        throw new IllegalStateException("task failed");
                                    });
            assertThat(MDC.getCopyOfContextMap()).isEqualTo(original);
        }

        Map<String, String> worker = Map.of("traceId", "worker", "tenantId", "worker");
        MDC.setContextMap(worker);
        assertThatThrownBy(decorated::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("task failed");
        assertThat(MDC.getCopyOfContextMap()).isEqualTo(worker);
    }

    @AfterEach
    void reset() {
        MDC.clear();
    }

    @Test
    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域通过 try-with-resources 关闭。
    void captures_identity_at_wrap_time_and_restores_only_owned_worker_keys() throws Exception {
        Callable<String> wrapped;
        try (Scope ignored = Span.wrap(SUBMITTER).makeCurrent();
                Scope baggage =
                        Baggage.builder().put("secret", "submitter").build().makeCurrent()) {
            MDC.put("requestId", "request-1");
            MDC.put("tenantId", "submitter");
            wrapped =
                    tasks.wrap(
                            () -> {
                                assertThat(Span.current().getSpanContext()).isEqualTo(SUBMITTER);
                                assertThat(MDC.get("traceId")).isEqualTo(SUBMITTER.getTraceId());
                                assertThat(MDC.get("spanId")).isEqualTo(SUBMITTER.getSpanId());
                                assertThat(MDC.get("requestId")).isEqualTo("request-1");
                                assertThat(MDC.get("tenantId")).isEqualTo("worker");
                                assertThat(Baggage.current().isEmpty()).isTrue();
                                MDC.put("business", "task-value");
                                return "result";
                            });
        }
        try (Scope ignored = Span.wrap(WORKER).makeCurrent()) {
            MDC.setContextMap(
                    Map.of(
                            "traceId",
                            "old-trace",
                            "spanId",
                            "old-span",
                            "requestId",
                            "old-request",
                            "tenantId",
                            "worker"));
            assertThat(wrapped.call()).isEqualTo("result");
            assertThat(Span.current().getSpanContext()).isEqualTo(WORKER);
            assertThat(MDC.getCopyOfContextMap())
                    .containsEntry("traceId", "old-trace")
                    .containsEntry("spanId", "old-span")
                    .containsEntry("requestId", "old-request")
                    .containsEntry("tenantId", "worker")
                    .containsEntry("business", "task-value");
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void no_parent_rpc_ignores_worker_observation_and_restores_original_scope(boolean fail) {
        try (TracingFixture fixture = new TracingFixture()) {
            TracingTasks isolated = new TracingTasks(fixture.registry);
            IOException failure = new IOException("task failed");
            Callable<String> callable =
                    isolated.wrap(
                            () -> {
                                assertThat(fixture.registry.getCurrentObservation()).isNull();
                                assertThat(Span.current().getSpanContext().isValid()).isFalse();
                                assertThat(MDC.get("traceId")).isNull();
                                assertThat(MDC.get("spanId")).isNull();
                                assertThat(MDC.get("requestId")).isNull();
                                fixture.send();
                                isolated.wrap((Runnable) fixture::send).run();
                                if (fail) {
                                    throw failure;
                                }
                                return "ok";
                            });
            Observation worker = Observation.start("worker", fixture.registry);
            try (Observation.Scope original = worker.openScope()) {
                SpanContext before = Span.current().getSpanContext();
                MDC.setContextMap(
                        Map.of(
                                "traceId",
                                "worker-trace",
                                "spanId",
                                "worker-span",
                                "requestId",
                                "worker-request",
                                "tenantId",
                                "worker"));
                Map<String, String> previousMdc = MDC.getCopyOfContextMap();
                if (fail) {
                    assertThatThrownBy(callable::call).isSameAs(failure);
                } else {
                    assertThat(callable.call()).isEqualTo("ok");
                }
                assertThat(fixture.registry.getCurrentObservationScope()).isSameAs(original);
                assertThat(Span.current().getSpanContext()).isEqualTo(before);
                assertThat(MDC.getCopyOfContextMap()).isEqualTo(previousMdc);
                List<SpanData> sent = fixture.exporter.getFinishedSpanItems();
                assertThat(sent).hasSize(2);
                assertThat(sent)
                        .allSatisfy(
                                span -> {
                                    assertThat(span.getParentSpanContext().isValid()).isFalse();
                                    assertThat(span.getTraceId()).isNotEqualTo(before.getTraceId());
                                });
            } catch (Exception unexpected) {
                throw new AssertionError(unexpected);
            } finally {
                worker.stop();
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void business_before_body_after_use_submitter_span_with_optional_full_mdc(
            boolean fullMdc, boolean fail) {
        try (TracingFixture fixture = new TracingFixture()) {
            UnaryOperator<TaskDecorator> outer =
                    fullMdc ? MdcTasks::compose : UnaryOperator.identity();
            TracingTasks composed = new TracingTasks(fixture.registry, outer);
            List<String> phases = new ArrayList<>();
            IllegalStateException failure = new IllegalStateException("expected");
            Runnable check =
                    () -> {
                        assertThat(Span.current().getSpanContext()).isEqualTo(SUBMITTER);
                        assertThat(MDC.get("traceId")).isEqualTo(SUBMITTER.getTraceId());
                        assertThat(MDC.get("spanId")).isEqualTo(SUBMITTER.getSpanId());
                        assertThat(MDC.get("requestId")).isEqualTo("submitter-request");
                        assertThat(MDC.get("tenantId")).isEqualTo(fullMdc ? "submitter" : "worker");
                        fixture.send();
                    };
            TaskDecorator business =
                    task ->
                            () -> {
                                phases.add("before");
                                check.run();
                                try {
                                    task.run();
                                } finally {
                                    phases.add("after");
                                    check.run();
                                }
                            };
            TaskDecorator decorator = composed.compose(business);
            assertThat(composed.compose(decorator)).isSameAs(decorator);
            Runnable wrapped;
            try (Scope ignored = Span.wrap(SUBMITTER).makeCurrent()) {
                MDC.setContextMap(
                        Map.of(
                                "traceId",
                                "forged",
                                "spanId",
                                "forged",
                                "requestId",
                                "submitter-request",
                                "tenantId",
                                "submitter"));
                wrapped =
                        decorator.decorate(
                                () -> {
                                    phases.add("body");
                                    check.run();
                                    if (fail) {
                                        throw failure;
                                    }
                                });
            }
            Observation worker = Observation.start("worker", fixture.registry);
            try (Observation.Scope original = worker.openScope()) {
                SpanContext before = Span.current().getSpanContext();
                MDC.setContextMap(Map.of("requestId", "worker-request", "tenantId", "worker"));
                if (fail) {
                    assertThatThrownBy(wrapped::run).isSameAs(failure);
                } else {
                    wrapped.run();
                }
                assertThat(fixture.registry.getCurrentObservationScope()).isSameAs(original);
                assertThat(Span.current().getSpanContext()).isEqualTo(before);
                assertThat(MDC.getCopyOfContextMap())
                        .containsExactlyInAnyOrderEntriesOf(
                                Map.of("requestId", "worker-request", "tenantId", "worker"));
                assertThat(phases).containsExactly("before", "body", "after");
                assertThat(fixture.exporter.getFinishedSpanItems())
                        .hasSize(3)
                        .allSatisfy(
                                span -> {
                                    assertThat(span.getTraceId()).isEqualTo(SUBMITTER.getTraceId());
                                    assertThat(span.getParentSpanId())
                                            .isEqualTo(SUBMITTER.getSpanId());
                                });
            } finally {
                worker.stop();
            }
        }
    }

    @Test
    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域通过 try-with-resources 关闭。
    void nested_exception_restores_outer_identity_and_error_is_not_wrapped() {
        AssertionError failure = new AssertionError("expected");
        Runnable wrapped;
        try (Scope ignored = Span.wrap(SUBMITTER).makeCurrent()) {
            MDC.put("requestId", "outer");
            wrapped =
                    tasks.wrap(
                            () -> {
                                Runnable nested;
                                try (Scope inner = Span.wrap(WORKER).makeCurrent()) {
                                    MDC.put("requestId", "inner");
                                    nested =
                                            tasks.wrap(
                                                    (Runnable)
                                                            () -> {
                                                                assertThat(MDC.get("requestId"))
                                                                        .isEqualTo("inner");
                                                                assertThat(
                                                                                Span.current()
                                                                                        .getSpanContext())
                                                                        .isEqualTo(WORKER);
                                                                throw failure;
                                                            });
                                }
                                MDC.put("requestId", "outer");
                                assertThatThrownBy(nested::run).isSameAs(failure);
                                assertThat(Span.current().getSpanContext()).isEqualTo(SUBMITTER);
                                assertThat(MDC.get("requestId")).isEqualTo("outer");
                            });
        }
        MDC.clear();
        wrapped.run();
        assertThat(Span.current().getSpanContext().isValid()).isFalse();
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }

    @Test
    void callable_snapshot_is_reusable_and_concurrent_with_full_mdc() throws Exception {
        TracingTasks composed = new TracingTasks(registry, MdcTasks::compose);
        Callable<String> wrapped;
        try (Scope ignored = Span.wrap(SUBMITTER).makeCurrent()) {
            MDC.setContextMap(Map.of("requestId", "r", "tenantId", "t"));
            wrapped =
                    composed.wrap(
                            () -> {
                                assertThat(Span.current().getSpanContext()).isEqualTo(SUBMITTER);
                                return MDC.get("requestId") + MDC.get("tenantId");
                            });
        }
        MDC.clear();
        var executor = Executors.newFixedThreadPool(2);
        try {
            assertThat(executor.invokeAll(List.of(wrapped, wrapped, wrapped)))
                    .allSatisfy(result -> assertThat(result.get()).isEqualTo("rt"));
            assertThat(wrapped.call()).isEqualTo("rt");
            assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void checked_callable_failure_keeps_identity_and_full_mdc_restoration() {
        IOException failure = new IOException("expected");
        TracingTasks composed = new TracingTasks(registry, MdcTasks::compose);
        Callable<String> wrapped;
        try (Scope ignored = Span.wrap(SUBMITTER).makeCurrent()) {
            MDC.setContextMap(Map.of("requestId", "submitter", "tenantId", "tenant"));
            wrapped =
                    composed.wrap(
                            () -> {
                                assertThat(Span.current().getSpanContext()).isEqualTo(SUBMITTER);
                                assertThat(MDC.get("requestId")).isEqualTo("submitter");
                                MDC.put("extra", "task-value");
                                throw failure;
                            });
        }
        try (Scope ignored = Span.wrap(WORKER).makeCurrent()) {
            MDC.setContextMap(Map.of("requestId", "worker", "tenantId", "worker"));
            assertThatThrownBy(wrapped::call).isSameAs(failure);
            assertThatThrownBy(wrapped::call).isSameAs(failure);
            assertThat(Span.current().getSpanContext()).isEqualTo(WORKER);
            assertThat(MDC.getCopyOfContextMap())
                    .containsExactlyInAnyOrderEntriesOf(
                            Map.of("requestId", "worker", "tenantId", "worker"));
        }
    }

    @Test
    void caller_runs_policy_restores_calling_thread_and_worker_reuse_has_no_identity_leak()
            throws Exception {
        ThreadPoolExecutor executor =
                new ThreadPoolExecutor(
                        1,
                        1,
                        0,
                        TimeUnit.MILLISECONDS,
                        new SynchronousQueue<>(),
                        new ThreadPoolExecutor.CallerRunsPolicy());
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        executor.execute(
                () -> {
                    entered.countDown();
                    try {
                        assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            Runnable wrapped;
            try (Scope ignored = Span.wrap(SUBMITTER).makeCurrent()) {
                MDC.put("requestId", "caller");
                wrapped =
                        tasks.wrap(
                                () -> {
                                    assertThat(Span.current().getSpanContext())
                                            .isEqualTo(SUBMITTER);
                                    assertThat(MDC.get("requestId")).isEqualTo("caller");
                                });
            }
            try (Scope ignored = Span.wrap(WORKER).makeCurrent()) {
                MDC.put("requestId", "old");
                executor.execute(wrapped);
                assertThat(Span.current().getSpanContext()).isEqualTo(WORKER);
                assertThat(MDC.get("requestId")).isEqualTo("old");
            }
        } finally {
            release.countDown();
            executor.shutdown();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        var single = Executors.newSingleThreadExecutor();
        try {
            MDC.put("requestId", "first");
            assertThat(
                            single.submit(tasks.wrap((Callable<String>) () -> MDC.get("requestId")))
                                    .get(5, TimeUnit.SECONDS))
                    .isEqualTo("first");
            MDC.clear();
            assertThat(single.submit(() -> MDC.get("requestId")).get(5, TimeUnit.SECONDS)).isNull();
        } finally {
            single.shutdownNow();
        }
    }

    @Test
    void null_tasks_and_constructor_dependencies_are_rejected() {
        assertThatThrownBy(() -> tasks.wrap((Runnable) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tasks.wrap((Callable<?>) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tasks.compose(null).decorate(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TracingTasks(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static final class TracingFixture implements AutoCloseable {
        private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
        private final SdkTracerProvider provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                        .build();
        private final ObservationRegistry registry = ObservationRegistry.create();

        TracingFixture() {
            var nativeTracer = provider.get("task-test");
            var tracer = new OtelTracer(nativeTracer, new OtelCurrentTraceContext(), event -> {});
            var propagator =
                    new OtelPropagator(
                            ContextPropagators.create(W3CTraceContextPropagator.getInstance()),
                            nativeTracer);
            registry.observationConfig()
                    .observationHandler(
                            new ObservationHandler.FirstMatchingCompositeObservationHandler(
                                    new PropagatingSenderTracingObservationHandler<>(
                                            tracer, propagator),
                                    new DefaultTracingObservationHandler(tracer)));
        }

        void send() {
            SenderContext<Map<String, String>> context = new SenderContext<>(Map::put);
            context.setCarrier(new HashMap<>());
            Observation sender = Observation.start("rpc", () -> context, registry);
            try (Observation.Scope ignored = sender.openScope()) {
                assertThat(context.getCarrier()).containsKey("traceparent");
            } finally {
                sender.stop();
            }
        }

        @Override
        public void close() {
            provider.close();
        }
    }
}
