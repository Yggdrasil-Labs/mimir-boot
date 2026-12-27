package com.yggdrasil.labs.mybatis.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** SQL 日志开关使用与属性绑定相同的布尔语义，未配置时保留各拦截器的默认策略。 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Conditional(ConditionalOnBooleanProperty.Enabled.class)
@interface ConditionalOnBooleanProperty {
    String value();

    final class Enabled extends SpringBootCondition {
        @Override
        public ConditionOutcome getMatchOutcome(
                ConditionContext context, AnnotatedTypeMetadata metadata) {
            String key =
                    metadata.getAnnotations()
                            .get(ConditionalOnBooleanProperty.class)
                            .getString("value");
            var environment = context.getEnvironment();
            // 显式空串不能像缺省值一样开启日志。
            boolean enabled =
                    Binder.get(environment)
                            .bind(key, Boolean.class)
                            .orElse(!environment.containsProperty(key));
            return new ConditionOutcome(enabled, key + " 允许装配：" + enabled);
        }
    }
}
