package com.yggdrasil.labs.tracing.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;

import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;

class TracingStartupTest {
    private static final String ENABLE_TRACING = "--mimir.boot.tracing.enabled=true";
    private static final String ENABLE_EXPORT = "--mimir.boot.tracing.export.enabled=true";
    private static final String CYCLE = "--test.cycle=${test.cycle}";
    private static final String CYCLIC_ENDPOINT =
            "--mimir.boot.tracing.export.endpoint=https://collector/private-marker/${test.cycle}";

    @Test
    void disabledExportSkipsPlaceholderResolution() {
        try (var context = application().run(CYCLE, CYCLIC_ENDPOINT)) {
            assertThat(context.isActive()).isTrue();
        }
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void cyclicEndpointIsRedactedOnStartupFailure(CapturedOutput output) {
        assertThatThrownBy(
                        () ->
                                application()
                                        .run(ENABLE_TRACING, ENABLE_EXPORT, CYCLE, CYCLIC_ENDPOINT)
                                        .close())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .satisfies(
                        error ->
                                assertThat(Throwables.getStackTrace(error))
                                        .contains("mimir.boot.tracing.export.endpoint")
                                        .doesNotContain("private-marker"));
        assertThat(output.getAll()).doesNotContain("private-marker");
    }

    @Test
    void lazyInitializationStillRejectsExportWithoutTracing() {
        assertThatThrownBy(() -> application().run(ENABLE_EXPORT).close())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("mimir.boot.tracing.enabled=false")
                .hasStackTraceContaining("mimir.boot.tracing.export.enabled=true");
    }

    @Test
    void lazyInitializationStillRejectsAnInvalidEndpoint() {
        assertThatThrownBy(
                        () ->
                                application()
                                        .run(
                                                ENABLE_TRACING,
                                                ENABLE_EXPORT,
                                                "--mimir.boot.tracing.export.endpoint=http://collector")
                                        .close())
                .hasRootCauseInstanceOf(IllegalStateException.class)
                .hasStackTraceContaining("mimir.boot.tracing.export.endpoint")
                .hasStackTraceContaining("http://collector:4318/v1/traces");
    }

    @ParameterizedTest
    @ValueSource(strings = {"http", "HTTP", "HtTpS"})
    void tracingAndExportAcceptAValidEndpoint(String scheme) {
        try (var context =
                application()
                        .run(
                                ENABLE_TRACING,
                                ENABLE_EXPORT,
                                "--mimir.boot.tracing.export.endpoint="
                                        + scheme
                                        + "://collector:4318/V1/T%2Fraces")) {
            var beanFactory = context.getBeanFactory();
            var configurationNames =
                    beanFactory.getBeanNamesForType(TracingAutoConfiguration.class);
            assertThat(configurationNames).hasSize(1);
            assertThat(beanFactory.containsSingleton(configurationNames[0])).isTrue();
        }
    }

    @Test
    void exporterReceivesNormalizedSchemeAndUnmodifiedRawPath() {
        var builder = spy(OtlpHttpSpanExporter.builder());
        try (var factory = mockStatic(OtlpHttpSpanExporter.class)) {
            factory.when(OtlpHttpSpanExporter::builder).thenReturn(builder);
            application()
                    .run(
                            ENABLE_TRACING,
                            ENABLE_EXPORT,
                            "--mimir.boot.tracing.export.endpoint=HtTpS://collector:4318/V1/T%2Fraces")
                    .close();
            verify(builder).setEndpoint("https://collector:4318/V1/T%2Fraces");
        }
    }

    private SpringApplicationBuilder application() {
        return new SpringApplicationBuilder(TracingApplication.class)
                .web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF)
                .logStartupInfo(false)
                .lazyInitialization(true);
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration(TracingAutoConfiguration.class)
    static class TracingApplication {}
}
