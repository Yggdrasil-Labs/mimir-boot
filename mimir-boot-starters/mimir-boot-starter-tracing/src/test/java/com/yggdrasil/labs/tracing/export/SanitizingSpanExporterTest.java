package com.yggdrasil.labs.tracing.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.exporter.internal.otlp.traces.TraceRequestMarshaler;
import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.DelegatingSpanData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

class SanitizingSpanExporterTest {
    @Test
    void nativeSpanDropsRequestDataAndRebuildsNameFromRoute() throws IOException {
        RecordingExporter input = new RecordingExporter();
        try (SdkTracerProvider provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(input))
                        .build()) {
            Span span =
                    provider.get("native-http")
                            .spanBuilder("GET /orders/private-request-marker")
                            .setSpanKind(SpanKind.SERVER)
                            .setAttribute("http.request.method", "GET")
                            .setAttribute("http.route", "/orders/{id}")
                            .setAttribute("http.response.status_code", 503)
                            .setAttribute(
                                    "url.full", "https://example/orders/private-request-marker")
                            .setAttribute("requestId", "private-request-marker")
                            .setAttribute("tenantId", "private-request-marker")
                            .startSpan();
            span.setStatus(StatusCode.ERROR, "private-status-marker");
            span.recordException(new IllegalStateException("private-exception-marker"));
            span.addEvent("private-event-marker");
            span.end();
        }
        RecordingExporter output = new RecordingExporter();
        SanitizingSpanExporter exporter = new SanitizingSpanExporter(output, Resource.empty());
        exporter.export(input.spans);

        SpanData safe = output.spans.get(0);
        assertThat(safe.getName()).isEqualTo("GET /orders/{id}");
        assertThat(safe.getAttributes())
                .isEqualTo(
                        Attributes.builder()
                                .put("http.request.method", "GET")
                                .put("http.route", "/orders/{id}")
                                .put("http.response.status_code", 503)
                                .build());
        assertThat(safe.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
        assertThat(safe.getStatus().getDescription()).isEmpty();
        assertThat(safe.getEvents())
                .singleElement()
                .satisfies(
                        event -> {
                            assertThat(event.getName()).isEqualTo("exception");
                            assertThat(event.getAttributes())
                                    .isEqualTo(
                                            Attributes.of(
                                                    AttributeKey.stringKey("exception.type"),
                                                    IllegalStateException.class.getName()));
                        });
        assertThat(input.spans.get(0).getName()).contains("private-request-marker");
        assertThat(input.spans.get(0).getStatus().getDescription())
                .contains("private-status-marker");
        assertThat(safe.toString()).doesNotContain("private-");
        assertThat(safe.getTotalAttributeCount()).isEqualTo(3);
        assertThat(safe.getTotalRecordedEvents()).isEqualTo(1);
        assertThat(safe.getEvents().get(0).getEpochNanos())
                .isEqualTo(input.spans.get(0).getEvents().get(0).getEpochNanos());
        assertExportOmitsPrivateMarkers(input.spans.get(0), safe);
    }

    @Test
    void clearsAllExportMetadataWithoutChangingPropagationContextsOrRelationships()
            throws IOException {
        SpanContext parent =
                SpanContext.createFromRemoteParent(
                        "0123456789abcdef0123456789abcdef",
                        "0123456789abcdef",
                        TraceFlags.getSampled(),
                        TraceState.builder().put("vendor", "private-parent-state-marker").build());
        SpanContext link =
                SpanContext.createFromRemoteParent(
                        "abcdef0123456789abcdef0123456789",
                        "abcdef0123456789",
                        TraceFlags.getDefault(),
                        TraceState.builder().put("vendor", "private-link-state-marker").build());
        RecordingExporter input = new RecordingExporter();
        Resource nativeResource =
                Resource.create(
                        Attributes.builder()
                                .put("service.name", "private-source-service-marker")
                                .put("process.command_args", "private-resource-marker")
                                .build(),
                        "private-resource-schema-marker");
        try (SdkTracerProvider provider =
                SdkTracerProvider.builder()
                        .setResource(nativeResource)
                        .addSpanProcessor(SimpleSpanProcessor.create(input))
                        .build()) {
            Span span =
                    provider.tracerBuilder("private-scope-marker")
                            .setInstrumentationVersion("private-version-marker")
                            .setSchemaUrl("private-scope-schema-marker")
                            .build()
                            .spanBuilder("private-span-name-marker")
                            .setParent(Context.root().with(Span.wrap(parent)))
                            .setSpanKind(SpanKind.CLIENT)
                            .setStartTimestamp(1000, TimeUnit.NANOSECONDS)
                            .addLink(
                                    link,
                                    Attributes.builder()
                                            .put("rpc.system", "dubbo")
                                            .put("requestId", "private-link-attribute-marker")
                                            .build())
                            .addLink(
                                    SpanContext.create(
                                            link.getTraceId(),
                                            link.getSpanId(),
                                            TraceFlags.getSampled(),
                                            link.getTraceState()))
                            .startSpan();
            span.end(3000, TimeUnit.NANOSECONDS);
        }
        // 原生 SDK 的 TracerBuilder 尚不提供 scope 属性，模拟其他原生观测产出的元数据。
        SpanData source =
                new DelegatingSpanData(input.spans.get(0)) {
                    @Override
                    public InstrumentationScopeInfo getInstrumentationScopeInfo() {
                        return InstrumentationScopeInfo.builder("private-scope-marker")
                                .setVersion("private-version-marker")
                                .setSchemaUrl("private-scope-schema-marker")
                                .setAttributes(
                                        Attributes.of(
                                                AttributeKey.stringKey("scope.tag"),
                                                "private-scope-attribute-marker"))
                                .build();
                    }
                };
        Attributes serviceIdentity =
                Attributes.builder()
                        .put("service.name", "orders")
                        .put("service.namespace", "commerce")
                        .put("service.version", "2.5.0")
                        .put("service.instance.id", "instance-a")
                        .build();
        Resource serviceResource =
                Resource.create(
                        serviceIdentity.toBuilder()
                                .put("cloud.account.id", "private-controlled-resource-marker")
                                .build(),
                        "private-controlled-schema-marker");
        RecordingExporter output = new RecordingExporter();
        new SanitizingSpanExporter(output, serviceResource).export(List.of(source));
        SpanData safe = output.spans.get(0);

        assertContextPreservedWithoutState(safe.getSpanContext(), source.getSpanContext());
        assertContextPreservedWithoutState(safe.getParentSpanContext(), parent);
        assertContextPreservedWithoutState(safe.getLinks().get(0).getSpanContext(), link);
        assertContextPreservedWithoutState(
                safe.getLinks().get(1).getSpanContext(), source.getLinks().get(1).getSpanContext());
        assertThat(safe.getLinks().get(0).getAttributes())
                .isEqualTo(Attributes.of(AttributeKey.stringKey("rpc.system"), "dubbo"));
        assertThat(safe.getLinks().get(0).getTotalAttributeCount()).isEqualTo(1);
        assertThat(safe.getLinks().get(1).getAttributes().isEmpty()).isTrue();
        assertThat(safe.getTotalRecordedLinks()).isEqualTo(2);
        assertThat(safe.getKind()).isEqualTo(SpanKind.CLIENT);
        assertThat(safe.getStartEpochNanos()).isEqualTo(1000);
        assertThat(safe.getEndEpochNanos()).isEqualTo(3000);
        assertThat(safe.hasEnded()).isTrue();
        assertThat(safe.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
        assertThat(safe.getResource().getAttributes()).isEqualTo(serviceIdentity);
        assertThat(safe.getResource().getSchemaUrl()).isNull();
        assertThat(safe.getInstrumentationScopeInfo()).isEqualTo(InstrumentationScopeInfo.empty());
        assertThat(safe.getInstrumentationLibraryInfo().getName()).isEmpty();
        assertThat(safe.getInstrumentationLibraryInfo().getVersion()).isNull();
        assertThat(safe.getInstrumentationLibraryInfo().getSchemaUrl()).isNull();
        assertThat(safe.getName()).isEqualTo("span");
        assertThat(safe.toString()).doesNotContain("private-");
        assertThat(source.getSpanContext().getTraceState().get("vendor"))
                .isEqualTo("private-parent-state-marker");
        assertThat(link.getTraceState().get("vendor")).isEqualTo("private-link-state-marker");
        assertThat(source.getInstrumentationScopeInfo().getAttributes().isEmpty()).isFalse();
        assertThat(source.getResource().getSchemaUrl()).isEqualTo("private-resource-schema-marker");
        assertThatThrownBy(() -> safe.getLinks().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertExportOmitsPrivateMarkers(source, safe);
    }

    @Test
    void permitsOnlyCorrectlyTypedNetworkAndServiceAttributes() {
        RecordingExporter input = new RecordingExporter();
        try (SdkTracerProvider provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(input))
                        .build()) {
            Span span =
                    provider.get("native")
                            .spanBuilder("private-span-marker")
                            .setAttribute("http.method", 1)
                            .setAttribute("http.request.method", false)
                            .setAttribute(
                                    AttributeKey.stringArrayKey("http.route"),
                                    List.of("private-route-marker"))
                            .setAttribute("http.status_code", "private-status-marker")
                            .setAttribute("http.response.status_code", 500.5)
                            .setAttribute("rpc.system", 1)
                            .setAttribute("rpc.service", 2)
                            .setAttribute("rpc.method", false)
                            .setAttribute("exception.type", 3)
                            .startSpan();
            span.addEvent("exception", Attributes.of(AttributeKey.longKey("exception.type"), 42L));
            span.addEvent(
                    "private-event-marker",
                    Attributes.of(AttributeKey.stringKey("exception.type"), "ExampleException"));
            span.end();
        }
        RecordingExporter output = new RecordingExporter();
        new SanitizingSpanExporter(
                        output,
                        Resource.create(Attributes.of(AttributeKey.longKey("service.name"), 42L)))
                .export(input.spans);
        SpanData safe = output.spans.get(0);
        assertThat(safe.getAttributes().isEmpty()).isTrue();
        assertThat(safe.getResource().getAttributes().isEmpty()).isTrue();
        assertThat(safe.getEvents()).isEmpty();
        assertThat(safe.getTotalRecordedEvents()).isZero();
        assertThat(safe.getName()).isEqualTo("span");
        assertThat(safe.getParentSpanContext().isValid()).isFalse();
    }

    @Test
    void buildsLegacyHttpAndRpcNamesWithoutUsingOriginalSpanName() {
        RecordingExporter input = new RecordingExporter();
        try (SdkTracerProvider provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(input))
                        .build()) {
            Span http =
                    provider.get("native")
                            .spanBuilder("private-http-marker")
                            .setAttribute("http.method", "POST")
                            .setAttribute("http.route", "   ")
                            .setAttribute("http.status_code", 201)
                            .startSpan();
            http.end();
            Span rpc =
                    provider.get("mimir")
                            .spanBuilder("private-rpc-marker")
                            .setSpanKind(SpanKind.CLIENT)
                            .setAttribute("rpc.system", "dubbo")
                            .setAttribute("rpc.service", "com.example.OrderService")
                            .setAttribute("rpc.method", "create")
                            .setAttribute("exception.type", "ExampleException")
                            .startSpan();
            rpc.setStatus(StatusCode.OK, "private-success-marker");
            rpc.end();
        }
        RecordingExporter output = new RecordingExporter();
        Resource blankService =
                Resource.create(Attributes.of(AttributeKey.stringKey("service.namespace"), "   "));
        new SanitizingSpanExporter(output, blankService).export(input.spans);
        assertThat(output.spans)
                .extracting(SpanData::getName)
                .containsExactly("POST", "com.example.OrderService/create");
        assertThat(output.spans.get(0).getResource().getAttributes().isEmpty()).isTrue();
        assertThat(output.spans.get(0).getAttributes())
                .isEqualTo(
                        Attributes.builder()
                                .put("http.method", "POST")
                                .put("http.status_code", 201)
                                .build());
        assertThat(output.spans.get(1).getAttributes())
                .isEqualTo(
                        Attributes.builder()
                                .put("rpc.system", "dubbo")
                                .put("rpc.service", "com.example.OrderService")
                                .put("rpc.method", "create")
                                .put("exception.type", "ExampleException")
                                .build());
        assertThat(output.spans.get(1).getStatus().getStatusCode()).isEqualTo(StatusCode.OK);
        assertThat(output.spans.get(1).getStatus().getDescription()).isEmpty();
    }

    @Test
    void forwardsCompletionResultsAndLifecycleWithoutWaiting() {
        RecordingExporter output = new RecordingExporter();
        output.result = new CompletableResultCode();
        SanitizingSpanExporter exporter = new SanitizingSpanExporter(output, Resource.empty());
        assertThat(exporter.export(List.of())).isSameAs(output.result);
        assertThat(exporter.flush()).isSameAs(output.result);
        assertThat(exporter.shutdown()).isSameAs(output.result);
        assertThat(output.result.isDone()).isFalse();
        assertThat(output.exportCalls).isEqualTo(1);
        assertThat(output.flushCalls).isEqualTo(1);
        assertThat(output.shutdownCalls).isEqualTo(1);
    }

    private static void assertContextPreservedWithoutState(SpanContext safe, SpanContext source) {
        assertThat(safe.getTraceId()).isEqualTo(source.getTraceId());
        assertThat(safe.getSpanId()).isEqualTo(source.getSpanId());
        assertThat(safe.getTraceFlags()).isEqualTo(source.getTraceFlags());
        assertThat(safe.isRemote()).isEqualTo(source.isRemote());
        assertThat(safe.getTraceState().isEmpty()).isTrue();
    }

    private static void assertExportOmitsPrivateMarkers(SpanData source, SpanData safe)
            throws IOException {
        // 使用固定版本真实编码器核对整包，避免只检查投影访问器而遗漏编码器读取的字段。
        ByteArrayOutputStream original = new ByteArrayOutputStream();
        TraceRequestMarshaler.create(List.of(source)).writeBinaryTo(original);
        assertThat(original.toString(StandardCharsets.UTF_8)).contains("private-");
        ByteArrayOutputStream filtered = new ByteArrayOutputStream();
        TraceRequestMarshaler.create(List.of(safe)).writeBinaryTo(filtered);
        assertThat(filtered.size()).isPositive();
        assertThat(filtered.toString(StandardCharsets.UTF_8)).doesNotContain("private-");
    }

    private static final class RecordingExporter implements SpanExporter {
        private final List<SpanData> spans = new ArrayList<>();
        private CompletableResultCode result = CompletableResultCode.ofSuccess();
        private int exportCalls;
        private int flushCalls;
        private int shutdownCalls;

        @Override
        public CompletableResultCode export(Collection<SpanData> batch) {
            exportCalls++;
            spans.addAll(batch);
            return result;
        }

        @Override
        public CompletableResultCode flush() {
            flushCalls++;
            return result;
        }

        @Override
        public CompletableResultCode shutdown() {
            shutdownCalls++;
            return result;
        }
    }
}
