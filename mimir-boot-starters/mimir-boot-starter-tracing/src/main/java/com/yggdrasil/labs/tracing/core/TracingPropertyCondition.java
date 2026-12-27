package com.yggdrasil.labs.tracing.core;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** 复用 Spring {@code Binder} 的布尔绑定规则，消除字面 {@code true} 与属性绑定间的分歧。 */
public final class TracingPropertyCondition extends SpringBootCondition {
    /** 按布尔配置绑定语义解析开关，未配置时返回 {@code false}，非法布尔值直接抛出绑定异常。 */
    public static boolean isEnabled(Environment environment, String property) {
        return Binder.get(environment).bind(property, Boolean.class).orElse(false);
    }

    @Override
    public ConditionOutcome getMatchOutcome(
            ConditionContext context, AnnotatedTypeMetadata metadata) {
        var attributes =
                metadata.getAnnotationAttributes(ConditionalOnTracingProperty.class.getName());
        ConditionMessage.Builder message =
                ConditionMessage.forCondition(ConditionalOnTracingProperty.class);
        if (attributes == null) {
            return ConditionOutcome.noMatch(message.because("未声明属性键"));
        }
        String[] properties = (String[]) attributes.get("value");
        if (properties == null || properties.length == 0) {
            return ConditionOutcome.noMatch(message.because("属性键为空"));
        }
        List<String> disabled = new ArrayList<>();
        for (String property : properties) {
            if (!isEnabled(context.getEnvironment(), property)) {
                disabled.add(property);
            }
        }
        if (!disabled.isEmpty()) {
            return ConditionOutcome.noMatch(message.didNotFind("启用的布尔开关").items(disabled));
        }
        return ConditionOutcome.match(
                message.foundExactly("全部启用: " + String.join(", ", properties)));
    }
}
