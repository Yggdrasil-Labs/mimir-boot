package com.yggdrasil.labs.tracing.web;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.ErrorPage;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;

import com.yggdrasil.labs.tracing.task.TracingTasks;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

/** 验证真实 Tomcat 的异步错误页先完成，再提交唯一入口终态。 */
class TracingServletLifecycleTest {
    private static final String TRACE_ID = "12345678901234567890123456789012";
    private static final String PARENT_ID = "1234567890123456";

    @ParameterizedTest
    @ValueSource(strings = {"direct", "registration", "proxy"})
    void applicationObservationFilterIsDiagnosedBeforeServletRegistration(String kind) {
        assertThatThrownBy(() -> start(false, "--test.application-observation=" + kind))
                .hasStackTraceContaining("ServerHttpObservationFilter")
                .hasStackTraceContaining("applicationObservation")
                .hasStackTraceContaining("mimir.boot.web.enabled");
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "true,direct", "false,direct",
        "true,proxy", "false,proxy",
        "true,class", "false,class",
        "true,context", "false,context",
        "true,attribute", "false,attribute"
    })
    @ExtendWith(OutputCaptureExtension.class)
    void programmaticObservationFilterIsRejectedAtStartup(
            boolean initializerFirst, String proxy, CapturedOutput output) {
        assertThatThrownBy(
                        () -> {
                            try (var context =
                                    start(
                                            false,
                                            "--test.programmatic-observation=true",
                                            "--test.programmatic-proxy=" + proxy,
                                            "--test.initializer-first=" + initializerFirst,
                                            "--logging.level.org.apache.catalina.core=ERROR")) {
                                assertThat(context.getWebServer()).isNotNull();
                            }
                        })
                .hasStackTraceContaining("Unable to start");
        assertThat(output)
                .contains("ServerHttpObservationFilter")
                .contains("programmaticObservation")
                .contains("mimir.boot.web.enabled");
    }

    @ParameterizedTest
    @MethodSource("ambientIngressPipelines")
    void incomingParentIsIndependentOfAmbientContext(
            boolean nativePipeline, boolean ambientObservation) throws Exception {
        var properties = new java.util.ArrayList<String>();
        properties.add("--test.ambient=true");
        properties.add("--test.ambient-observation=" + ambientObservation);
        if (!nativePipeline) {
            properties.add(
                    "--spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration");
        }
        try (var context = start(false, properties.toArray(String[]::new))) {
            var exporter = context.getBean(InMemorySpanExporter.class);
            var probe = context.getBean(Probe.class);
            var client = HttpClient.newHttpClient();
            for (String incoming :
                    List.of("", "invalid", "00-" + TRACE_ID + "-" + PARENT_ID + "-01")) {
                for (String path :
                        List.of("/mvc/ok", "/mvc/callable", "/mvc/default-error/send-error")) {
                    exporter.reset();
                    var request = HttpRequest.newBuilder(uri(context, path));
                    if (!incoming.isEmpty()) {
                        request.header("traceparent", incoming);
                    }
                    var response =
                            client.send(request.build(), HttpResponse.BodyHandlers.ofString());
                    assertThat(response.statusCode())
                            .isEqualTo(path.endsWith("send-error") ? 502 : 200);
                    awaitSpans(exporter, 2);
                    var servers =
                            exporter.getFinishedSpanItems().stream()
                                    .filter(span -> span.getKind() == SpanKind.SERVER)
                                    .toList();
                    assertThat(servers).hasSize(1);
                    var server = servers.get(0);
                    if (incoming.startsWith("00-")) {
                        assertThat(server.getTraceId()).isEqualTo(TRACE_ID);
                        assertThat(server.getParentSpanId()).isEqualTo(PARENT_ID);
                    } else {
                        assertThat(server.getTraceId()).isNotEqualTo(probe.ambientTrace);
                        assertThat(server.getParentSpanId()).isEqualTo("0000000000000000");
                    }
                    assertThat(response.headers().allValues("X-Trace-Id"))
                            .containsExactly(server.getTraceId());
                    assertThat(probe.ambientRestored).isTrue();
                }
            }
        }
    }

    private static Stream<Arguments> ambientIngressPipelines() {
        return Stream.of(
                Arguments.of(true, false),
                Arguments.of(true, true),
                Arguments.of(false, false),
                Arguments.of(false, true));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void asyncErrorPageKeepsEntryOpenUntilContainerCompletion(boolean accessLog) throws Exception {
        try (var context = start(accessLog)) {
            var probe = context.getBean(Probe.class);
            var exporter = context.getBean(InMemorySpanExporter.class);
            var response =
                    HttpClient.newHttpClient()
                            .sendAsync(
                                    HttpRequest.newBuilder(uri(context, "/async-error"))
                                            .header(
                                                    "traceparent",
                                                    "00-" + TRACE_ID + "-" + PARENT_ID + "-01")
                                            .header("X-Request-Id", "joint-request-1")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(probe.errorEntered.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                assertThat(probe.errorSpan).isEqualTo(probe.entrySpan);
                assertThat(probe.errorTrace).isEqualTo(TRACE_ID);
                assertThat(exporter.getFinishedSpanItems()).isEmpty();
            } finally {
                probe.releaseError.countDown();
            }
            var result = response.get(5, TimeUnit.SECONDS);
            assertThat(result.statusCode()).isEqualTo(503);
            assertThat(result.headers().allValues("X-Trace-Id")).containsExactly(TRACE_ID);
            assertThat(result.headers().allValues("X-Request-Id"))
                    .containsExactly("joint-request-1");
            awaitSpans(exporter, 1);
            var span = exporter.getFinishedSpanItems().get(0);
            assertThat(span.getKind()).isEqualTo(SpanKind.SERVER);
            assertThat(span.getTraceId()).isEqualTo(TRACE_ID);
            assertThat(span.getParentSpanId()).isEqualTo(PARENT_ID);
            assertThat(probe.unfinishedAtErrorRelease).isTrue();
            assertThat(span.getEndEpochNanos() - span.getStartEpochNanos())
                    .isGreaterThanOrEqualTo(probe.errorWaitNanos);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void nativeAndFallbackPipelinesKeepOneServerAndOneMetric(boolean nativePipeline)
            throws Exception {
        String[] properties =
                nativePipeline
                        ? new String[0]
                        : new String[] {
                            "--spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration"
                        };
        try (var context = start(true, properties)) {
            var exporter = context.getBean(InMemorySpanExporter.class);
            var registry = context.getBean(io.micrometer.core.instrument.MeterRegistry.class);
            try (var logs = new AccessCapture()) {
                var result =
                        HttpClient.newHttpClient()
                                .send(
                                        HttpRequest.newBuilder(uri(context, "/mvc/ok"))
                                                .header(
                                                        "traceparent",
                                                        "00-" + TRACE_ID + "-" + PARENT_ID + "-01")
                                                .header("X-Request-Id", "joint-request-1")
                                                .header("X-Preseed-Request-Id", "filter-1")
                                                .build(),
                                        HttpResponse.BodyHandlers.ofString());
                assertThat(result.statusCode()).isEqualTo(200);
                awaitSpans(exporter, 1);
                assertThat(exporter.getFinishedSpanItems().get(0).getKind())
                        .isEqualTo(SpanKind.SERVER);
                assertThat(exporter.getFinishedSpanItems().get(0).getTraceId()).isEqualTo(TRACE_ID);
                assertThat(result.headers().allValues("X-Request-Id")).containsExactly("filter-1");
                assertThat(context.getBean(Probe.class).businessRequestId).isEqualTo("filter-1");
                assertThat(logs.values).hasSize(1);
                assertThat(logs.values.get(0))
                        .containsEntry("traceId", TRACE_ID)
                        .containsEntry("requestId", "filter-1");
                awaitTimer(registry, "http.server.requests");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void mvcServerRetainsStableMethodRouteAndFinalStatus(boolean nativePipeline) throws Exception {
        String[] properties =
                nativePipeline
                        ? new String[0]
                        : new String[] {
                            "--spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration"
                        };
        try (var context = start(true, properties)) {
            var response =
                    HttpClient.newHttpClient()
                            .send(
                                    sampledRequest(
                                                    context,
                                                    "/mvc/items/private-order?token=private")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            var exporter = context.getBean(InMemorySpanExporter.class);
            awaitSpans(exporter, 1);
            var span = exporter.getFinishedSpanItems().get(0);
            assertThat(span.getKind()).isEqualTo(SpanKind.SERVER);
            assertThat(span.getAttributes().get(stringKey("http.method"))).isEqualTo("GET");
            assertThat(span.getAttributes().get(stringKey("http.route")))
                    .isEqualTo("/mvc/items/{id}");
            assertThat(span.getAttributes().get(longKey("http.status_code"))).isEqualTo(200L);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"sync", "callable", "deferred", "send-error"})
    void defaultErrorDispatchRetainsOriginalRouteForSpanAndMetric(String kind) throws Exception {
        try (var context = start(false, "--mimir.boot.exception.enabled=false")) {
            var response =
                    HttpClient.newHttpClient()
                            .send(
                                    sampledRequest(context, "/mvc/default-error/" + kind).build(),
                                    HttpResponse.BodyHandlers.ofString());
            int expectedStatus = "send-error".equals(kind) ? 502 : 500;
            assertThat(response.statusCode()).isEqualTo(expectedStatus);
            var exporter = context.getBean(InMemorySpanExporter.class);
            awaitSpans(exporter, 1);
            var span = exporter.getFinishedSpanItems().get(0);
            assertThat(span.getAttributes().get(stringKey("http.route")))
                    .isEqualTo("/mvc/default-error/{kind}");
            assertThat(span.getAttributes().get(longKey("http.status_code")))
                    .isEqualTo((long) expectedStatus);
            var registry = context.getBean(io.micrometer.core.instrument.MeterRegistry.class);
            awaitTimer(registry, "http.server.requests");
            assertThat(registry.get("http.server.requests").timers())
                    .singleElement()
                    .satisfies(
                            timer -> {
                                assertThat(timer.getId().getTag("uri"))
                                        .isEqualTo("/mvc/default-error/{kind}");
                                assertThat(timer.getId().getTag("status"))
                                        .isEqualTo("" + expectedStatus);
                            });
            assertThat(context.getBean(Probe.class).dispatchTypes).contains(DispatcherType.ERROR);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/mvc/callable", "/mvc/deferred"})
    void mvcAsyncDispatchKeepsOneEntryAndFinalMetric(String path) throws Exception {
        try (var context = start(true)) {
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, path))
                                            .header(
                                                    "traceparent",
                                                    "00-" + TRACE_ID + "-" + PARENT_ID + "-01")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(200);
            var exporter = context.getBean(InMemorySpanExporter.class);
            awaitSpans(exporter, 1);
            assertThat(exporter.getFinishedSpanItems().get(0).getKind()).isEqualTo(SpanKind.SERVER);
            assertThat(exporter.getFinishedSpanItems().get(0).getTraceId()).isEqualTo(TRACE_ID);
            assertThat(result.headers().allValues("X-Trace-Id")).containsExactly(TRACE_ID);
            assertThat(
                            context.getBean(io.micrometer.core.instrument.MeterRegistry.class)
                                    .get("http.server.requests")
                                    .timer()
                                    .count())
                    .isEqualTo(1);
        }
    }

    @ParameterizedTest
    @MethodSource("mvcAsyncFailures")
    void mvcAsyncFailureAndTimeoutEndOnlyAfterFinalDispatch(
            boolean nativePipeline, String kind, String outcome, int status) throws Exception {
        var properties = new java.util.ArrayList<String>();
        properties.add("--mimir.boot.exception.enabled=false");
        if (!nativePipeline) {
            properties.add(
                    "--spring.autoconfigure.exclude=org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration");
        }
        try (var context = start(true, properties.toArray(String[]::new));
                var logs = new AccessCapture();
                var businessLogs = new AccessCapture("tracing.mvc.business")) {
            var probe = context.getBean(Probe.class);
            var exporter = context.getBean(InMemorySpanExporter.class);
            var response =
                    HttpClient.newHttpClient()
                            .sendAsync(
                                    sampledRequest(context, "/mvc/" + kind + "/" + outcome)
                                            .header("X-Request-Id", "joint-request-1")
                                            .header("X-Preseed-Request-Id", "filter-1")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            try {
                assertThat(probe.asyncEntered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(exporter.getFinishedSpanItems()).isEmpty();
                if (outcome.startsWith("timeout")) {
                    assertThat(probe.timeoutEntered.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(exporter.getFinishedSpanItems()).isEmpty();
                    probe.releaseTimeout.countDown();
                } else {
                    probe.releaseAsync.countDown();
                }
                if (status >= 500) {
                    assertThat(probe.errorEntered.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(probe.errorSpan).isEqualTo(probe.entrySpan);
                    assertThat(probe.errorTrace).isEqualTo(TRACE_ID);
                    assertThat(exporter.getFinishedSpanItems()).isEmpty();
                    probe.releaseError.countDown();
                }
                var result = response.get(5, TimeUnit.SECONDS);
                assertThat(result.statusCode()).isEqualTo(status);
                assertThat(result.body())
                        .isEqualTo(status == 200 ? "timeout-fallback" : "unavailable");
                assertThat(result.headers().allValues("X-Trace-Id")).containsExactly(TRACE_ID);
                assertThat(result.headers().allValues("X-Request-Id")).containsExactly("filter-1");
                awaitContainerLogs(probe, 1);
                awaitSpans(exporter, 1);
                var span = exporter.getFinishedSpanItems().get(0);
                assertThat(span.getKind()).isEqualTo(SpanKind.SERVER);
                assertThat(span.getTraceId()).isEqualTo(TRACE_ID);
                assertThat(span.getParentSpanId()).isEqualTo(PARENT_ID);
                assertThat(span.getSpanId()).isEqualTo(probe.entrySpan);
                assertThat(span.getAttributes().get(longKey("http.status_code")))
                        .isEqualTo((long) status);
                assertThat(span.getAttributes().get(stringKey("http.route")))
                        .isEqualTo("/mvc/" + kind + "/{outcome}");
                assertThat(span.getStatus().getStatusCode())
                        .isEqualTo(
                                status >= 500
                                        ? io.opentelemetry.api.trace.StatusCode.ERROR
                                        : io.opentelemetry.api.trace.StatusCode.UNSET);
                if (status >= 500) {
                    assertThat(probe.unfinishedAtErrorRelease).isTrue();
                    assertThat(span.getEndEpochNanos() - span.getStartEpochNanos())
                            .isGreaterThanOrEqualTo(probe.errorWaitNanos);
                }
                if ("failure".equals(outcome)) {
                    assertThat(span.getEvents())
                            .anySatisfy(
                                    event ->
                                            assertThat(
                                                            event.getAttributes()
                                                                    .get(
                                                                            stringKey(
                                                                                    "exception.type")))
                                                    .isEqualTo(
                                                            IllegalArgumentException.class
                                                                    .getName()));
                }
                assertThat(probe.dispatchTypes)
                        .startsWith(DispatcherType.REQUEST, DispatcherType.ASYNC);
                assertThat(probe.dispatchTypes.contains(DispatcherType.ERROR))
                        .isEqualTo(status >= 500);
                var registry = context.getBean(io.micrometer.core.instrument.MeterRegistry.class);
                assertThat(
                                registry.get("http.server.requests")
                                        .tag("status", "" + status)
                                        .timer()
                                        .count())
                        .isEqualTo(1);
                assertThat(registry.get("http.server.requests").timers())
                        .extracting(io.micrometer.core.instrument.Timer::count)
                        .containsExactly(1L);
                assertThat(logs.values).hasSize(1);
                assertThat(businessLogs.values)
                        .hasSize("callable".equals(kind) || "failure".equals(outcome) ? 2 : 1);
                java.util.stream.Stream.concat(logs.values.stream(), businessLogs.values.stream())
                        .forEach(
                                value ->
                                        assertThat(value)
                                                .containsEntry("traceId", TRACE_ID)
                                                .containsEntry("spanId", probe.entrySpan)
                                                .containsEntry("requestId", "filter-1"));
                assertRestoredContainerThreads(probe);
            } finally {
                probe.releaseAsync.countDown();
                probe.releaseTimedOutTask.complete(null);
                probe.releaseTimeout.countDown();
                probe.releaseError.countDown();
            }
        }
    }

    private static Stream<Arguments> mvcAsyncFailures() {
        return Stream.of(true, false)
                .flatMap(
                        nativePipeline ->
                                Stream.of("callable", "deferred")
                                        .flatMap(
                                                kind ->
                                                        Stream.of(
                                                                Arguments.of(
                                                                        nativePipeline,
                                                                        kind,
                                                                        "failure",
                                                                        500),
                                                                Arguments.of(
                                                                        nativePipeline,
                                                                        kind,
                                                                        "timeout",
                                                                        503),
                                                                Arguments.of(
                                                                        nativePipeline,
                                                                        kind,
                                                                        "timeout-fallback",
                                                                        200))));
    }

    private static HttpRequest.Builder sampledRequest(
            ServletWebServerApplicationContext context, String path) {
        return HttpRequest.newBuilder(uri(context, path))
                .timeout(Duration.ofSeconds(10))
                .header("traceparent", "00-" + TRACE_ID + "-" + PARENT_ID + "-01");
    }

    private static void assertRestoredContainerThreads(Probe probe) {
        assertThat(probe.containerLogs)
                .isNotEmpty()
                .allSatisfy(
                        snapshot -> {
                            assertThat(snapshot.retainedLifecycle()).isFalse();
                            assertThat(snapshot.activeTrace())
                                    .isEqualTo("00000000000000000000000000000000");
                            assertThat(snapshot.mdcTrace()).isNull();
                        });
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "/mvc/ok,true",
        "/mvc/ok,false",
        "/mvc/callable,true",
        "/mvc/callable,false",
        "/mvc/deferred,true",
        "/mvc/deferred,false"
    })
    void predicateAllowsOneSampledRequestAndRejectsAnotherAcrossRedispatch(
            String rejectedPath, boolean presetTrace) throws Exception {
        try (var context = start(true)) {
            var rejected = new java.util.concurrent.atomic.AtomicInteger();
            context.getBean(io.micrometer.observation.ObservationRegistry.class)
                    .observationConfig()
                    .observationPredicate(
                            (name, observationContext) -> {
                                if (observationContext
                                                instanceof
                                                org.springframework.http.server.observation
                                                                        .ServerRequestObservationContext
                                                                server
                                        && rejectedPath.equals(
                                                server.getCarrier().getRequestURI())) {
                                    rejected.incrementAndGet();
                                    return false;
                                }
                                return true;
                            });
            var client = HttpClient.newHttpClient();
            var allowed =
                    client.send(
                            sampledRequest(context, "/mvc/allowed").build(),
                            HttpResponse.BodyHandlers.ofString());
            assertThat(allowed.statusCode()).isEqualTo(200);
            assertThat(allowed.body()).isEqualTo("ok");
            assertThat(allowed.headers().allValues("X-Trace-Id")).containsExactly(TRACE_ID);
            var probe = context.getBean(Probe.class);
            awaitContainerLogs(probe, 1);
            var exporter = context.getBean(InMemorySpanExporter.class);
            awaitSpans(exporter, 1);
            var registry = context.getBean(io.micrometer.core.instrument.MeterRegistry.class);
            assertThat(registry.get("http.server.requests").timer().count()).isEqualTo(1);

            var request =
                    sampledRequest(context, rejectedPath)
                            .header("X-Preseed-Request-Id", "filter-1")
                            .header("X-Request-Id", "joint-request-1");
            if (presetTrace) {
                request.header("X-Preseed-Trace-Id", "application-trace");
            }
            var denied = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            assertThat(denied.statusCode()).isEqualTo(200);
            assertThat(denied.body()).isEqualTo("ok");
            assertThat(denied.headers().allValues("X-Trace-Id"))
                    .containsExactlyElementsOf(
                            presetTrace ? List.of("application-trace") : List.of());
            assertThat(denied.headers().allValues("X-Request-Id")).containsExactly("filter-1");
            awaitContainerLogs(probe, 2);
            assertThat(rejected).hasValue(1);
            assertThat(exporter.getFinishedSpanItems()).hasSize(1);
            assertThat(registry.get("http.server.requests").timer().count()).isEqualTo(1);
            assertThat(registry.find("http.server.requests").tag("uri", rejectedPath).timer())
                    .isNull();
            assertThat(probe.dispatchTypes)
                    .containsExactlyElementsOf(
                            rejectedPath.equals("/mvc/ok")
                                    ? List.of(DispatcherType.REQUEST, DispatcherType.REQUEST)
                                    : List.of(
                                            DispatcherType.REQUEST,
                                            DispatcherType.REQUEST,
                                            DispatcherType.ASYNC));
            assertRestoredContainerThreads(probe);
        }
    }

    @org.junit.jupiter.api.Test
    void rejectedRequestKeepsPresetTraceButStillUnifiesRequestId() throws Exception {
        try (var context = start(true)) {
            context.getBean(io.micrometer.observation.ObservationRegistry.class)
                    .observationConfig()
                    .observationPredicate(
                            (name, observationContext) ->
                                    !(observationContext
                                                    instanceof
                                                    org.springframework.http.server.observation
                                                                            .ServerRequestObservationContext
                                                                    server)
                                            || !server.getCarrier()
                                                    .getRequestURI()
                                                    .equals("/mvc/ok"));
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, "/mvc/ok"))
                                            .header("X-Preseed-Trace-Id", "application-trace")
                                            .header("X-Preseed-Request-Id", "filter-1")
                                            .header("X-Request-Id", "joint-request-1")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(200);
            assertThat(result.headers().allValues("X-Trace-Id"))
                    .containsExactly("application-trace");
            assertThat(result.headers().allValues("X-Request-Id")).containsExactly("filter-1");
            assertThat(context.getBean(Probe.class).businessRequestId).isEqualTo("filter-1");
            assertThat(context.getBean(InMemorySpanExporter.class).getFinishedSpanItems())
                    .isEmpty();
            assertThat(
                            context.getBean(io.micrometer.core.instrument.MeterRegistry.class)
                                    .find("http.server.requests")
                                    .timer())
                    .isNull();
        }
    }

    @org.junit.jupiter.api.Test
    void stopFailureDoesNotInterruptContainerLogsOrLeakToReusedThread() throws Exception {
        try (var context =
                start(
                        true,
                        "--server.tomcat.threads.max=1",
                        "--server.tomcat.threads.min-spare=1")) {
            var probe = context.getBean(Probe.class);
            context.getBean(io.micrometer.observation.ObservationRegistry.class)
                    .observationConfig()
                    .observationHandler(
                            new io.micrometer.observation.ObservationHandler<
                                    io.micrometer.observation.Observation.Context>() {
                                @Override
                                public boolean supportsContext(
                                        io.micrometer.observation.Observation.Context
                                                observationContext) {
                                    return observationContext
                                            instanceof
                                            org.springframework.http.server.observation
                                                    .ServerRequestObservationContext;
                                }

                                @Override
                                public void onStop(
                                        io.micrometer.observation.Observation.Context
                                                observationContext) {
                                    if (probe.stopAttempts.incrementAndGet() == 1) {
                                        throw new IllegalStateException("handler-failure");
                                    }
                                }
                            });
            try (var logs = new AccessCapture()) {
                var client = HttpClient.newHttpClient();
                var first =
                        client.send(
                                HttpRequest.newBuilder(uri(context, "/mvc/ok"))
                                        .header(
                                                "traceparent",
                                                "00-" + TRACE_ID + "-" + PARENT_ID + "-01")
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                assertThat(first.statusCode()).isEqualTo(200);
                awaitContainerLogs(probe, 1);
                String secondTrace = "22345678901234567890123456789012";
                var second =
                        client.send(
                                HttpRequest.newBuilder(uri(context, "/mvc/ok"))
                                        .header(
                                                "traceparent",
                                                "00-" + secondTrace + "-" + PARENT_ID + "-01")
                                        .build(),
                                HttpResponse.BodyHandlers.ofString());
                assertThat(second.statusCode()).isEqualTo(200);
                awaitContainerLogs(probe, 2);
                assertThat(probe.stopAttempts).hasValue(2);
                assertThat(probe.containerLogs).hasSize(2);
                assertThat(probe.containerLogs.get(0).thread())
                        .isEqualTo(probe.containerLogs.get(1).thread());
                assertThat(probe.containerLogs)
                        .allSatisfy(
                                snapshot -> {
                                    assertThat(snapshot.retainedLifecycle()).isFalse();
                                    assertThat(snapshot.activeTrace())
                                            .isEqualTo("00000000000000000000000000000000");
                                    assertThat(snapshot.mdcTrace()).isNull();
                                });
                assertThat(logs.values).hasSize(2);
                assertThat(logs.values.get(0)).containsEntry("traceId", TRACE_ID);
                assertThat(logs.values.get(1)).containsEntry("traceId", secondTrace);
                assertThat(second.headers().allValues("X-Trace-Id")).containsExactly(secondTrace);
                assertThat(first.body()).isEqualTo(second.body());
            }
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "@invalid,joint-request-1,joint-request-1",
        "@invalid,@invalid,GENERATED"
    })
    void invalidPresetRequestIdFallsBackAndWritesExactlyOneValue(
            String preset, String inbound, String expected) throws Exception {
        try (var context = start(true)) {
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, "/mvc/ok"))
                                            .header("X-Preseed-Request-Id", preset)
                                            .header("X-Request-Id", inbound)
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            awaitContainerLogs(context.getBean(Probe.class), 1);
            var values = result.headers().allValues("X-Request-Id");
            assertThat(values).hasSize(1);
            if ("GENERATED".equals(expected)) {
                assertThat(values.get(0)).matches("[a-f0-9]{32}");
            } else {
                assertThat(values).containsExactly(expected);
            }
            assertThat(context.getBean(Probe.class).businessRequestId).isEqualTo(values.get(0));
        }
    }

    @org.junit.jupiter.api.Test
    void unsampledUpstreamStillProvidesActualResponseIdentity() throws Exception {
        try (var context = start(true)) {
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, "/mvc/ok"))
                                            .header(
                                                    "traceparent",
                                                    "00-" + TRACE_ID + "-" + PARENT_ID + "-00")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            awaitContainerLogs(context.getBean(Probe.class), 1);
            assertThat(result.headers().allValues("X-Trace-Id")).containsExactly(TRACE_ID);
            assertThat(context.getBean(InMemorySpanExporter.class).getFinishedSpanItems())
                    .isEmpty();
            assertThat(
                            context.getBean(io.micrometer.core.instrument.MeterRegistry.class)
                                    .get("http.server.requests")
                                    .timer()
                                    .count())
                    .isEqualTo(1);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @ValueSource(booleans = {true, false})
    void retainsBootOrApplicationObservationNameAndTags(boolean customConvention) throws Exception {
        String expected = customConvention ? "application.requests" : "configured.requests";
        try (var context =
                start(
                        true,
                        "--management.observations.http.server.requests.name=configured.requests",
                        "--test.custom-convention=" + customConvention)) {
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, "/mvc/ok")).build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(200);
            awaitContainerLogs(context.getBean(Probe.class), 1);
            var registry = context.getBean(io.micrometer.core.instrument.MeterRegistry.class);
            assertThat(registry.get(expected).timer().count()).isEqualTo(1);
            assertThat(registry.find("http.server.requests").timer()).isNull();
            if (customConvention) {
                assertThat(registry.get(expected).tag("application", "kept").timer().count())
                        .isEqualTo(1);
            }
        }
    }

    @org.junit.jupiter.api.Test
    void disabledMimirWebKeepsBootObservationAndDoesNotWriteIds() throws Exception {
        try (var context = start(true, "--mimir.boot.web.enabled=false")) {
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, "/mvc/ok")).build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(200);
            assertThat(result.headers().allValues("X-Trace-Id")).isEmpty();
            assertThat(result.headers().allValues("X-Request-Id")).isEmpty();
            assertThat(context.containsBean("mimirWebObservationFilter")).isFalse();
            awaitSpans(context.getBean(InMemorySpanExporter.class), 1);
            assertThat(
                            context.getBean(io.micrometer.core.instrument.MeterRegistry.class)
                                    .get("http.server.requests")
                                    .timer()
                                    .count())
                    .isEqualTo(1);
        }
    }

    @org.junit.jupiter.api.Test
    void synchronousExceptionKeepsEntryActiveInsideErrorPage() throws Exception {
        try (var context = start(true)) {
            var probe = context.getBean(Probe.class);
            var exporter = context.getBean(InMemorySpanExporter.class);
            var future =
                    HttpClient.newHttpClient()
                            .sendAsync(
                                    HttpRequest.newBuilder(uri(context, "/sync-error")).build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(probe.errorEntered.await(5, TimeUnit.SECONDS)).isTrue();
            try {
                assertThat(probe.errorSpan).isEqualTo(probe.entrySpan);
                assertThat(exporter.getFinishedSpanItems()).isEmpty();
            } finally {
                probe.releaseError.countDown();
            }
            assertThat(future.get(5, TimeUnit.SECONDS).statusCode()).isEqualTo(500);
            awaitSpans(exporter, 1);
            assertThat(exporter.getFinishedSpanItems().get(0).getStatus().getStatusCode())
                    .isEqualTo(io.opentelemetry.api.trace.StatusCode.ERROR);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "/sync-no-dispatch,500",
        "/async-timeout,200",
        "/restart,200"
    })
    void containerCompletionCoversNoErrorDispatchTimeoutAndRestart(String path, int expectedStatus)
            throws Exception {
        String[] properties =
                path.equals("/sync-no-dispatch")
                        ? new String[] {
                            "--spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.web.servlet.error.ErrorMvcAutoConfiguration"
                        }
                        : new String[0];
        try (var context = start(true, properties)) {
            var result =
                    HttpClient.newHttpClient()
                            .send(
                                    HttpRequest.newBuilder(uri(context, path))
                                            .header(
                                                    "traceparent",
                                                    "00-" + TRACE_ID + "-" + PARENT_ID + "-01")
                                            .build(),
                                    HttpResponse.BodyHandlers.ofString());
            assertThat(result.statusCode()).isEqualTo(expectedStatus);
            var probe = context.getBean(Probe.class);
            awaitContainerLogs(probe, 1);
            var exporter = context.getBean(InMemorySpanExporter.class);
            awaitSpans(exporter, 1);
            assertThat(exporter.getFinishedSpanItems().get(0).getKind()).isEqualTo(SpanKind.SERVER);
            assertThat(exporter.getFinishedSpanItems().get(0).getTraceId()).isEqualTo(TRACE_ID);
            assertThat(result.headers().allValues("X-Trace-Id")).containsExactly(TRACE_ID);
            if (path.equals("/restart")) {
                assertThat(probe.asyncRounds).hasValue(2);
                assertThat(probe.dispatchTypes)
                        .containsExactly(
                                DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ASYNC);
            }
            if (path.equals("/sync-no-dispatch")) {
                assertThat(probe.dispatchTypes).containsExactly(DispatcherType.REQUEST);
            }
        }
    }

    @org.junit.jupiter.api.RepeatedTest(3)
    void clientResetDuringAsyncDispatchEndsOneServerAndRestoresThread() throws Exception {
        try (var context = start(true)) {
            var probe = context.getBean(Probe.class);
            var exporter = context.getBean(InMemorySpanExporter.class);
            try (var socket = new java.net.Socket("127.0.0.1", context.getWebServer().getPort())) {
                socket.getOutputStream()
                        .write(
                                ("GET /client-disconnect HTTP/1.1\r\nHost: localhost\r\n"
                                                + "traceparent: 00-"
                                                + TRACE_ID
                                                + "-"
                                                + PARENT_ID
                                                + "-01\r\nX-Request-Id: disconnect-request\r\n\r\n")
                                        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                assertThat(probe.disconnectEntered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(exporter.getFinishedSpanItems()).isEmpty();
                // 先由客户端发出真实 TCP RST，再允许服务端写响应。
                socket.setSoLinger(true, 0);
            } finally {
                probe.releaseDisconnect.countDown();
            }
            awaitContainerLogs(probe, 1);
            awaitSpans(exporter, 1);
            assertThat(probe.disconnectFailure).isInstanceOf(IOException.class);
            assertThat(probe.dispatchTypes)
                    .startsWith(DispatcherType.REQUEST, DispatcherType.ASYNC);
            var span = exporter.getFinishedSpanItems().get(0);
            assertThat(span.getKind()).isEqualTo(SpanKind.SERVER);
            assertThat(span.getTraceId()).isEqualTo(TRACE_ID);
            assertThat(span.getParentSpanId()).isEqualTo(PARENT_ID);
            assertThat(span.getSpanId()).isEqualTo(probe.entrySpan);
            assertThat(span.getStatus().getStatusCode())
                    .isEqualTo(io.opentelemetry.api.trace.StatusCode.ERROR);
            assertThat(probe.unfinishedAtDisconnectFailure).isTrue();
            assertThat(span.getEndEpochNanos() - span.getStartEpochNanos())
                    .isGreaterThanOrEqualTo(probe.disconnectElapsedNanos);
            assertThat(span.getEvents())
                    .anySatisfy(event -> assertThat(event.getName()).isEqualTo("exception"));
            assertRestoredContainerThreads(probe);
        }
    }

    private static void awaitContainerLogs(Probe probe, int count) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while ((probe.containerLogs.size() < count || probe.engineLogs.get() < count)
                && System.nanoTime() < end) {
            Thread.sleep(10);
        }
        assertThat(probe.containerLogs).hasSize(count);
        assertThat(probe.engineLogs).hasValue(count);
    }

    private static ServletWebServerApplicationContext start(
            boolean accessLog, String... properties) {
        var application = new SpringApplication(Application.class);
        application.setDefaultProperties(
                java.util.Map.of(
                        "server.port",
                        "0",
                        "mimir.boot.tracing.enabled",
                        "true",
                        "mimir.boot.log.access.enabled",
                        accessLog,
                        "logging.level.root",
                        "OFF",
                        "management.tracing.baggage.enabled",
                        "false",
                        "management.tracing.propagation.type",
                        "w3c",
                        "management.tracing.sampling.probability",
                        "1"));
        return (ServletWebServerApplicationContext) application.run(properties);
    }

    private static URI uri(ServletWebServerApplicationContext context, String path) {
        return URI.create("http://127.0.0.1:" + context.getWebServer().getPort() + path);
    }

    private static void awaitTimer(
            io.micrometer.core.instrument.MeterRegistry registry, String name)
            throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (registry.find(name).timer() == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(registry.get(name).timer().count()).isEqualTo(1);
    }

    private static void awaitSpans(InMemorySpanExporter exporter, int count) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (exporter.getFinishedSpanItems().size() < count && System.nanoTime() < end) {
            Thread.sleep(10);
        }
        assertThat(exporter.getFinishedSpanItems()).hasSize(count);
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    static class Application {
        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.programmatic-observation",
                havingValue = "true")
        org.springframework.boot.web.servlet.ServletContextInitializer programmaticObservation(
                org.springframework.core.env.Environment environment,
                io.micrometer.observation.ObservationRegistry registry) {
            return new ProgrammaticObservationInitializer(
                    registry,
                    environment.getProperty("test.initializer-first", Boolean.class, false),
                    environment.getProperty("test.programmatic-proxy", "direct"));
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.programmatic-proxy",
                havingValue = "class")
        org.springframework.web.filter.ServerHttpObservationFilter observationTarget(
                io.micrometer.observation.ObservationRegistry registry) {
            return new org.springframework.web.filter.ServerHttpObservationFilter(registry);
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.programmatic-proxy",
                havingValue = "class")
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter>
                disabledTarget(
                        org.springframework.web.filter.ServerHttpObservationFilter
                                observationTarget) {
            var registration =
                    new org.springframework.boot.web.servlet.FilterRegistrationBean<
                            jakarta.servlet.Filter>(observationTarget);
            registration.setEnabled(false);
            return registration;
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.ambient",
                havingValue = "true")
        @SuppressWarnings("PMD.UnusedLocalVariable") // 两层作用域由 try-with-resources 成对恢复。
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter>
                ambientFilter(
                        Probe probe,
                        SdkTracerProvider provider,
                        io.micrometer.observation.ObservationRegistry registry,
                        org.springframework.core.env.Environment environment) {
            boolean observed =
                    environment.getProperty("test.ambient-observation", Boolean.class, false);
            var registration =
                    new org.springframework.boot.web.servlet.FilterRegistrationBean<
                            jakarta.servlet.Filter>(
                            (request, response, chain) -> {
                                var observation =
                                        observed
                                                ? io.micrometer.observation.Observation.start(
                                                        "test.ambient", registry)
                                                : null;
                                var span =
                                        observed
                                                ? null
                                                : provider.get("test")
                                                        .spanBuilder("ambient")
                                                        .setNoParent()
                                                        .startSpan();
                                try (var scope =
                                                observation == null
                                                        ? null
                                                        : observation.openScope();
                                        var trace =
                                                new com.yggdrasil.labs.tracing.tracing.TraceScope(
                                                        observed
                                                                ? io.opentelemetry.context.Context
                                                                        .current()
                                                                : io.opentelemetry.context.Context
                                                                        .root()
                                                                        .with(span))) {
                                    probe.ambientTrace =
                                            Span.current().getSpanContext().getTraceId();
                                    var previous = registry.getCurrentObservation();
                                    chain.doFilter(request, response);
                                    probe.ambientRestored =
                                            probe.ambientTrace.equals(
                                                            Span.current()
                                                                    .getSpanContext()
                                                                    .getTraceId())
                                                    && java.util.Objects.equals(
                                                            previous,
                                                            registry.getCurrentObservation());
                                } finally {
                                    if (observation != null) {
                                        observation.stop();
                                    } else {
                                        span.end();
                                    }
                                }
                            });
            registration.setOrder(org.springframework.core.Ordered.HIGHEST_PRECEDENCE);
            registration.setAsyncSupported(true);
            registration.setDispatcherTypes(DispatcherType.REQUEST);
            return registration;
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.application-observation",
                havingValue = "direct")
        org.springframework.web.filter.ServerHttpObservationFilter applicationObservationFilter() {
            return new org.springframework.web.filter.ServerHttpObservationFilter(
                    io.micrometer.observation.ObservationRegistry.create());
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.application-observation",
                havingValue = "registration")
        org.springframework.boot.web.servlet.FilterRegistrationBean<
                        org.springframework.web.filter.ServerHttpObservationFilter>
                applicationObservationRegistration() {
            var registration =
                    new org.springframework.boot.web.servlet.FilterRegistrationBean<>(
                            new org.springframework.web.filter.ServerHttpObservationFilter(
                                    io.micrometer.observation.ObservationRegistry.create()));
            registration.setName("webMvcObservationFilter");
            return registration;
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.application-observation",
                havingValue = "proxy")
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter>
                applicationObservationProxy(
                        io.micrometer.observation.ObservationRegistry registry) {
            return new org.springframework.boot.web.servlet.FilterRegistrationBean<>(
                    new org.springframework.web.filter.DelegatingFilterProxy(
                            new org.springframework.web.filter.ServerHttpObservationFilter(
                                    registry)));
        }

        @Bean
        Probe probe() {
            return new Probe();
        }

        @Bean
        Endpoint endpoint(Probe probe, TracingTasks tasks) {
            return new Endpoint(probe, tasks);
        }

        @Bean
        @org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(
                name = "test.custom-convention",
                havingValue = "true")
        org.springframework.http.server.observation.ServerRequestObservationConvention
                convention() {
            return new org.springframework.http.server.observation
                    .DefaultServerRequestObservationConvention("application.requests") {
                @Override
                public io.micrometer.common.KeyValues getLowCardinalityKeyValues(
                        org.springframework.http.server.observation.ServerRequestObservationContext
                                context) {
                    return super.getLowCardinalityKeyValues(context).and("application", "kept");
                }
            };
        }

        @Bean
        org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter>
                preseedFilter(Probe probe) {
            var registration =
                    new org.springframework.boot.web.servlet.FilterRegistrationBean<
                            jakarta.servlet.Filter>(
                            (request, response, chain) -> {
                                var httpRequest = (HttpServletRequest) request;
                                probe.dispatchTypes.add(httpRequest.getDispatcherType());
                                var httpResponse = (HttpServletResponse) response;
                                String requestId = httpRequest.getHeader("X-Preseed-Request-Id");
                                if (requestId != null) {
                                    httpResponse.setHeader("X-Request-Id", requestId);
                                }
                                String traceId = httpRequest.getHeader("X-Preseed-Trace-Id");
                                if (traceId != null) {
                                    httpResponse.setHeader("X-Trace-Id", traceId);
                                }
                                chain.doFilter(request, response);
                            });
            registration.setOrder(org.springframework.core.Ordered.HIGHEST_PRECEDENCE);
            registration.setAsyncSupported(true);
            registration.setDispatcherTypes(
                    DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
            return registration;
        }

        @Bean
        InMemorySpanExporter exporter() {
            return InMemorySpanExporter.create();
        }

        @Bean
        SdkTracerProvider provider(InMemorySpanExporter exporter) {
            return SdkTracerProvider.builder()
                    .setSampler(
                            io.opentelemetry.sdk.trace.samplers.Sampler.parentBased(
                                    io.opentelemetry.sdk.trace.samplers.Sampler.traceIdRatioBased(
                                            1)))
                    .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                    .build();
        }

        @Bean
        TomcatServletWebServerFactory factory(Probe probe) {
            var factory = new TomcatServletWebServerFactory();
            factory.addEngineValves(new ContainerLogValve(probe, true));
            factory.addContextCustomizers(
                    tomcatContext ->
                            tomcatContext.addLifecycleListener(
                                    event -> {
                                        if (org.apache.catalina.Lifecycle.AFTER_START_EVENT.equals(
                                                event.getType())) {
                                            tomcatContext
                                                    .getPipeline()
                                                    .addValve(new ContainerLogValve(probe, false));
                                        }
                                    }));
            factory.addErrorPages(
                    new ErrorPage(HttpStatus.SERVICE_UNAVAILABLE, "/error-page"),
                    new ErrorPage(IllegalArgumentException.class, "/error-page"));
            return factory;
        }

        @Bean
        ServletRegistrationBean<HttpServlet> errorServlet(
                Probe probe, InMemorySpanExporter exporter) {
            var bean =
                    new ServletRegistrationBean<HttpServlet>(
                            new HttpServlet() {
                                @Override
                                protected void doGet(
                                        HttpServletRequest request, HttpServletResponse response)
                                        throws ServletException, IOException {
                                    if (request.getRequestURI().equals("/error-page")) {
                                        long errorEnteredNano = System.nanoTime();
                                        probe.errorSpan =
                                                Span.current().getSpanContext().getSpanId();
                                        probe.errorTrace = MDC.get("traceId");
                                        probe.errorEntered.countDown();
                                        try {
                                            if (!probe.releaseError.await(5, TimeUnit.SECONDS)) {
                                                throw new ServletException("错误页等待超时");
                                            }
                                        } catch (InterruptedException e) {
                                            Thread.currentThread().interrupt();
                                            throw new ServletException(e);
                                        }
                                        probe.unfinishedAtErrorRelease =
                                                exporter.getFinishedSpanItems().isEmpty();
                                        probe.errorWaitNanos = System.nanoTime() - errorEnteredNano;
                                        response.getWriter().write("unavailable");
                                    } else if (request.getRequestURI().equals("/sync-error")) {
                                        probe.entrySpan =
                                                Span.current().getSpanContext().getSpanId();
                                        throw new IllegalArgumentException("observable-failure");
                                    } else if (request.getRequestURI()
                                            .equals("/sync-no-dispatch")) {
                                        throw new UnsupportedOperationException(
                                                "no-error-dispatch");
                                    } else if (request.getRequestURI().equals("/async-timeout")) {
                                        var async = request.startAsync();
                                        async.setTimeout(50);
                                        async.addListener(
                                                new jakarta.servlet.AsyncListener() {
                                                    @Override
                                                    public void onTimeout(
                                                            jakarta.servlet.AsyncEvent event)
                                                            throws IOException {
                                                        response.setStatus(200);
                                                        response.getWriter()
                                                                .write("timeout-fallback");
                                                        event.getAsyncContext().complete();
                                                    }

                                                    @Override
                                                    public void onComplete(
                                                            jakarta.servlet.AsyncEvent event) {
                                                        // 本探针只处理超时回退。
                                                    }

                                                    @Override
                                                    public void onError(
                                                            jakarta.servlet.AsyncEvent event) {
                                                        // 本探针只处理超时回退。
                                                    }

                                                    @Override
                                                    public void onStartAsync(
                                                            jakarta.servlet.AsyncEvent event) {
                                                        // 本探针只处理超时回退。
                                                    }
                                                });
                                    } else if (request.getRequestURI().equals("/restart")) {
                                        if (probe.asyncRounds.getAndIncrement() < 2) {
                                            request.startAsync().dispatch();
                                        } else {
                                            probe.asyncRounds.decrementAndGet();
                                            response.getWriter().write("restarted");
                                        }
                                    } else if (request.getRequestURI()
                                            .equals("/client-disconnect")) {
                                        probe.disconnectStartNano = System.nanoTime();
                                        probe.entrySpan =
                                                Span.current().getSpanContext().getSpanId();
                                        var async = request.startAsync();
                                        async.start(
                                                () -> {
                                                    probe.disconnectEntered.countDown();
                                                    try {
                                                        if (!probe.releaseDisconnect.await(
                                                                5, TimeUnit.SECONDS)) {
                                                            throw new IllegalStateException(
                                                                    "断开探针等待超时");
                                                        }
                                                        async.dispatch("/disconnect-write");
                                                    } catch (InterruptedException failure) {
                                                        Thread.currentThread().interrupt();
                                                        async.complete();
                                                    }
                                                });
                                    } else if (request.getRequestURI()
                                            .equals("/disconnect-write")) {
                                        try {
                                            for (int index = 0; index < 16; index++) {
                                                response.getOutputStream()
                                                        .write(new byte[64 * 1024]);
                                                response.flushBuffer();
                                            }
                                        } catch (IOException failure) {
                                            probe.disconnectFailure = failure;
                                            probe.unfinishedAtDisconnectFailure =
                                                    exporter.getFinishedSpanItems().isEmpty();
                                            probe.disconnectElapsedNanos =
                                                    System.nanoTime() - probe.disconnectStartNano;
                                            throw failure;
                                        }
                                    } else if (request.getDispatcherType()
                                            == DispatcherType.ASYNC) {
                                        response.sendError(503);
                                    } else {
                                        probe.entrySpan =
                                                Span.current().getSpanContext().getSpanId();
                                        var async = request.startAsync();
                                        async.dispatch();
                                    }
                                }
                            },
                            "/async-error",
                            "/error-page",
                            "/sync-error",
                            "/sync-no-dispatch",
                            "/async-timeout",
                            "/restart",
                            "/client-disconnect",
                            "/disconnect-write");
            bean.setAsyncSupported(true);
            return bean;
        }
    }

    @org.springframework.web.bind.annotation.RestController
    static class Endpoint {
        private final Probe probe;
        private final TracingTasks tasks;

        Endpoint(Probe probe, TracingTasks tasks) {
            this.probe = probe;
            this.tasks = tasks;
        }

        @org.springframework.web.bind.annotation.GetMapping("/mvc/default-error/{kind}")
        Object defaultError(
                @org.springframework.web.bind.annotation.PathVariable String kind,
                HttpServletResponse response)
                throws IOException {
            if ("send-error".equals(kind)) {
                response.sendError(502);
                return null;
            }
            if ("callable".equals(kind)) {
                return (java.util.concurrent.Callable<String>)
                        () -> {
                            throw new IllegalStateException("默认异步错误页");
                        };
            }
            if ("deferred".equals(kind)) {
                var result = new org.springframework.web.context.request.async.DeferredResult<>();
                result.setErrorResult(new IllegalStateException("默认延迟错误页"));
                return result;
            }
            throw new IllegalStateException("默认同步错误页");
        }

        @org.springframework.web.bind.annotation.GetMapping({"/mvc/ok", "/mvc/allowed"})
        String ok() {
            probe.businessRequestId = MDC.get("requestId");
            return "ok";
        }

        @org.springframework.web.bind.annotation.GetMapping("/mvc/items/{id}")
        String item() {
            return "ok";
        }

        @org.springframework.web.bind.annotation.GetMapping("/mvc/callable")
        java.util.concurrent.Callable<String> callable() {
            return () -> "ok";
        }

        @org.springframework.web.bind.annotation.GetMapping("/mvc/deferred")
        org.springframework.web.context.request.async.DeferredResult<String> deferred() {
            var result = new org.springframework.web.context.request.async.DeferredResult<String>();
            CompletableFuture.runAsync(() -> result.setResult("ok"));
            return result;
        }

        @org.springframework.web.bind.annotation.GetMapping("/mvc/callable/{outcome}")
        org.springframework.web.context.request.async.WebAsyncTask<Object> callableOutcome(
                @org.springframework.web.bind.annotation.PathVariable String outcome) {
            recordBusiness();
            var task =
                    new org.springframework.web.context.request.async.WebAsyncTask<Object>(
                            outcome.startsWith("timeout") ? 100 : 5000,
                            () -> {
                                logBusiness();
                                probe.asyncEntered.countDown();
                                if (outcome.startsWith("timeout")) {
                                    // 超时先中断任务；保留挂起结果，避免抢先覆盖容器的超时响应。
                                    probe.releaseTimedOutTask.join();
                                    return "late-result";
                                }
                                if (!probe.releaseAsync.await(5, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException("异步任务等待超时");
                                }
                                throw new IllegalArgumentException("mvc-callable-failure");
                            });
            task.onTimeout(
                    () -> {
                        awaitTimeoutRelease();
                        return "timeout-fallback".equals(outcome)
                                ? "timeout-fallback"
                                : org.springframework.web.context.request.async
                                        .CallableProcessingInterceptor.RESULT_NONE;
                    });
            return task;
        }

        @org.springframework.web.bind.annotation.GetMapping("/mvc/deferred/{outcome}")
        org.springframework.web.context.request.async.DeferredResult<String> deferredOutcome(
                @org.springframework.web.bind.annotation.PathVariable String outcome) {
            recordBusiness();
            var result =
                    new org.springframework.web.context.request.async.DeferredResult<String>(
                            outcome.startsWith("timeout") ? 100L : 5000L);
            if (outcome.startsWith("timeout")) {
                probe.asyncEntered.countDown();
                result.onTimeout(
                        () -> {
                            awaitTimeoutRelease();
                            if ("timeout-fallback".equals(outcome)) {
                                result.setResult("timeout-fallback");
                            }
                        });
            } else {
                CompletableFuture.runAsync(
                        tasks.wrap(
                                () -> {
                                    logBusiness();
                                    probe.asyncEntered.countDown();
                                    try {
                                        if (!probe.releaseAsync.await(5, TimeUnit.SECONDS)) {
                                            throw new IllegalStateException("异步任务等待超时");
                                        }
                                        result.setErrorResult(
                                                new IllegalArgumentException(
                                                        "mvc-deferred-failure"));
                                    } catch (InterruptedException failure) {
                                        Thread.currentThread().interrupt();
                                        result.setErrorResult(failure);
                                    }
                                }));
            }
            return result;
        }

        private void recordBusiness() {
            probe.entrySpan = Span.current().getSpanContext().getSpanId();
            logBusiness();
        }

        private void logBusiness() {
            org.slf4j.LoggerFactory.getLogger("tracing.mvc.business").info("异步请求业务日志");
        }

        private void awaitTimeoutRelease() {
            probe.timeoutEntered.countDown();
            try {
                if (!probe.releaseTimeout.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("超时回调等待超时");
                }
            } catch (InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(failure);
            }
        }
    }

    static class AccessCapture
            extends ch.qos.logback.core.AppenderBase<ch.qos.logback.classic.spi.ILoggingEvent>
            implements AutoCloseable {
        final List<java.util.Map<String, String>> values =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        private final ch.qos.logback.classic.Logger logger;
        private final ch.qos.logback.classic.Level previousLevel;

        AccessCapture() {
            this("access.log");
        }

        AccessCapture(String name) {
            logger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(name);
            previousLevel = logger.getLevel();
            logger.setLevel(ch.qos.logback.classic.Level.INFO);
            start();
            logger.addAppender(this);
        }

        @Override
        protected void append(ch.qos.logback.classic.spi.ILoggingEvent event) {
            values.add(java.util.Map.copyOf(event.getMDCPropertyMap()));
        }

        @Override
        public void close() {
            logger.detachAppender(this);
            logger.setLevel(previousLevel);
            stop();
        }
    }

    static class ContainerLogValve extends org.apache.catalina.valves.ValveBase
            implements org.apache.catalina.AccessLog {
        private final Probe probe;
        private final boolean engine;
        private boolean attributesEnabled;

        ContainerLogValve(Probe probe, boolean engine) {
            super(true);
            this.probe = probe;
            this.engine = engine;
        }

        @Override
        public void invoke(
                org.apache.catalina.connector.Request request,
                org.apache.catalina.connector.Response response)
                throws IOException, ServletException {
            getNext().invoke(request, response);
        }

        @Override
        public void log(
                org.apache.catalina.connector.Request request,
                org.apache.catalina.connector.Response response,
                long time) {
            if (engine) {
                probe.engineLogs.incrementAndGet();
            } else {
                probe.containerLogs.add(
                        new ContainerSnapshot(
                                Thread.currentThread().getName(),
                                request.getAttribute(TraceRequestLifecycle.ATTRIBUTE) != null,
                                Span.current().getSpanContext().getTraceId(),
                                MDC.get("traceId")));
            }
        }

        @Override
        public void setRequestAttributesEnabled(boolean enabled) {
            attributesEnabled = enabled;
        }

        @Override
        public boolean getRequestAttributesEnabled() {
            return attributesEnabled;
        }
    }

    record ContainerSnapshot(
            String thread, boolean retainedLifecycle, String activeTrace, String mdcTrace) {}

    static class ProgrammaticObservationInitializer
            implements org.springframework.boot.web.servlet.ServletContextInitializer,
                    org.springframework.core.Ordered {
        private final io.micrometer.observation.ObservationRegistry registry;
        private final boolean first;
        private final String proxy;

        ProgrammaticObservationInitializer(
                io.micrometer.observation.ObservationRegistry registry,
                boolean first,
                String proxy) {
            this.registry = registry;
            this.first = first;
            this.proxy = proxy;
        }

        @Override
        public int getOrder() {
            return first ? HIGHEST_PRECEDENCE : LOWEST_PRECEDENCE;
        }

        @Override
        public void onStartup(jakarta.servlet.ServletContext context) {
            var filter = new org.springframework.web.filter.ServerHttpObservationFilter(registry);
            String name = "programmaticObservation";
            jakarta.servlet.FilterRegistration.Dynamic registration;
            if ("class".equals(proxy)) {
                registration =
                        context.addFilter(
                                name, org.springframework.web.filter.DelegatingFilterProxy.class);
                registration.setInitParameter("targetBeanName", "observationTarget");
            } else if ("context".equals(proxy) || "attribute".equals(proxy)) {
                var child =
                        new org.springframework.web.context.support.StaticWebApplicationContext();
                child.getBeanFactory().registerSingleton("observationTarget", filter);
                child.refresh();
                context.addListener(
                        new jakarta.servlet.ServletContextListener() {
                            @Override
                            public void contextDestroyed(
                                    jakarta.servlet.ServletContextEvent event) {
                                child.close();
                            }
                        });
                if ("context".equals(proxy)) {
                    registration =
                            context.addFilter(
                                    name,
                                    new org.springframework.web.filter.DelegatingFilterProxy(
                                            "observationTarget", child));
                } else {
                    context.setAttribute("observationContext", child);
                    var target =
                            new org.springframework.web.filter.DelegatingFilterProxy(
                                    "observationTarget");
                    target.setContextAttribute("observationContext");
                    registration = context.addFilter(name, target);
                }
            } else {
                registration =
                        context.addFilter(
                                name,
                                "proxy".equals(proxy)
                                        ? new org.springframework.web.filter.DelegatingFilterProxy(
                                                filter)
                                        : filter);
            }
            registration.addMappingForUrlPatterns(
                    java.util.EnumSet.of(DispatcherType.REQUEST), false, "/*");
        }
    }

    static class Probe {
        volatile String ambientTrace;
        volatile boolean ambientRestored;
        final List<DispatcherType> dispatchTypes =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.concurrent.atomic.AtomicInteger asyncRounds =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger stopAttempts =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger engineLogs =
                new java.util.concurrent.atomic.AtomicInteger();
        final List<ContainerSnapshot> containerLogs =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile String businessRequestId;
        final CountDownLatch errorEntered = new CountDownLatch(1);
        final CountDownLatch releaseError = new CountDownLatch(1);
        final CountDownLatch asyncEntered = new CountDownLatch(1);
        final CountDownLatch releaseAsync = new CountDownLatch(1);
        final CompletableFuture<Void> releaseTimedOutTask = new CompletableFuture<>();
        final CountDownLatch timeoutEntered = new CountDownLatch(1);
        final CountDownLatch releaseTimeout = new CountDownLatch(1);
        final CountDownLatch disconnectEntered = new CountDownLatch(1);
        final CountDownLatch releaseDisconnect = new CountDownLatch(1);
        volatile IOException disconnectFailure;
        volatile long disconnectStartNano;
        volatile long disconnectElapsedNanos;
        volatile boolean unfinishedAtDisconnectFailure;
        volatile String entrySpan;
        volatile String errorSpan;
        volatile String errorTrace;
        volatile long errorWaitNanos;
        volatile boolean unfinishedAtErrorRelease;
    }
}
