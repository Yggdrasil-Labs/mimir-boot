package com.yggdrasil.labs.tracing.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class TracingTransportClasspathTest {
    @Test
    void defaultTransportWithoutJvmClassesIsDiagnosedAtStartup() throws Exception {
        var failure = isolatedStartup("okhttp-jvm-", true);
        assertThat(failure)
                .contains(
                        "mimir.boot.tracing.export.enabled=true", "com.squareup.okhttp3:okhttp-jvm")
                .doesNotContain("private-marker");
    }

    @Test
    void disabledStarterLoadsWithoutTheOptionalExporter() throws Exception {
        assertThat(isolatedStartup("opentelemetry-exporter-", false)).isNull();
    }

    private String isolatedStartup(String omittedArtifact, boolean enableExport) throws Exception {
        List<URL> urls = new ArrayList<>();
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            Path path = Path.of(entry);
            if (!path.getFileName().toString().startsWith(omittedArtifact)) {
                urls.add(path.toUri().toURL());
            }
        }
        var thread = Thread.currentThread();
        var previous = thread.getContextClassLoader();
        try (var loader =
                new URLClassLoader(
                        urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            thread.setContextClassLoader(loader);
            return (String)
                    loader.loadClass(Consumer.class.getName())
                            .getMethod("startConsumer", boolean.class)
                            .invoke(null, enableExport);
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    public static class Consumer {
        public static String startConsumer(boolean enableExport) {
            var runner =
                    new ApplicationContextRunner()
                            .withConfiguration(
                                    AutoConfigurations.of(TracingAutoConfiguration.class))
                            .withPropertyValues(
                                    "mimir.boot.tracing.enabled=" + enableExport,
                                    "mimir.boot.tracing.export.enabled=" + enableExport,
                                    "mimir.boot.tracing.export.endpoint=http://collector/private-marker");
            var result = new AtomicReference<String>();
            runner.run(
                    context -> {
                        if (context.getStartupFailure() != null) {
                            result.set(Throwables.getStackTrace(context.getStartupFailure()));
                        }
                    });
            return result.get();
        }
    }
}
