package com.yggdrasil.labs.tracing.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.actuate.autoconfigure.observation.ObservationAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.tracing.MicrometerTracingAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.tracing.NoopTracerAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.yggdrasil.labs.tracing.tracing.TracingPipeline;

import feign.Request;
import feign.micrometer.FeignContext;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.exporter.SpanReporter;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelCurrentTraceContext;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import io.opentelemetry.sdk.trace.samplers.Sampler;

class TracingPipelineTest {
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    TracingAutoConfiguration.class,
                                    TracingPipelineAutoConfiguration.class,
                                    TracingBootExporterAutoConfiguration.class));

    @Test
    void disabledStarterAllocatesNoPipeline() {
        runner.run(
                context ->
                        assertThat(context)
                                .doesNotHaveBean(TracingPipeline.class)
                                .doesNotHaveBean(SdkTracerProvider.class));
    }

    @Test
    void enabledStarterUsesOneProviderAndRestoresScope() {
        runner.withClassLoader(
                        new FilteredClassLoader(
                                "io.micrometer.tracing", "io.opentelemetry.exporter"))
                .withPropertyValues("mimir.boot.tracing.enabled=true")
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(SdkTracerProvider.class);
                            assertThat(context).hasSingleBean(ObservationRegistry.class);
                            var registry = context.getBean(ObservationRegistry.class);
                            Observation.start("pipeline.test", registry)
                                    .observe(
                                            () ->
                                                    assertThat(
                                                                    Span.current()
                                                                            .getSpanContext()
                                                                            .isValid())
                                                            .isTrue());
                            assertThat(Span.current().getSpanContext().isValid()).isFalse();
                        });
    }

    @Test
    void noopRegistryIsRejectedByName() {
        runner.withPropertyValues("mimir.boot.tracing.enabled=true")
                .withBean(
                        "unavailableRegistry",
                        ObservationRegistry.class,
                        () -> ObservationRegistry.NOOP)
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("unavailableRegistry"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "mimir.boot.rpc.core.enabled=false",
                "mimir.boot.feign.enabled=false",
                "mimir.boot.feign.context-propagation-enabled=false"
            })
    void disabledFeignKeepsNativeMetricsWithoutFallbackSpans(String disabled) {
        var exporter = InMemorySpanExporter.create();
        runner.withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "management.tracing.sampling.probability=1",
                        disabled)
                .withBean(
                        SdkTracerProvider.class,
                        () ->
                                SdkTracerProvider.builder()
                                        .setSampler(
                                                Sampler.parentBased(Sampler.traceIdRatioBased(1)))
                                        .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                                        .build())
                .run(
                        context -> {
                            var registry = context.getBean(ObservationRegistry.class);
                            var meters = new SimpleMeterRegistry();
                            registry.observationConfig()
                                    .observationHandler(new DefaultMeterObservationHandler(meters));
                            var request =
                                    Request.create(
                                            Request.HttpMethod.GET,
                                            "http://example.test",
                                            Map.of(),
                                            null,
                                            null,
                                            null);
                            Observation.createNotStarted(
                                            "app.feign", () -> new FeignContext(request), registry)
                                    .observe(() -> {});
                            assertThat(meters.get("app.feign").timer().count()).isOne();
                            assertThat(exporter.getFinishedSpanItems()).isEmpty();
                            Observation.createNotStarted("app.other", registry).observe(() -> {});
                            assertThat(exporter.getFinishedSpanItems())
                                    .singleElement()
                                    .satisfies(
                                            span ->
                                                    assertThat(span.getName())
                                                            .isEqualTo("app.other"));
                        });
    }

    @Test
    void actuatorNoopTracerDoesNotPreventFallbackAndMetrics() {
        runner.withConfiguration(
                        AutoConfigurations.of(
                                ObservationAutoConfiguration.class,
                                MicrometerTracingAutoConfiguration.class,
                                NoopTracerAutoConfiguration.class))
                .withClassLoader(new FilteredClassLoader("io.micrometer.tracing.otel.bridge"))
                .withBean(SimpleMeterRegistry.class, SimpleMeterRegistry::new)
                .withPropertyValues("mimir.boot.tracing.enabled=true")
                .run(
                        context -> {
                            var registry = context.getBean(ObservationRegistry.class);
                            Observation.createNotStarted("pipeline.test", registry)
                                    .observe(
                                            () ->
                                                    assertThat(
                                                                    Span.current()
                                                                            .getSpanContext()
                                                                            .isValid())
                                                            .isTrue());
                            assertThat(
                                            context.getBean(SimpleMeterRegistry.class)
                                                    .get("pipeline.test")
                                                    .timer()
                                                    .count())
                                    .isEqualTo(1);
                        });
    }

    @Test
    void emptyBootProcessorAllowsMimirExport() {
        bootPipeline()
                .run(
                        context ->
                                assertThat(context)
                                        .hasSingleBean(SdkTracerProvider.class)
                                        .hasSingleBean(TracingPipeline.class));
    }

    @Test
    void rejectsBootObservationHandlersBackedByAnotherProvider() {
        try (var otherProvider = SdkTracerProvider.builder().build()) {
            bootPipeline()
                    .withPropertyValues("mimir.boot.tracing.export.enabled=false")
                    .withBean(
                            "applicationTracer",
                            OtelTracer.class,
                            () -> bridge(otherProvider.get("other")))
                    .run(
                            context ->
                                    assertThat(context.getStartupFailure())
                                            .hasStackTraceContaining("同一个 OpenTelemetry provider"));
        }
    }

    @Test
    void unregisteredTracingHandlerDoesNotPreventFallback() {
        runner.withUserConfiguration(StandaloneBridge.class)
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "management.tracing.baggage.enabled=false")
                .run(
                        context -> {
                            var registry = context.getBean(ObservationRegistry.class);
                            assertThat(
                                            Observation.createNotStarted("pipeline.test", registry)
                                                    .observe(
                                                            () ->
                                                                    Span.current()
                                                                            .getSpanContext()
                                                                            .isValid()))
                                    .isTrue();
                        });
    }

    @Test
    void rejectsRegisteredTracingHandlerWithoutPropagatingRoles() {
        runner.withUserConfiguration(StandaloneBridge.class)
                .withUserConfiguration(PartialRegistry.class)
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "management.tracing.baggage.enabled=false")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("接收端、发送端和默认追踪处理器"));
    }

    private static OtelTracer bridge(io.opentelemetry.api.trace.Tracer tracer) {
        return new OtelTracer(tracer, new OtelCurrentTraceContext(), event -> {});
    }

    @Configuration(proxyBeanMethods = false)
    static class StandaloneBridge {
        @Bean
        OtelTracer applicationTracer(SdkTracerProvider provider) {
            return bridge(provider.get("application"));
        }

        @Bean
        DefaultTracingObservationHandler applicationHandler(OtelTracer tracer) {
            return new DefaultTracingObservationHandler(tracer);
        }

        @Bean
        ContextPropagators applicationPropagators() {
            return ContextPropagators.create(W3CTraceContextPropagator.getInstance());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class PartialRegistry {
        @Bean
        ObservationRegistry applicationRegistry(DefaultTracingObservationHandler handler) {
            var registry = ObservationRegistry.create();
            registry.observationConfig().observationHandler(handler);
            return registry;
        }
    }

    @Test
    void actualBootReporterRejectsSecondExportPath() {
        bootPipeline()
                .withBean("applicationReporter", SpanReporter.class, () -> span -> {})
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("applicationReporter")
                                        .hasStackTraceContaining(
                                                "mimir.boot.tracing.export.enabled"));
    }

    @Test
    void incompatibleApplicationProviderIsRejectedWithoutBridge() {
        runner.withClassLoader(new FilteredClassLoader("io.micrometer.tracing"))
                .withBean(
                        SdkTracerProvider.class,
                        () ->
                                SdkTracerProvider.builder()
                                        .setSampler(
                                                io.opentelemetry.sdk.trace.samplers.Sampler
                                                        .alwaysOn())
                                        .build())
                .withPropertyValues("mimir.boot.tracing.enabled=true")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("父级优先采样策略"));
    }

    @Test
    void standaloneMicrometerBridgeWithoutHandlersStillRecordsObservation() {
        runner.withBean(
                        SdkTracerProvider.class,
                        () ->
                                SdkTracerProvider.builder()
                                        .setSampler(
                                                io.opentelemetry.sdk.trace.samplers.Sampler
                                                        .parentBased(
                                                                io.opentelemetry.sdk.trace.samplers
                                                                        .Sampler.traceIdRatioBased(
                                                                        0.1)))
                                        .build())
                .withBean(
                        io.opentelemetry.context.propagation.ContextPropagators.class,
                        () ->
                                io.opentelemetry.context.propagation.ContextPropagators.create(
                                        io.opentelemetry.api.trace.propagation
                                                .W3CTraceContextPropagator.getInstance()))
                .withBean(
                        io.micrometer.tracing.Tracer.class,
                        () ->
                                new io.micrometer.tracing.otel.bridge.OtelTracer(
                                        io.opentelemetry.api.trace.TracerProvider.noop()
                                                .get("unused"),
                                        new io.micrometer.tracing.otel.bridge
                                                .OtelCurrentTraceContext(),
                                        event -> {}))
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "management.tracing.baggage.enabled=false")
                .run(
                        context ->
                                Observation.createNotStarted(
                                                "pipeline.test",
                                                context.getBean(ObservationRegistry.class))
                                        .observe(
                                                () ->
                                                        assertThat(
                                                                        Span.current()
                                                                                .getSpanContext()
                                                                                .isValid())
                                                                .isTrue()));
    }

    @Test
    void serviceResourceCopiesOnlyControlledServiceIdentityAttributes() {
        var env =
                new org.springframework.mock.env.MockEnvironment()
                        .withProperty("spring.application.name", "fallback-app")
                        .withProperty(
                                "management.opentelemetry.resource-attributes.service.name",
                                "orders-api")
                        .withProperty(
                                "management.opentelemetry.resource-attributes.service.namespace",
                                "commerce")
                        .withProperty(
                                "management.opentelemetry.resource-attributes[service.version]",
                                "2.5.0")
                        .withProperty(
                                "management.opentelemetry.resource-attributes.service.instance.id",
                                "node-1")
                        .withProperty("management.opentelemetry.resource-attributes", "scalar-junk")
                        .withProperty(
                                "management.opentelemetry.resource-attributes.secret.token",
                                "do-not-export");
        var resource = TracingPipelineAutoConfiguration.serviceResource(env);
        assertThat(
                        resource.getAttribute(
                                io.opentelemetry.api.common.AttributeKey.stringKey("service.name")))
                .isEqualTo("orders-api");
        assertThat(
                        resource.getAttribute(
                                io.opentelemetry.api.common.AttributeKey.stringKey(
                                        "service.namespace")))
                .isEqualTo("commerce");
        assertThat(
                        resource.getAttribute(
                                io.opentelemetry.api.common.AttributeKey.stringKey(
                                        "service.version")))
                .isEqualTo("2.5.0");
        assertThat(
                        resource.getAttribute(
                                io.opentelemetry.api.common.AttributeKey.stringKey(
                                        "service.instance.id")))
                .isEqualTo("node-1");
        assertThat(
                        resource.getAttribute(
                                io.opentelemetry.api.common.AttributeKey.stringKey("secret.token")))
                .isNull();
    }

    private ApplicationContextRunner bootPipeline() {
        return runner.withConfiguration(
                        AutoConfigurations.of(
                                org.springframework.boot.actuate.autoconfigure.opentelemetry
                                        .OpenTelemetryAutoConfiguration.class,
                                org.springframework.boot.actuate.autoconfigure.tracing
                                        .OpenTelemetryAutoConfiguration.class,
                                MicrometerTracingAutoConfiguration.class,
                                ObservationAutoConfiguration.class))
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "mimir.boot.tracing.export.enabled=true",
                        "mimir.boot.tracing.export.endpoint=http://collector:4318/v1/traces",
                        "management.tracing.baggage.enabled=false",
                        "management.tracing.propagation.type=w3c");
    }
}
