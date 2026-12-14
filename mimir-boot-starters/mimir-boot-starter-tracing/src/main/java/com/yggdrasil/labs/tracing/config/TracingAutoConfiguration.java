package com.yggdrasil.labs.tracing.config;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Locale;
import java.util.ServiceConfigurationError;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import org.springframework.util.ClassUtils;

import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import io.opentelemetry.sdk.trace.export.SpanExporter;

/** 校验追踪与 OTLP 导出的启动配置。 */
@AutoConfiguration
@EnableConfigurationProperties(TracingProperties.class)
@Lazy(false)
public class TracingAutoConfiguration implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(TracingAutoConfiguration.class);
    private static final String EXPORT_ENABLED = "mimir.boot.tracing.export.enabled";
    private static final String EXPORT_ENDPOINT = "mimir.boot.tracing.export.endpoint";
    private static final String HTTP_EXPORTER =
            "io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter";
    private SpanExporter exporter;

    public TracingAutoConfiguration(
            TracingProperties properties, ResourceLoader resourceLoader, Environment environment) {
        if (!properties.getExport().isEnabled()) {
            exporter = null;
            return;
        }
        if (!properties.isEnabled()) {
            throw new IllegalStateException(
                    "mimir.boot.tracing.enabled=false，" + EXPORT_ENABLED + "=true。请启用追踪或关闭导出。");
        }
        if (!ClassUtils.isPresent(HTTP_EXPORTER, resourceLoader.getClassLoader())) {
            throw new IllegalStateException(
                    EXPORT_ENABLED
                            + "=true 时需要依赖"
                            + " io.opentelemetry:opentelemetry-exporter-otlp。请添加依赖或关闭导出。");
        }
        exporter = createExporter(readEndpoint(environment));
        LOGGER.info("Mimir 链路追踪 OTLP HTTP 导出器已就绪（endpoint 已隐去）");
    }

    private static String readEndpoint(Environment environment) {
        try {
            // 导出开启后才解析占位符，避免 Binder 的失败分析器回显原始地址。
            String value = Binder.get(environment).bind(EXPORT_ENDPOINT, String.class).orElse("");
            URI endpoint = new URI(value);
            if (isHttpEndpoint(endpoint)) {
                return endpoint.getScheme().toLowerCase(Locale.ROOT)
                        + ":"
                        + endpoint.getRawSchemeSpecificPart();
            }
        } catch (RuntimeException | URISyntaxException ignored) {
            // 绑定、占位符解析和 URI 异常均可能含有原值，统一使用固定提示。
        }
        throw new IllegalStateException(
                EXPORT_ENDPOINT
                        + " 须为带路径的绝对 HTTP(S) traces URL，显式端口范围为 1–65535，且不得包含用户信息、查询参数或片段。"
                        + "示例 http://collector:4318/v1/traces。");
    }

    private static SpanExporter createExporter(String endpoint) {
        try {
            return OtlpHttpSpanExporter.builder()
                    .setEndpoint(endpoint)
                    .setTimeout(Duration.ofSeconds(5))
                    .build();
        } catch (LinkageError | ServiceConfigurationError ignored) {
            throw new IllegalStateException(
                    EXPORT_ENABLED
                            + "=true 时无法加载 OTLP HTTP 传输。默认传输需要 com.squareup.okhttp3:okhttp-jvm，"
                            + "请补齐传输依赖或关闭导出。");
        } catch (RuntimeException ignored) {
            // SDK 的异常可能包含完整地址，启动诊断仅披露配置键与修复提示。
            throw new IllegalStateException(
                    "无法创建 OTLP HTTP 导出器，请检查 "
                            + EXPORT_ENDPOINT
                            + "（示例 http://collector:4318/v1/traces）及 HTTP 传输配置。");
        }
    }

    boolean hasExporter() {
        return exporter != null;
    }

    SpanExporter takeExporter() {
        SpanExporter result = exporter;
        exporter = null;
        return result;
    }

    @Override
    public void close() {
        SpanExporter toClose = exporter;
        exporter = null;
        if (toClose != null) {
            try (toClose) {
                // 使用 try-with-resources 确保关闭并释放引用。
            }
        }
    }

    private static boolean isHttpEndpoint(URI endpoint) {
        String scheme = endpoint.getScheme();
        String path = endpoint.getRawPath();
        return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && endpoint.getHost() != null
                && endpoint.getPort() != 0
                && endpoint.getPort() <= 65535
                && path != null
                && !path.isEmpty()
                && endpoint.getRawUserInfo() == null
                && endpoint.getRawQuery() == null
                && endpoint.getRawFragment() == null;
    }
}
