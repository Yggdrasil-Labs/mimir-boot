package com.yggdrasil.labs.tracing.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Collection;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import io.opentelemetry.sdk.common.CompletableResultCode;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.export.SpanExporter;

@ExtendWith(OutputCaptureExtension.class)
class ExportDiagnosticsTest {
    @Test
    void sdkReportsActualQueueDropsOnceDuringBurst(CapturedOutput output)
            throws InterruptedException {
        var exporter = new BlockedExporter();
        var processor =
                BatchSpanProcessor.builder(exporter)
                        .setScheduleDelay(Duration.ofMillis(5))
                        .setExporterTimeout(Duration.ofSeconds(5))
                        .setMaxQueueSize(2)
                        .setMaxExportBatchSize(1)
                        .setMeterProvider(new ExportDiagnostics())
                        .build();
        try (var provider = SdkTracerProvider.builder().addSpanProcessor(processor).build()) {
            var tracer = provider.get("test");
            tracer.spanBuilder("first").startSpan().end();
            assertThat(exporter.started.await(2, TimeUnit.SECONDS)).isTrue();
            try {
                for (int count = 0; count < 10; count++) {
                    tracer.spanBuilder("next").startSpan().end();
                }
                assertThat(output.getAll()).containsOnlyOnce("Mimir OTLP 批处理队列已满");
            } finally {
                exporter.unblock.succeed();
            }
            assertThat(provider.forceFlush().join(2, TimeUnit.SECONDS).isSuccess()).isTrue();
            assertThat(exporter.sent.get()).isEqualTo(3);
        }
    }

    @Test
    void sanitizingExporterRateLimitsFailureDiagnosticsForFailedResultsAndExceptions(
            CapturedOutput output) {
        var diagnostics = new ExportDiagnostics();
        SpanExporter failedResultExporter = exporterOf(CompletableResultCode::ofFailure);
        SpanExporter throwingExporter =
                exporterOf(
                        () -> {
                            throw new IllegalStateException("network down");
                        });
        var resource = io.opentelemetry.sdk.resources.Resource.empty();
        var failedWrapper = new SanitizingSpanExporter(failedResultExporter, resource, diagnostics);
        var throwingWrapper = new SanitizingSpanExporter(throwingExporter, resource, diagnostics);

        assertThat(failedWrapper.export(java.util.List.of()).isSuccess()).isFalse();
        assertThat(failedWrapper.export(java.util.List.of()).isSuccess()).isFalse();
        assertThat(throwingWrapper.export(java.util.List.of()).isSuccess()).isFalse();
        assertThat(output.getAll()).containsOnlyOnce("Mimir OTLP 导出失败");
    }

    private static SpanExporter exporterOf(Supplier<CompletableResultCode> onExport) {
        return new SpanExporter() {
            @Override
            public CompletableResultCode export(Collection<SpanData> spans) {
                return onExport.get();
            }

            @Override
            public CompletableResultCode flush() {
                return CompletableResultCode.ofSuccess();
            }

            @Override
            public CompletableResultCode shutdown() {
                return CompletableResultCode.ofSuccess();
            }
        };
    }

    private static final class BlockedExporter implements SpanExporter {
        final CountDownLatch started = new CountDownLatch(1);
        final CompletableResultCode unblock = new CompletableResultCode();
        final AtomicInteger sent = new AtomicInteger();

        @Override
        public CompletableResultCode export(Collection<SpanData> spans) {
            sent.addAndGet(spans.size());
            started.countDown();
            return unblock;
        }

        @Override
        public CompletableResultCode flush() {
            return CompletableResultCode.ofSuccess();
        }

        @Override
        public CompletableResultCode shutdown() {
            return CompletableResultCode.ofSuccess();
        }
    }
}
