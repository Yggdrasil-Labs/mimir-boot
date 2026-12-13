package com.yggdrasil.labs.tracing.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.autoconfigure.observation.ObservationAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.tracing.MicrometerTracingAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.sun.net.httpserver.HttpServer;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.proto.collector.trace.v1.ExportTraceServiceRequest;
import io.opentelemetry.sdk.trace.SdkTracerProvider;

class TracingOtlpIntegrationTest {
    @Test
    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域通过 try-with-resources 关闭。
    void bootPipelineSendsOneSanitizedSpanToTheConfiguredPath() throws Exception {
        var requests = new LinkedBlockingQueue<Received>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        requests.offer(
                                new Received(
                                        exchange.getRequestURI().getRawPath(),
                                        exchange.getRequestHeaders().getFirst("Content-Type"),
                                        exchange.getRequestBody().readAllBytes()));
                        exchange.sendResponseHeaders(200, -1);
                    }
                });
        server.start();
        try {
            runner(server.getAddress().getPort())
                    .run(
                            context -> {
                                assertThat(context).hasSingleBean(SdkTracerProvider.class);
                                var provider = context.getBean(SdkTracerProvider.class);
                                var registry = context.getBean(ObservationRegistry.class);
                                var observation =
                                        Observation.start("probe.private-marker", registry)
                                                .lowCardinalityKeyValue("secret", "private-marker");
                                String traceId;
                                String spanId;
                                try (var scope = observation.openScope()) {
                                    var identity = Span.current().getSpanContext();
                                    traceId = identity.getTraceId();
                                    spanId = identity.getSpanId();
                                    observation.error(new IllegalStateException("private-marker"));
                                } finally {
                                    observation.stop();
                                }
                                assertThat(
                                                provider.forceFlush()
                                                        .join(7, TimeUnit.SECONDS)
                                                        .isSuccess())
                                        .isTrue();
                                var received = requests.poll(2, TimeUnit.SECONDS);
                                assertThat(received).isNotNull();
                                assertThat(received.path()).isEqualTo("/V1/T%2Fraces");
                                assertThat(received.contentType())
                                        .isEqualTo("application/x-protobuf");
                                String payload =
                                        new String(received.payload(), StandardCharsets.ISO_8859_1);
                                assertThat(payload)
                                        .contains("java.lang.IllegalStateException")
                                        .doesNotContain("private-marker");
                                assertDecodedSpan(received.payload(), traceId, spanId);
                                assertThat(requests).isEmpty();
                            });
        } finally {
            server.stop(0);
        }
    }

    private static void assertDecodedSpan(byte[] payload, String traceId, String spanId)
            throws IOException {
        var decoded = ExportTraceServiceRequest.parseFrom(payload);
        assertThat(decoded.getResourceSpansList()).hasSize(1);
        var resource = decoded.getResourceSpans(0);
        assertThat(resource.getSchemaUrl()).isEmpty();
        assertThat(resource.getResource().getAttributesList())
                .singleElement()
                .satisfies(
                        attribute -> {
                            assertThat(attribute.getKey()).isEqualTo("service.name");
                            assertThat(attribute.getValue().getStringValue())
                                    .isEqualTo("unknown_service");
                        });
        assertThat(resource.getScopeSpansList()).hasSize(1);
        var scope = resource.getScopeSpans(0);
        assertThat(scope.getSchemaUrl()).isEmpty();
        assertThat(scope.getScope().getName()).isEmpty();
        assertThat(scope.getScope().getVersion()).isEmpty();
        assertThat(scope.getScope().getAttributesList()).isEmpty();
        assertThat(scope.getSpansList()).hasSize(1);
        var span = scope.getSpans(0);
        assertThat(HexFormat.of().formatHex(span.getTraceId().toByteArray())).isEqualTo(traceId);
        assertThat(HexFormat.of().formatHex(span.getSpanId().toByteArray())).isEqualTo(spanId);
        assertThat(span.getTraceState()).isEmpty();
        assertThat(span.getEndTimeUnixNano()).isGreaterThanOrEqualTo(span.getStartTimeUnixNano());
    }

    @Test
    void slowCollectorBoundsFlushAndDoesNotResendOnRepeatedClose() throws Exception {
        var connected = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var connections = new AtomicInteger();
        var executor = Executors.newCachedThreadPool();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext(
                "/",
                exchange -> {
                    try (exchange) {
                        exchange.getRequestBody().readAllBytes();
                        connections.incrementAndGet();
                        connected.countDown();
                        if (release.await(15, TimeUnit.SECONDS)) {
                            exchange.sendResponseHeaders(200, -1);
                        }
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                });
        server.start();
        try {
            runner(server.getAddress().getPort())
                    .run(
                            context -> {
                                var provider = context.getBean(SdkTracerProvider.class);
                                var tracer = provider.get("slow-collector");
                                tracer.spanBuilder("before-flush").startSpan().end();
                                long flushStart = System.nanoTime();
                                var flush = provider.forceFlush();
                                assertThat(connected.await(3, TimeUnit.SECONDS)).isTrue();
                                assertThat(flush.join(10, TimeUnit.SECONDS).isDone()).isTrue();
                                assertThat(Duration.ofNanos(System.nanoTime() - flushStart))
                                        .isBetween(Duration.ofSeconds(4), Duration.ofSeconds(9));

                                tracer.spanBuilder("before-close").startSpan().end();
                                long closeStart = System.nanoTime();
                                context.close();
                                context.close();
                                assertThat(Duration.ofNanos(System.nanoTime() - closeStart))
                                        .isLessThan(Duration.ofSeconds(15));
                                assertThat(connections.get()).isEqualTo(2);
                            });
        } finally {
            release.countDown();
            server.stop(0);
            executor.shutdownNow();
        }
    }

    private ApplicationContextRunner runner(int port) {
        return new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                TracingAutoConfiguration.class,
                                TracingPipelineAutoConfiguration.class,
                                TracingBootExporterAutoConfiguration.class,
                                org.springframework.boot.actuate.autoconfigure.opentelemetry
                                        .OpenTelemetryAutoConfiguration.class,
                                org.springframework.boot.actuate.autoconfigure.tracing
                                        .OpenTelemetryAutoConfiguration.class,
                                MicrometerTracingAutoConfiguration.class,
                                ObservationAutoConfiguration.class))
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "mimir.boot.tracing.export.enabled=true",
                        "mimir.boot.tracing.export.endpoint=http://127.0.0.1:"
                                + port
                                + "/V1/T%2Fraces",
                        "management.tracing.sampling.probability=1",
                        "management.tracing.baggage.enabled=false",
                        "management.tracing.propagation.type=w3c");
    }

    private record Received(String path, String contentType, byte[] payload) {}
}
