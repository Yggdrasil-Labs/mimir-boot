package com.yggdrasil.labs.tracing.export;

import java.util.List;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.sdk.common.InstrumentationLibraryInfo;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.data.EventData;
import io.opentelemetry.sdk.trace.data.LinkData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;

final class SpanDataSanitizer {
    private static final AttributeKey<String> HTTP_METHOD = AttributeKey.stringKey("http.method");
    private static final AttributeKey<String> HTTP_REQUEST_METHOD =
            AttributeKey.stringKey("http.request.method");
    private static final AttributeKey<String> HTTP_ROUTE = AttributeKey.stringKey("http.route");
    private static final AttributeKey<String> RPC_SERVICE = AttributeKey.stringKey("rpc.service");
    private static final AttributeKey<String> RPC_METHOD = AttributeKey.stringKey("rpc.method");
    private static final AttributeKey<String> EXCEPTION_TYPE =
            AttributeKey.stringKey("exception.type");
    private static final List<AttributeKey<String>> NETWORK_STRINGS =
            List.of(
                    HTTP_METHOD,
                    HTTP_REQUEST_METHOD,
                    HTTP_ROUTE,
                    AttributeKey.stringKey("rpc.system"),
                    RPC_SERVICE,
                    RPC_METHOD,
                    EXCEPTION_TYPE);
    private static final List<AttributeKey<Long>> NETWORK_NUMBERS =
            List.of(
                    AttributeKey.longKey("http.status_code"),
                    AttributeKey.longKey("http.response.status_code"));
    private static final List<AttributeKey<String>> SERVICE_IDENTITY =
            List.of(
                    AttributeKey.stringKey("service.name"),
                            AttributeKey.stringKey("service.namespace"),
                    AttributeKey.stringKey("service.version"),
                            AttributeKey.stringKey("service.instance.id"));

    private SpanDataSanitizer() {
        // 只提供无状态的数据投影操作。
    }

    static Resource serviceResource(Resource source) {
        AttributesBuilder attributes = Attributes.builder();
        SERVICE_IDENTITY.forEach(
                key -> copyStringAttribute(source.getAttributes(), attributes, key));
        return Resource.create(attributes.build());
    }

    static SpanData sanitize(SpanData source, Resource resource) {
        Attributes attributes = networkAttributes(source.getAttributes());
        List<EventData> events =
                source.getEvents().stream()
                        .filter(event -> "exception".equals(event.getName()))
                        .filter(event -> hasText(event.getAttributes().get(EXCEPTION_TYPE)))
                        .map(
                                event ->
                                        EventData.create(
                                                event.getEpochNanos(),
                                                "exception",
                                                Attributes.of(
                                                        EXCEPTION_TYPE,
                                                        event.getAttributes()
                                                                .get(EXCEPTION_TYPE)
                                                                .trim())))
                        .toList();
        List<LinkData> links =
                source.getLinks().stream()
                        .map(
                                link ->
                                        LinkData.create(
                                                context(link.getSpanContext()),
                                                networkAttributes(link.getAttributes())))
                        .toList();
        return new ProjectedSpanData(
                spanName(attributes),
                source.getKind(),
                context(source.getSpanContext()),
                context(source.getParentSpanContext()),
                StatusData.create(source.getStatus().getStatusCode(), ""),
                source.getStartEpochNanos(),
                source.getEndEpochNanos(),
                source.hasEnded(),
                attributes,
                events,
                links,
                resource);
    }

    private static Attributes networkAttributes(Attributes source) {
        AttributesBuilder attributes = Attributes.builder();
        NETWORK_STRINGS.forEach(key -> copyStringAttribute(source, attributes, key));
        NETWORK_NUMBERS.forEach(key -> copyAttribute(source, attributes, key));
        return attributes.build();
    }

    private static void copyStringAttribute(
            Attributes source, AttributesBuilder target, AttributeKey<String> key) {
        String value = nonBlank(source.get(key));
        if (value != null) {
            target.put(key, value);
        }
    }

    private static <T> void copyAttribute(
            Attributes source, AttributesBuilder target, AttributeKey<T> key) {
        T value = source.get(key);
        if (value != null) {
            target.put(key, value);
        }
    }

    private static SpanContext context(SpanContext source) {
        if (source.isRemote()) {
            return SpanContext.createFromRemoteParent(
                    source.getTraceId(),
                    source.getSpanId(),
                    source.getTraceFlags(),
                    TraceState.getDefault());
        }
        return SpanContext.create(
                source.getTraceId(),
                source.getSpanId(),
                source.getTraceFlags(),
                TraceState.getDefault());
    }

    private static String spanName(Attributes attributes) {
        String method = nonBlank(attributes.get(HTTP_REQUEST_METHOD));
        if (method == null) {
            method = nonBlank(attributes.get(HTTP_METHOD));
        }
        String route = nonBlank(attributes.get(HTTP_ROUTE));
        if (method != null) {
            return route == null ? method : method + " " + route;
        }
        if (route != null) {
            return route;
        }
        String service = nonBlank(attributes.get(RPC_SERVICE));
        String rpcMethod = nonBlank(attributes.get(RPC_METHOD));
        if (service != null) {
            return rpcMethod == null ? service : service + "/" + rpcMethod;
        }
        return rpcMethod == null ? "span" : rpcMethod;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static String nonBlank(String value) {
        return hasText(value) ? value.trim() : null;
    }

    // 不保留源 SpanData 引用，避免调试表示或后续访问绕过字段约束。
    private record ProjectedSpanData(
            String name,
            SpanKind kind,
            SpanContext spanContext,
            SpanContext parentSpanContext,
            StatusData status,
            long startEpochNanos,
            long endEpochNanos,
            boolean ended,
            Attributes attributes,
            List<EventData> events,
            List<LinkData> links,
            Resource resource)
            implements SpanData {
        @Override
        public String getName() {
            return name;
        }

        @Override
        public SpanKind getKind() {
            return kind;
        }

        @Override
        public SpanContext getSpanContext() {
            return spanContext;
        }

        @Override
        public SpanContext getParentSpanContext() {
            return parentSpanContext;
        }

        @Override
        public StatusData getStatus() {
            return status;
        }

        @Override
        public long getStartEpochNanos() {
            return startEpochNanos;
        }

        @Override
        public long getEndEpochNanos() {
            return endEpochNanos;
        }

        @Override
        public boolean hasEnded() {
            return ended;
        }

        @Override
        public Attributes getAttributes() {
            return attributes;
        }

        @Override
        public List<EventData> getEvents() {
            return events;
        }

        @Override
        public List<LinkData> getLinks() {
            return links;
        }

        @Override
        public int getTotalAttributeCount() {
            return attributes.size();
        }

        @Override
        public int getTotalRecordedEvents() {
            return events.size();
        }

        @Override
        public int getTotalRecordedLinks() {
            return links.size();
        }

        @Override
        public InstrumentationLibraryInfo getInstrumentationLibraryInfo() {
            return InstrumentationLibraryInfo.empty();
        }

        @Override
        public InstrumentationScopeInfo getInstrumentationScopeInfo() {
            return InstrumentationScopeInfo.empty();
        }

        @Override
        public Resource getResource() {
            return resource;
        }
    }
}
