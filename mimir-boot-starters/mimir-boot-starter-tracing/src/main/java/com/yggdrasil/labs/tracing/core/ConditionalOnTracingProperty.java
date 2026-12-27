package com.yggdrasil.labs.tracing.core;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.context.annotation.Conditional;

/** 按 Spring {@code Binder} 布尔绑定语义判定追踪开关，确保装配条件与 {@code TracingProperties} 一致。 */
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Conditional(TracingPropertyCondition.class)
public @interface ConditionalOnTracingProperty {
    /** 必须全部绑定为 {@code true} 的配置键。 */
    String[] value();
}
