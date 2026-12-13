package com.yggdrasil.labs.tracing.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.actuate.autoconfigure.tracing.SdkTracerProviderBuilderCustomizer;
import org.springframework.boot.actuate.autoconfigure.tracing.SpanExporters;
import org.springframework.boot.actuate.autoconfigure.tracing.SpanProcessors;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import io.micrometer.tracing.exporter.SpanReporter;

/** 在 Boot 持有 provider 时，于构建阶段接入唯一一个 Mimir 批处理器。 */
@AutoConfiguration(
        beforeName =
                "org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration")
@ConditionalOnClass(
        name = {
            "org.springframework.boot.actuate.autoconfigure.tracing.SdkTracerProviderBuilderCustomizer",
            "io.micrometer.tracing.otel.bridge.OtelTracer"
        })
@ConditionalOnProperty(
        prefix = "mimir.boot.tracing",
        name = {"enabled", "export.enabled"},
        havingValue = "true")
public class TracingBootExporterAutoConfiguration {
    private static final Logger LOGGER =
            LoggerFactory.getLogger(TracingBootExporterAutoConfiguration.class);
    private static final String BOOT_OTEL_CONFIGURATION =
            "org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration";

    private static final String BOOT_PROCESSOR = "otelSpanProcessor";

    @Bean
    SdkTracerProviderBuilderCustomizer mimirExporterCustomizer(
            TracingAutoConfiguration configuration,
            Environment environment,
            ConfigurableListableBeanFactory beans,
            ObjectProvider<SpanExporters> exporters,
            ObjectProvider<SpanProcessors> processors,
            ObjectProvider<SpanReporter> reporters) {
        return builder -> {
            requireEmptyBootPipeline(beans, exporters, processors, reporters);
            builder.addSpanProcessor(
                    TracingPipelineAutoConfiguration.batchProcessor(configuration, environment));
            LOGGER.info("Mimir OTLP 批处理器已接入 Boot 托管的 SdkTracerProvider 构建阶段");
        };
    }

    private static void requireEmptyBootPipeline(
            ConfigurableListableBeanFactory beans,
            ObjectProvider<SpanExporters> exporters,
            ObjectProvider<SpanProcessors> processors,
            ObjectProvider<SpanReporter> reporters) {
        var activeExporters = exporters.getIfUnique();
        if (activeExporters == null || !activeExporters.list().isEmpty()) {
            throw conflict(
                    "SpanExporters "
                            + describeConflictBeans(
                                    beans,
                                    io.opentelemetry.sdk.trace.export.SpanExporter.class,
                                    SpanExporters.class));
        }
        if (reporters.stream().findAny().isPresent()) {
            throw conflict(
                    "SpanReporter "
                            + String.join(", ", beans.getBeanNamesForType(SpanReporter.class)));
        }
        var activeProcessors = processors.getIfUnique();
        if (activeProcessors == null || !isDefaultProcessor(beans, activeProcessors)) {
            throw conflict(
                    "SpanProcessors "
                            + describeConflictBeans(
                                    beans,
                                    io.opentelemetry.sdk.trace.SpanProcessor.class,
                                    SpanProcessors.class));
        }
        var customizers = beans.getBeanNamesForType(SdkTracerProviderBuilderCustomizer.class);
        if (customizers.length != 1 || !"mimirExporterCustomizer".equals(customizers[0])) {
            throw conflict("SdkTracerProviderBuilderCustomizer " + String.join(", ", customizers));
        }
    }

    private static String describeConflictBeans(
            ConfigurableListableBeanFactory beans, Class<?> itemType, Class<?> containerType) {
        String[] itemNames = beans.getBeanNamesForType(itemType);
        if (itemNames.length > 0) {
            return String.join(", ", itemNames);
        }
        return String.join(", ", beans.getBeanNamesForType(containerType));
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 必须确认实际参与组装的是同一 Bean 实例。
    private static boolean isDefaultProcessor(
            ConfigurableListableBeanFactory beans, SpanProcessors processors) {
        if (processors.list().isEmpty()) {
            return true;
        }
        if (!beans.containsBeanDefinition(BOOT_PROCESSOR) || processors.list().size() != 1) {
            return false;
        }
        var definition = beans.getBeanDefinition(BOOT_PROCESSOR);
        var factory = definition.getFactoryBeanName();
        var rawFactoryType = factory == null ? null : beans.getType(factory);
        var factoryType = rawFactoryType == null ? null : ClassUtils.getUserClass(rawFactoryType);
        return BOOT_PROCESSOR.equals(definition.getFactoryMethodName())
                && factoryType != null
                && BOOT_OTEL_CONFIGURATION.equals(factoryType.getName())
                && processors.list().get(0) == beans.getBean(BOOT_PROCESSOR);
    }

    private static IllegalStateException conflict(String component) {
        return new IllegalStateException(
                "mimir.boot.tracing.export.enabled=true 时发现冲突或无法确认归属的 "
                        + component
                        + "。请关闭 Mimir 导出或移除冲突组件。");
    }
}
