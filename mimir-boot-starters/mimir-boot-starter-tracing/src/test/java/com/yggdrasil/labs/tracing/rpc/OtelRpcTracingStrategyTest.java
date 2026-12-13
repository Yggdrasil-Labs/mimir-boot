package com.yggdrasil.labs.tracing.rpc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.HashMap;
import java.util.OptionalInt;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class OtelRpcTracingStrategyTest {
    @Test
    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域通过 try-with-resources 关闭。
    void clientAndServerShareWireContextAndFinishOnce() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            var tracer = provider.get("test");
            var strategy = new OtelRpcTracingStrategy(tracer);
            var metadata =
                    RpcCallMetadata.builder()
                            .protocol("dubbo")
                            .service("test.Service")
                            .method("call")
                            .build();
            var root = tracer.spanBuilder("root").startSpan();
            var fields = new HashMap<String, String>();
            try (var parentScope = root.makeCurrent()) {
                var client =
                        strategy.startClient(
                                metadata,
                                (key, value) -> {
                                    if (value == null) {
                                        fields.remove(key);
                                    } else {
                                        fields.put(key, value);
                                    }
                                });
                try (var clientScope = client.openScope()) {
                    assertThat(Span.current().getSpanContext()).isNotEqualTo(root.getSpanContext());
                }
                assertThat(Span.current()).isSameAs(root);
                var server = strategy.startServer(metadata, fields::get);
                try (var serverScope = server.openScope()) {
                    assertThat(Span.current().getSpanContext().getTraceId())
                            .isEqualTo(root.getSpanContext().getTraceId());
                }
                server.finish(RpcCallResult.success(Duration.ZERO), OptionalInt.empty());
                client.finish(RpcCallResult.success(Duration.ZERO), OptionalInt.of(404));
                client.finish(RpcCallResult.success(Duration.ZERO), OptionalInt.empty());
            } finally {
                root.end();
            }
            var spans = data.getFinishedSpanItems();
            assertThat(spans)
                    .extracting(span -> span.getKind())
                    .containsExactly(SpanKind.SERVER, SpanKind.CLIENT, SpanKind.INTERNAL);
            assertThat(spans.get(0).getParentSpanId()).isEqualTo(spans.get(1).getSpanId());
            assertThat(spans.get(1).getParentSpanId()).isEqualTo(root.getSpanContext().getSpanId());
            assertThat(spans.get(1).getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(fields).containsOnlyKeys("traceparent");
        }
    }

    @Test
    void startClientIsolatesInjectionFailureEndsSpanWithErrorAndHandlesBlankProtocol() {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            var strategy = new OtelRpcTracingStrategy(provider.get("test"));
            var metadata =
                    RpcCallMetadata.builder()
                            .protocol("   ")
                            .service("test.Service")
                            .method("failInject")
                            .build();
            RpcTraceCall call =
                    strategy.startClient(
                            metadata,
                            (k, v) -> {
                                throw new IllegalStateException("header fail");
                            });
            assertThat(call).isSameAs(RpcTraceCall.noop());
            assertThat(call.openScope()).isSameAs(RpcTraceScope.noop());

            assertThat(data.getFinishedSpanItems()).hasSize(1);
            var span = data.getFinishedSpanItems().get(0);
            assertThat(span.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(span.getAttributes().get(AttributeKey.stringKey("rpc.system")))
                    .isEqualTo("rpc");
        }
    }

    @Test
    void startServerIsolatesReaderFailureAndServerMarksOnly5xxOrFailureAsError() throws Exception {
        var data = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(data))
                        .build()) {
            var strategy = new OtelRpcTracingStrategy(provider.get("test"));
            var metadata =
                    RpcCallMetadata.builder()
                            .protocol("http")
                            .service("orders")
                            .method("GET")
                            .build();

            assertThat(
                            strategy.startServer(
                                    metadata,
                                    key -> {
                                        throw new IllegalStateException("reader boom");
                                    }))
                    .isSameAs(RpcTraceCall.noop());

            RpcTraceCall server404 = strategy.startServer(metadata, key -> null);
            server404.finish(RpcCallResult.success(Duration.ZERO), OptionalInt.of(404));

            RpcTraceCall server500 = strategy.startServer(metadata, key -> null);
            var executor = Executors.newFixedThreadPool(2);
            try {
                var ready = new CountDownLatch(2);
                var go = new CountDownLatch(1);
                var failure = new IllegalArgumentException("secret message");
                Runnable finishTask =
                        () -> {
                            ready.countDown();
                            try {
                                go.await(5, TimeUnit.SECONDS);
                            } catch (InterruptedException interrupted) {
                                Thread.currentThread().interrupt();
                            }
                            server500.finish(
                                    RpcCallResult.failure(Duration.ZERO, failure),
                                    OptionalInt.of(500));
                        };
                var f1 = executor.submit(finishTask);
                var f2 = executor.submit(finishTask);
                assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
                go.countDown();
                f1.get(5, TimeUnit.SECONDS);
                f2.get(5, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
            }

            var spans = data.getFinishedSpanItems();
            assertThat(spans).hasSize(2);
            assertThat(spans.get(0).getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
            assertThat(spans.get(0).getAttributes().get(AttributeKey.longKey("http.status_code")))
                    .isEqualTo(404L);
            assertThat(spans.get(1).getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
            assertThat(spans.get(1).getEvents())
                    .singleElement()
                    .satisfies(
                            event -> {
                                assertThat(event.getName()).isEqualTo("exception");
                                assertThat(
                                                event.getAttributes()
                                                        .get(
                                                                AttributeKey.stringKey(
                                                                        "exception.type")))
                                        .isEqualTo(IllegalArgumentException.class.getName());
                                assertThat(event.getAttributes().asMap()).hasSize(1);
                            });
        }
    }
}
