package com.yggdrasil.labs.tracing.export;

import java.util.Collection;
import java.util.Objects;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SpanExporter;

/** 在发送边界为原生和 Mimir 跨度统一应用导出字段约束。 */
public final class SanitizingSpanExporter implements SpanExporter {
    private final SpanExporter delegate;
    private final Resource serviceResource;
    private final ExportDiagnostics diagnostics;

    /**
     * 使用受控服务身份包装实际发送器；不会读取跨度携带的 Resource。
     *
     * @param delegate 实际发送器
     * @param serviceResource 仅允许 service.name、service.namespace、service.version 和
     *     service.instance.id 字符串属性的服务身份
     */
    public SanitizingSpanExporter(SpanExporter delegate, Resource serviceResource) {
        this(delegate, serviceResource, new ExportDiagnostics());
    }

    public SanitizingSpanExporter(
            SpanExporter delegate, Resource serviceResource, ExportDiagnostics diagnostics) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.serviceResource =
                SpanDataSanitizer.serviceResource(
                        Objects.requireNonNull(serviceResource, "serviceResource"));
    }

    @Override
    public CompletableResultCode export(Collection<SpanData> spans) {
        try {
            var result =
                    delegate.export(
                            spans.stream()
                                    .map(span -> SpanDataSanitizer.sanitize(span, serviceResource))
                                    .toList());
            result.whenComplete(
                    () -> {
                        if (!result.isSuccess()) {
                            diagnostics.failed();
                        }
                    });
            return result;
        } catch (RuntimeException ignored) {
            diagnostics.failed();
            return CompletableResultCode.ofFailure();
        }
    }

    @Override
    public CompletableResultCode flush() {
        return delegate.flush();
    }

    @Override
    public CompletableResultCode shutdown() {
        return delegate.shutdown();
    }
}
