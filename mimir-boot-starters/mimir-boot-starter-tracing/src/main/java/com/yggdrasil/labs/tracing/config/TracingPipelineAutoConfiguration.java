package com.yggdrasil.labs.tracing.config;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

import com.yggdrasil.labs.tracing.core.ConditionalOnTracingProperty;
import com.yggdrasil.labs.tracing.core.TraceObservationHandler;
import com.yggdrasil.labs.tracing.core.TracingPipeline;
import com.yggdrasil.labs.tracing.core.TracingPropertyCondition;
import com.yggdrasil.labs.tracing.export.ExportDiagnostics;
import com.yggdrasil.labs.tracing.export.SanitizingSpanExporter;

import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.TracerProvider;
import io.opentelemetry.sdk.resources.Resource;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor;
import io.opentelemetry.sdk.trace.samplers.Sampler;

/** 显式启用后选择一个共享的追踪 provider 和 ObservationRegistry。 */
@AutoConfiguration(
        after = TracingAutoConfiguration.class,
        afterName = {
            "org.springframework.boot.actuate.autoconfigure.observation.ObservationAutoConfiguration",
            "org.springframework.boot.actuate.autoconfigure.tracing.OpenTelemetryAutoConfiguration",
            "org.springframework.boot.actuate.autoconfigure.tracing.MicrometerTracingAutoConfiguration",
            "org.springframework.boot.actuate.autoconfigure.tracing.NoopTracerAutoConfiguration"
        })
@ConditionalOnTracingProperty("mimir.boot.tracing.enabled")
public class TracingPipelineAutoConfiguration {
    private static final Logger LOGGER =
            LoggerFactory.getLogger(TracingPipelineAutoConfiguration.class);
    static final String SAMPLING_PROPERTY = "management.tracing.sampling.probability";
    static final String INSTRUMENTATION_NAME = "mimir.boot.tracing";
    static final String EXPORT_PROPERTY = "mimir.boot.tracing.export.enabled";
    private static final String RESOURCE_ATTRIBUTES_PREFIX =
            "management.opentelemetry.resource-attributes";
    private static final String SERVICE_NAME_KEY = "service.name";
    private static final List<String> SERVICE_IDENTITY_KEYS =
            List.of("service.namespace", "service.version", "service.instance.id");

    @Bean
    @ConditionalOnMissingBean
    ObservationRegistry mimirObservationRegistry() {
        return ObservationRegistry.create();
    }

    @Bean
    @ConditionalOnMissingBean(TracerProvider.class)
    @SuppressWarnings("PMD.CloseResource") // 所有权交给 Spring 管理的 SdkTracerProvider，异常路径兜底关闭。
    SdkTracerProvider mimirTracerProvider(
            Environment environment, TracingAutoConfiguration configuration) {
        BatchSpanProcessor processor = null;
        try {
            var builder =
                    SdkTracerProvider.builder()
                            .setResource(serviceResource(environment))
                            .setSampler(sampler(environment));
            if (configuration.hasExporter()) {
                processor = batchProcessor(configuration, environment);
                builder.addSpanProcessor(processor);
            }
            return builder.build();
        } catch (RuntimeException | Error failure) {
            if (processor != null) {
                processor.close();
            }
            throw failure;
        }
    }

    @Bean
    @Lazy(false)
    TracingPipeline mimirTracingPipeline(
            ConfigurableListableBeanFactory beans,
            Environment environment,
            ObjectProvider<MicrometerPipeline> micrometer,
            TracerProvider provider,
            ObservationRegistry registry,
            TracingAutoConfiguration configuration) {
        if (registry == ObservationRegistry.NOOP) {
            throw new IllegalStateException(
                    "mimir.boot.tracing.enabled=true 时 ObservationRegistry 必须可用，冲突 Bean "
                            + String.join(
                                    ", ", beans.getBeanNamesForType(ObservationRegistry.class)));
        }
        if (!environment.getProperty("management.tracing.enabled", boolean.class, true)) {
            throw new IllegalStateException(
                    "mimir.boot.tracing.enabled=true 与 management.tracing.enabled=false 冲突。");
        }
        if (configuration.hasExporter()) {
            throw new IllegalStateException(
                    EXPORT_PROPERTY + "=true 时无法接管应用的追踪 provider。请关闭 Mimir 导出以保留应用管线。");
        }
        requireCompatibleSampler(provider, environment);
        var tracer = provider.get(INSTRUMENTATION_NAME);
        var nativePipeline = micrometer.getIfAvailable();
        boolean reuseNativeHandlers =
                nativePipeline != null && nativePipeline.nativeTracing(registry, provider);
        if (!reuseNativeHandlers) {
            registry.observationConfig().observationHandler(new TraceObservationHandler(tracer));
        }
        boolean exportEnabled = TracingPropertyCondition.isEnabled(environment, EXPORT_PROPERTY);
        String providerOwner =
                beans.containsBeanDefinition("mimirTracerProvider")
                        ? "mimir-managed"
                        : "external-reused";
        LOGGER.info(
                "Mimir 链路追踪已启用: exportEnabled={}, providerOwner={}, observationOwner={}",
                exportEnabled,
                providerOwner,
                reuseNativeHandlers ? "native-bridge" : "mimir-handler");
        return new TracingPipeline(tracer, registry);
    }

    @SuppressWarnings("PMD.CloseResource") // 所有权交给返回的 BatchSpanProcessor，异常路径兜底关闭。
    static BatchSpanProcessor batchProcessor(
            TracingAutoConfiguration configuration, Environment environment) {
        var rawExporter =
                Objects.requireNonNull(configuration.takeExporter(), "OTLP exporter unavailable");
        try {
            var diagnostics = new ExportDiagnostics();
            var exportedResource = serviceResource(environment);
            var exporter = new SanitizingSpanExporter(rawExporter, exportedResource, diagnostics);
            return BatchSpanProcessor.builder(exporter)
                    .setMeterProvider(diagnostics)
                    .setMaxQueueSize(2048)
                    .setMaxExportBatchSize(512)
                    .setScheduleDelay(Duration.ofSeconds(5))
                    .setExporterTimeout(Duration.ofSeconds(5))
                    .build();
        } catch (RuntimeException | Error failure) {
            rawExporter.close();
            throw failure;
        }
    }

    static Resource serviceResource(Environment environment) {
        var attributes = io.opentelemetry.api.common.Attributes.builder();
        String configuredName = readServiceIdentityAttribute(environment, SERVICE_NAME_KEY);
        String appName = readPropertySafely(environment, "spring.application.name");
        String serviceName =
                StringUtils.hasText(configuredName)
                        ? configuredName.trim()
                        : StringUtils.hasText(appName) ? appName.trim() : "unknown_service";
        attributes.put(AttributeKey.stringKey(SERVICE_NAME_KEY), serviceName);
        for (String key : SERVICE_IDENTITY_KEYS) {
            String value = readServiceIdentityAttribute(environment, key);
            if (StringUtils.hasText(value)) {
                attributes.put(AttributeKey.stringKey(key), value.trim());
            }
        }
        return Resource.create(attributes.build());
    }

    private static String readServiceIdentityAttribute(Environment environment, String key) {
        String dotted = readPropertySafely(environment, RESOURCE_ATTRIBUTES_PREFIX + "." + key);
        if (StringUtils.hasText(dotted)) {
            return dotted;
        }
        return readPropertySafely(environment, RESOURCE_ATTRIBUTES_PREFIX + "[" + key + "]");
    }

    private static String readPropertySafely(Environment environment, String key) {
        try {
            return environment.getProperty(key);
        } catch (RuntimeException ignored) {
            // 隔离未解析占位符或非标量转换异常，避免暴露无关属性原值。
            return null;
        }
    }

    @SuppressWarnings("PMD.CloseResource") // 仅检查 Spring 管理的 provider。
    private static void requireCompatibleSampler(TracerProvider provider, Environment environment) {
        if (provider instanceof SdkTracerProvider sdkProvider) {
            var actual = sdkProvider.getSampler();
            double probability = samplingProbability(environment);
            // Boot 3.3 以 float 绑定此属性；同时接受应用自行配置的 double 精度。
            if (parentSampler(probability).equals(actual)
                    || parentSampler((float) probability).equals(actual)) {
                return;
            }
        }
        throw new IllegalStateException("Mimir 追踪需要支持 " + SAMPLING_PROPERTY + " 的父级优先采样策略。");
    }

    private static Sampler parentSampler(double probability) {
        return Sampler.parentBased(Sampler.traceIdRatioBased(probability));
    }

    static Sampler sampler(Environment environment) {
        return parentSampler(samplingProbability(environment));
    }

    private static double samplingProbability(Environment environment) {
        double probability = environment.getProperty(SAMPLING_PROPERTY, double.class, 0.1);
        if (!Double.isFinite(probability) || probability < 0 || probability > 1) {
            throw new IllegalStateException(SAMPLING_PROPERTY + " 必须在 [0, 1] 范围内。");
        }
        return probability;
    }

    interface MicrometerPipeline {
        boolean nativeTracing(ObservationRegistry registry, TracerProvider provider);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "io.micrometer.tracing.Tracer")
    static class MicrometerTracingConfiguration {
        @Bean
        MicrometerPipeline micrometerPipeline(
                ObjectProvider<Tracer> tracers, Environment environment) {
            return new NativeTracingCompatibility(tracers, environment);
        }
    }
}
