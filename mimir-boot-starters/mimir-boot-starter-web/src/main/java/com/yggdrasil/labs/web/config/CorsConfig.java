package com.yggdrasil.labs.web.config;

import java.util.List;
import java.util.Locale;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import lombok.RequiredArgsConstructor;

/**
 * CORS 跨域配置
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>统一配置跨域资源共享策略
 *   <li>支持通过配置文件自定义跨域规则
 *   <li>提供合理的默认配置
 * </ul>
 *
 * <p>Source: https://docs.spring.io/spring-framework/reference/web/webmvc-cors.html
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Configuration
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "mimir.boot.web.cors",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = false)
public class CorsConfig {

    private final WebProperties webProperties;

    /**
     * 配置 CORS 过滤器
     *
     * @return CORS 过滤器
     */
    @Bean
    public CorsFilter corsFilter() {
        WebProperties.Cors corsConfig = webProperties.getCors();
        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOrigins(resolveAllowedOrigins(corsConfig.getAllowedOrigins()));
        applyAllowedMethods(configuration, corsConfig.getAllowedMethods());
        applyAllowedHeaders(configuration, corsConfig.getAllowedHeaders());

        // 设置是否允许携带凭证
        configuration.setAllowCredentials(corsConfig.isAllowCredentials());
        configuration.validateAllowCredentials();

        // 设置预检请求的有效期
        if (corsConfig.getMaxAge() != null) {
            configuration.setMaxAge(corsConfig.getMaxAge().getSeconds());
        }

        // 设置暴露的响应头
        if (corsConfig.getExposedHeaders() != null && !corsConfig.getExposedHeaders().isEmpty()) {
            corsConfig.getExposedHeaders().forEach(configuration::addExposedHeader);
        }

        // 创建 URL 基于的 CORS 配置源
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);

        return new CorsFilter(source);
    }

    private static List<String> resolveAllowedOrigins(List<String> rawOrigins) {
        if (rawOrigins == null || rawOrigins.isEmpty()) {
            throw new IllegalStateException("启用 CORS 时必须配置至少一个允许的 Origin");
        }
        return rawOrigins.stream().map(CorsConfig::normalizeOrigin).toList();
    }

    private static String normalizeOrigin(String origin) {
        if (origin == null || origin.isBlank()) {
            throw new IllegalStateException("启用 CORS 时允许的 Origin 列表不能包含空值或空白项");
        }
        return origin.trim();
    }

    private static void applyAllowedMethods(
            CorsConfiguration configuration, List<String> allowedMethods) {
        if (allowedMethods == null || allowedMethods.isEmpty()) {
            return;
        }
        allowedMethods.stream()
                .filter(method -> method != null && !method.isBlank())
                .map(method -> method.trim().toUpperCase(Locale.ROOT))
                .forEach(configuration::addAllowedMethod);
    }

    private static void applyAllowedHeaders(
            CorsConfiguration configuration, List<String> allowedHeaders) {
        if (allowedHeaders == null || allowedHeaders.isEmpty()) {
            return;
        }
        if (allowedHeaders.contains("*")) {
            configuration.addAllowedHeader("*");
            return;
        }
        allowedHeaders.forEach(configuration::addAllowedHeader);
    }
}
