package com.yggdrasil.labs.log.config;

import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Log 独占 MDC 开关的布尔解析，日志装配与可选追踪集成复用同一入口。 */
public final class MdcPropagationCondition extends SpringBootCondition {
    private static final String ENABLED_PROPERTY = "mimir.boot.log.mdc.enabled";

    /** 按 Binder 布尔语义解析；未配置时关闭，非法值直接抛出绑定异常。 */
    public static boolean isEnabled(Environment environment) {
        return Binder.get(environment).bind(ENABLED_PROPERTY, Boolean.class).orElse(false);
    }

    @Override
    public ConditionOutcome getMatchOutcome(
            ConditionContext context, AnnotatedTypeMetadata metadata) {
        boolean enabled = isEnabled(context.getEnvironment());
        return new ConditionOutcome(
                enabled,
                ConditionMessage.forCondition(MdcPropagationCondition.class.getSimpleName())
                        .because(ENABLED_PROPERTY + "=" + enabled));
    }
}
