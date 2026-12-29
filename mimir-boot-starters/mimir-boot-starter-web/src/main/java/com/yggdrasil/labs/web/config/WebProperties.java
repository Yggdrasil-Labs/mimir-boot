package com.yggdrasil.labs.web.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.DeprecatedConfigurationProperty;

import lombok.AccessLevel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

/**
 * Web 层配置属性
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>统一配置 Web 层的通用特性
 *   <li>支持 CORS、序列化和响应增强等配置
 *   <li>提供合理的默认值
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Data
@ConfigurationProperties(prefix = "mimir.boot.web")
public class WebProperties {

    /** 是否启用 Web 增强功能 默认：true */
    private boolean enabled = true;

    /** CORS 配置 */
    private Cors cors = new Cors();

    /** 序列化配置 */
    private Serialization serialization = new Serialization();

    /** MVC 参数绑定配置 */
    private Mvc mvc = new Mvc();

    /** JSON 协议兼容配置 */
    private Json json = new Json();

    /** 已弃用的安全配置，仅为保持 2.x Java API 与配置绑定兼容而保留。 */
    @Deprecated(since = "2.1.1", forRemoval = false)
    private Security security = new Security();

    /** 响应增强配置 */
    private Response response = new Response();

    /**
     * 获取已弃用的安全配置。
     *
     * @return 仅用于兼容的安全配置
     * @deprecated 该配置从未被 starter 消费；上传限制请使用 Spring Boot multipart 配置，XSS 防护由应用负责
     */
    @Deprecated(since = "2.1.1", forRemoval = false)
    @DeprecatedConfigurationProperty(
            reason = "该配置从未被 starter 消费；请使用 Spring Boot multipart 配置和应用侧 XSS 防护",
            since = "2.1.1")
    public Security getSecurity() {
        return security;
    }

    /**
     * 设置已弃用的安全配置。
     *
     * @param security 仅用于兼容的安全配置
     * @deprecated 该配置从未被 starter 消费
     */
    @Deprecated(since = "2.1.1", forRemoval = false)
    public void setSecurity(Security security) {
        this.security = security;
    }

    /** CORS 跨域配置 */
    @Data
    public static class Cors {
        /** 是否启用 CORS 默认：false */
        private boolean enabled = false;

        /** 允许的源 默认：空白名单 */
        private List<String> allowedOrigins = new ArrayList<>();

        /** 允许的 HTTP 方法 默认：GET, POST, PUT, DELETE, PATCH, OPTIONS */
        private List<String> allowedMethods =
                new ArrayList<>(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));

        /** 允许的请求头 默认：* */
        private List<String> allowedHeaders = new ArrayList<>(List.of("*"));

        /** 是否允许携带凭证 默认：false */
        private boolean allowCredentials = false;

        /** 预检请求的有效期（Duration 格式，如 1h 或 3600s；无单位数值按毫秒解析） 默认：1h */
        private Duration maxAge = Duration.ofHours(1);

        /** 暴露的响应头 */
        private List<String> exposedHeaders = new ArrayList<>();
    }

    /** 序列化配置 */
    @Data
    public static class Serialization {
        /** 日期时间格式 默认：yyyy-MM-dd HH:mm:ss */
        private String dateTimeFormat = "yyyy-MM-dd HH:mm:ss";

        /** 日期格式 默认：yyyy-MM-dd */
        private String dateFormat = "yyyy-MM-dd";

        /** 时间格式 默认：HH:mm:ss */
        private String timeFormat = "HH:mm:ss";

        /** 时区 默认：Asia/Shanghai */
        private String timeZone = "Asia/Shanghai";

        /** 是否写入空值 默认：false（不写入 null 值） */
        private boolean writeNulls = false;

        /** 是否美化输出（格式化 JSON） 默认：false */
        private boolean prettyPrint = false;

        /** 是否忽略未知属性 默认：true */
        private boolean ignoreUnknownProperties = true;

        @Getter(AccessLevel.NONE)
        @Setter(AccessLevel.NONE)
        @EqualsAndHashCode.Exclude
        @ToString.Exclude
        private boolean ignoreUnknownPropertiesConfigured;

        /** 是否将超出 JavaScript 安全整数范围的业务整数输出为字符串 默认：false */
        private boolean writeLargeIntegersAsString = false;

        /**
         * 设置是否忽略未知属性，并标记该项已被显式配置。
         *
         * @param ignoreUnknownProperties 为 {@code true} 时忽略未知属性，为 {@code false} 时拒绝未知属性
         */
        public void setIgnoreUnknownProperties(boolean ignoreUnknownProperties) {
            this.ignoreUnknownProperties = ignoreUnknownProperties;
            this.ignoreUnknownPropertiesConfigured = true;
        }

        boolean isIgnoreUnknownPropertiesConfigured() {
            return ignoreUnknownPropertiesConfigured;
        }
    }

    /** MVC 参数绑定配置 */
    @Data
    public static class Mvc {
        /** 是否为 Java Time 参数补充缺省日期格式 默认：true */
        private boolean dateFormatEnabled = true;
    }

    /** JSON 协议兼容配置 */
    @Data
    public static class Json {
        /** 是否保留公共响应中的旧 fail 字段 默认：false */
        private boolean includeLegacyFail = false;
    }

    /**
     * 已弃用的安全配置载体。
     *
     * @deprecated 这些属性从未被 starter 消费，仅为保持 2.x 兼容而保留
     */
    @Data
    @Deprecated(since = "2.1.1", forRemoval = false)
    public static class Security {
        /** 是否启用安全增强 默认：true */
        private boolean enabled = true;

        /** 最大请求大小（MB） 默认：10MB */
        private int maxRequestSize = 10;

        /** 单个文件最大大小（MB） 默认：10MB */
        private int maxFileSize = 10;

        /** 是否启用 XSS 防护 默认：true */
        private boolean xssProtectionEnabled = true;

        /**
         * 获取已弃用的安全增强开关。
         *
         * @return 仅用于兼容的开关值
         * @deprecated 该配置从未在运行时生效；保留仅为 2.x 兼容。
         */
        @Deprecated(since = "2.1.1", forRemoval = false)
        @DeprecatedConfigurationProperty(reason = "该配置从未在运行时生效；保留仅为 2.x 兼容。", since = "2.1.1")
        public boolean isEnabled() {
            return enabled;
        }

        /**
         * 获取已弃用的最大请求大小配置。
         *
         * @return 仅用于兼容的配置值
         * @deprecated 该配置从未在运行时生效；请求大小限制请使用 spring.servlet.multipart.max-request-size。
         */
        @Deprecated(since = "2.1.1", forRemoval = false)
        @DeprecatedConfigurationProperty(
                reason = "该配置从未在运行时生效；请求大小限制请使用 spring.servlet.multipart.max-request-size。",
                since = "2.1.1")
        public int getMaxRequestSize() {
            return maxRequestSize;
        }

        /**
         * 获取已弃用的单文件最大大小配置。
         *
         * @return 仅用于兼容的配置值
         * @deprecated 该配置从未在运行时生效；单文件大小限制请使用 spring.servlet.multipart.max-file-size。
         */
        @Deprecated(since = "2.1.1", forRemoval = false)
        @DeprecatedConfigurationProperty(
                reason = "该配置从未在运行时生效；单文件大小限制请使用 spring.servlet.multipart.max-file-size。",
                since = "2.1.1")
        public int getMaxFileSize() {
            return maxFileSize;
        }

        /**
         * 获取已弃用的 XSS 防护开关。
         *
         * @return 仅用于兼容的开关值
         * @deprecated 该配置从未在运行时生效；保留仅为 2.x 兼容。
         */
        @Deprecated(since = "2.1.1", forRemoval = false)
        @DeprecatedConfigurationProperty(reason = "该配置从未在运行时生效；保留仅为 2.x 兼容。", since = "2.1.1")
        public boolean isXssProtectionEnabled() {
            return xssProtectionEnabled;
        }
    }

    /** 响应增强配置 */
    @Data
    public static class Response {
        /** 是否启用响应增强（自动添加 traceId 等） 默认：true */
        private boolean enabled = true;

        /** 是否自动填充 traceId 默认：true */
        private boolean autoFillTraceId = true;
    }
}
