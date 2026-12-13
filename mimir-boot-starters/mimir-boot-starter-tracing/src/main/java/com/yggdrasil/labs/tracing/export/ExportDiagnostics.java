package com.yggdrasil.labs.tracing.export;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.metrics.DoubleCounterBuilder;
import io.opentelemetry.api.metrics.DoubleGaugeBuilder;
import io.opentelemetry.api.metrics.DoubleHistogramBuilder;
import io.opentelemetry.api.metrics.LongCounter;
import io.opentelemetry.api.metrics.LongCounterBuilder;
import io.opentelemetry.api.metrics.LongUpDownCounterBuilder;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.MeterBuilder;
import io.opentelemetry.api.metrics.MeterProvider;
import io.opentelemetry.api.metrics.ObservableLongCounter;
import io.opentelemetry.api.metrics.ObservableLongMeasurement;
import io.opentelemetry.context.Context;

/** 记录来自 BatchSpanProcessor 的实际丢弃，并按失败类型限频诊断。 */
public final class ExportDiagnostics implements MeterProvider {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExportDiagnostics.class);
    private static final long LOG_INTERVAL = Duration.ofMinutes(1).toNanos();
    private static final MeterProvider NOOP = MeterProvider.noop();
    private static final AttributeKey<Boolean> DROPPED = AttributeKey.booleanKey("dropped");

    private final AtomicLong nextDropLog = new AtomicLong(System.nanoTime());
    private final AtomicLong suppressedDrops = new AtomicLong();
    private final AtomicLong nextFailureLog = new AtomicLong(System.nanoTime());

    /** 在发送失败时记录诊断，不读取端点和 Span 内容。 */
    public void failed() {
        if (shouldLog(nextFailureLog)) {
            LOGGER.warn("Mimir OTLP 导出失败，请检查采集端和传输配置。");
        }
    }

    @Override
    public MeterBuilder meterBuilder(String name) {
        return new MeterBuilder() {
            @Override
            public MeterBuilder setSchemaUrl(String schemaUrl) {
                return this;
            }

            @Override
            public MeterBuilder setInstrumentationVersion(String version) {
                return this;
            }

            @Override
            public Meter build() {
                return new BatchMeter(NOOP.get(name));
            }
        };
    }

    private void dropped(long count, Attributes attributes) {
        if (attributes == null || !Boolean.TRUE.equals(attributes.get(DROPPED))) {
            return;
        }
        if (shouldLog(nextDropLog)) {
            long total = count + suppressedDrops.getAndSet(0);
            LOGGER.warn("Mimir OTLP 批处理队列已满，本次丢弃 {} 个 Span。", total);
        } else {
            suppressedDrops.addAndGet(count);
        }
    }

    private static boolean shouldLog(AtomicLong nextLogAt) {
        long now = System.nanoTime();
        long allowed = nextLogAt.get();
        return now - allowed >= 0 && nextLogAt.compareAndSet(allowed, now + LOG_INTERVAL);
    }

    private final class BatchMeter implements Meter {
        private final Meter delegate;

        private BatchMeter(Meter delegate) {
            this.delegate = delegate;
        }

        @Override
        public LongCounterBuilder counterBuilder(String name) {
            // OTel 1.38 的实际入队拒绝由 processedSpans 的 dropped 属性区分。
            var counter = delegate.counterBuilder(name);
            return "processedSpans".equals(name) ? new BatchCounterBuilder(counter) : counter;
        }

        @Override
        public LongUpDownCounterBuilder upDownCounterBuilder(String name) {
            return delegate.upDownCounterBuilder(name);
        }

        @Override
        public DoubleHistogramBuilder histogramBuilder(String name) {
            return delegate.histogramBuilder(name);
        }

        @Override
        public DoubleGaugeBuilder gaugeBuilder(String name) {
            return delegate.gaugeBuilder(name);
        }
    }

    private final class BatchCounterBuilder implements LongCounterBuilder {
        private final LongCounterBuilder delegate;

        private BatchCounterBuilder(LongCounterBuilder delegate) {
            this.delegate = delegate;
        }

        @Override
        public LongCounterBuilder setDescription(String description) {
            return this;
        }

        @Override
        public LongCounterBuilder setUnit(String unit) {
            return this;
        }

        @Override
        public DoubleCounterBuilder ofDoubles() {
            return delegate.ofDoubles();
        }

        @Override
        public ObservableLongCounter buildWithCallback(
                Consumer<ObservableLongMeasurement> callback) {
            return delegate.buildWithCallback(callback);
        }

        @Override
        public LongCounter build() {
            return new LongCounter() {
                @Override
                public void add(long count) {
                    // SDK 的无属性计数不表示丢弃。
                }

                @Override
                public void add(long count, Attributes attributes) {
                    dropped(count, attributes);
                }

                @Override
                public void add(long count, Attributes attributes, Context context) {
                    dropped(count, attributes);
                }
            };
        }
    }
}
