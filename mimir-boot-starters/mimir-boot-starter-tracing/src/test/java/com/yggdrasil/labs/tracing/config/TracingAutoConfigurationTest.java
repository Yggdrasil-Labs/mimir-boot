package com.yggdrasil.labs.tracing.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class TracingAutoConfigurationTest {
    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(TracingAutoConfiguration.class));

    @Test
    void defaultsSkipExporterAndEndpointValidation() {
        runner.withClassLoader(new FilteredClassLoader("io.opentelemetry.exporter"))
                .withPropertyValues("mimir.boot.tracing.export.endpoint=invalid uri")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void exportWithoutTracingFailsWithBothSwitches() {
        runner.withPropertyValues("mimir.boot.tracing.export.enabled=true")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("mimir.boot.tracing.enabled=false")
                                        .hasStackTraceContaining(
                                                "mimir.boot.tracing.export.enabled=true"));
    }

    @Test
    void tracingWithoutExportCanStartWithoutExporter() {
        runner.withClassLoader(new FilteredClassLoader("io.opentelemetry.exporter"))
                .withPropertyValues("mimir.boot.tracing.enabled=true")
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void enabledExportDiagnosesMissingExporter() {
        runner.withClassLoader(new FilteredClassLoader("io.opentelemetry.exporter"))
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "mimir.boot.tracing.export.enabled=true",
                        "mimir.boot.tracing.export.endpoint=http://collector:4318/v1/traces")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining(
                                                "io.opentelemetry:opentelemetry-exporter-otlp"));
    }

    @Test
    void enabledExportRequiresEndpoint() {
        runner.withPropertyValues(
                        "mimir.boot.tracing.enabled=true", "mimir.boot.tracing.export.enabled=true")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining(
                                                "mimir.boot.tracing.export.endpoint")
                                        .hasStackTraceContaining(
                                                "http://collector:4318/v1/traces"));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "http://collector/v1/private-marker space",
                "http://collector:0/private-marker",
                "https://collector:65536/private-marker",
                "http://private-marker@collector/v1/traces",
                "http://collector/v1/traces?private-marker",
                "http://collector/v1/traces#private-marker",
                "file:///private-marker",
                "http://private-marker"
            })
    void enabledExportRejectsInvalidEndpointWithoutDisclosingIt(String endpoint) {
        runner.withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "mimir.boot.tracing.export.enabled=true",
                        "mimir.boot.tracing.export.endpoint=" + endpoint)
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(Throwables.getStackTrace(context.getStartupFailure()))
                                    .contains(
                                            "mimir.boot.tracing.export.endpoint",
                                            "http://collector:4318/v1/traces")
                                    .doesNotContain("private-marker");
                        });
    }
}
