package com.yggdrasil.labs.web.config;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.format.datetime.standard.DateTimeFormatterFactory;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.util.StringUtils;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalTimeSerializer;
import com.yggdrasil.labs.common.response.R;
import com.yggdrasil.labs.web.serialization.MimirSafeIntegerModule;
import com.yggdrasil.labs.web.serialization.RSuccessMixin;

import lombok.RequiredArgsConstructor;

/**
 * Jackson 序列化配置
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>统一配置日期时间格式
 *   <li>配置空值处理策略
 *   <li>配置序列化特性
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Configuration
@RequiredArgsConstructor
@ConditionalOnClass(ObjectMapper.class)
public class JacksonConfig {

    private static final Logger LOGGER = LoggerFactory.getLogger(JacksonConfig.class);

    private final WebProperties webProperties;
    private final ObjectProvider<Module> modules;

    /**
     * 配置 Jackson ObjectMapper 自定义器
     *
     * <p>使用 Jackson2ObjectMapperBuilderCustomizer 来配置 Jackson， 这是 Spring Boot 推荐的方式，不会覆盖已有的
     * ObjectMapper Bean
     *
     * @return Jackson 自定义器
     */
    @Bean
    @Order(10)
    public Jackson2ObjectMapperBuilderCustomizer jackson2ObjectMapperBuilderCustomizer() {
        Set<Class<?>> reportedMixins = ConcurrentHashMap.newKeySet();
        return builder -> {
            WebProperties.Serialization serialization = webProperties.getSerialization();

            // 注册 JavaTimeModule 并配置日期时间格式（与 MVC 参数绑定同源，默认严格校验日期合法性）
            JavaTimeModule javaTimeModule = new JavaTimeModule();

            // 配置 LocalDateTime 序列化/反序列化
            DateTimeFormatter dateTimeFormatter =
                    createStrictFormatter(
                            serialization.getDateTimeFormat(),
                            "mimir.boot.web.serialization.date-time-format");
            javaTimeModule.addSerializer(
                    LocalDateTime.class, new LocalDateTimeSerializer(dateTimeFormatter));
            javaTimeModule.addDeserializer(
                    LocalDateTime.class, new LocalDateTimeDeserializer(dateTimeFormatter));

            // 配置 LocalDate 序列化/反序列化
            DateTimeFormatter dateFormatter =
                    createStrictFormatter(
                            serialization.getDateFormat(),
                            "mimir.boot.web.serialization.date-format");
            javaTimeModule.addSerializer(LocalDate.class, new LocalDateSerializer(dateFormatter));
            javaTimeModule.addDeserializer(
                    LocalDate.class, new LocalDateDeserializer(dateFormatter));

            // 配置 LocalTime 序列化/反序列化
            DateTimeFormatter timeFormatter =
                    createStrictFormatter(
                            serialization.getTimeFormat(),
                            "mimir.boot.web.serialization.time-format");
            javaTimeModule.addSerializer(LocalTime.class, new LocalTimeSerializer(timeFormatter));
            javaTimeModule.addDeserializer(
                    LocalTime.class, new LocalTimeDeserializer(timeFormatter));

            // 安全整数模块先安装，后续业务模块可按 Jackson 的模块顺序覆盖它。
            ArrayList<Module> modulesToInstall = new ArrayList<>();
            if (serialization.isWriteLargeIntegersAsString()) {
                modulesToInstall.add(new MimirSafeIntegerModule());
            }
            modulesToInstall.addAll(modules.orderedStream().toList());
            modulesToInstall.add(javaTimeModule);
            builder.modulesToInstall(modulesToInstall.toArray(Module[]::new));
            builder.timeZone(resolveTimeZone(serialization.getTimeZone()));

            // 配置序列化特性
            if (!serialization.isWriteNulls()) {
                builder.serializationInclusion(JsonInclude.Include.NON_NULL);
            }

            if (serialization.isPrettyPrint()) {
                builder.featuresToEnable(SerializationFeature.INDENT_OUTPUT);
            }

            // 仅在显式配置时覆盖反序列化未知属性策略，未配置时保留 Boot 默认或原生配置。
            configureUnknownProperties(builder, serialization);

            // 禁用将日期写为时间戳
            builder.featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

            if (!webProperties.getJson().isIncludeLegacyFail()) {
                configureLegacyFailMixin(builder, reportedMixins);
            }
        };
    }

    private static void configureUnknownProperties(
            Jackson2ObjectMapperBuilder builder, WebProperties.Serialization serialization) {
        if (!serialization.isIgnoreUnknownPropertiesConfigured()) {
            return;
        }
        if (serialization.isIgnoreUnknownProperties()) {
            builder.featuresToDisable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        } else {
            builder.featuresToEnable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        }
    }

    private static void configureLegacyFailMixin(
            Jackson2ObjectMapperBuilder builder, Set<Class<?>> reportedMixins) {
        builder.postConfigurer(
                mapper -> {
                    // 已有业务 MixIn 时保留业务配置，不用框架 MixIn 替换。
                    Class<?> existing = mapper.findMixInClassFor(R.class);
                    if (existing == null) {
                        mapper.addMixIn(R.class, RSuccessMixin.class);
                    } else if (reportedMixins.add(existing)) {
                        LOGGER.info(
                                "检测到 R 的业务 MixIn {}，跳过框架 MixIn；如需移除 fail，请在业务 MixIn 中忽略 isFail",
                                existing.getName());
                    }
                });
    }

    private static DateTimeFormatter createStrictFormatter(String pattern, String property) {
        try {
            if (!StringUtils.hasText(pattern)) {
                throw new IllegalArgumentException("日期格式不能为空");
            }
            return new DateTimeFormatterFactory(pattern).createDateTimeFormatter();
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("无效的日期格式配置: " + property, ex);
        }
    }

    private static TimeZone resolveTimeZone(String rawTimeZone) {
        if (!StringUtils.hasText(rawTimeZone)) {
            throw new IllegalArgumentException(
                    "无效的时区配置: mimir.boot.web.serialization.time-zone 不能为空");
        }
        String zoneIdText = rawTimeZone.trim();
        // 优先保留 JDK 时区、别名和 GMT+8:30 等旧格式。未知 ID 也会返回 GMT，必须继续校验。
        TimeZone legacy = TimeZone.getTimeZone(zoneIdText);
        if (!"GMT".equals(legacy.getID()) || "GMT".equals(zoneIdText)) {
            return legacy;
        }
        try {
            // 先将 UTC/UT 前缀归一化为纯偏移，避免 TimeZone 静默回退到零时区。
            ZoneId normalized = ZoneId.of(zoneIdText).normalized();
            if (normalized instanceof ZoneOffset offset && offset.getTotalSeconds() % 60 == 0) {
                return TimeZone.getTimeZone(offset);
            }
            throw new DateTimeException("无法转换为分钟精度的固定偏移");
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException(
                    "无效的时区配置: mimir.boot.web.serialization.time-zone=" + rawTimeZone, ex);
        }
    }
}
