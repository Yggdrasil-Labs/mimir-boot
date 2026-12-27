package com.yggdrasil.labs.rpc.core.config;

import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** 与 Tracing Starter 保持一致的 {@code mimir.boot.tracing.enabled} 布尔绑定条件。 */
public final class RpcTracingEnabledCondition extends SpringBootCondition {
    private static final String TRACING_ENABLED = "mimir.boot.tracing.enabled";

    /** 按 Spring {@code Binder} 布尔语义读取追踪总开关，非法值直接失败。 */
    public static boolean isEnabled(Environment environment) {
        return Binder.get(environment).bind(TRACING_ENABLED, Boolean.class).orElse(false);
    }

    @Override
    public ConditionOutcome getMatchOutcome(
            ConditionContext context, AnnotatedTypeMetadata metadata) {
        ConditionMessage.Builder message =
                ConditionMessage.forCondition(RpcTracingEnabledCondition.class.getSimpleName());
        if (isEnabled(context.getEnvironment())) {
            return ConditionOutcome.match(message.foundExactly(TRACING_ENABLED + "=true"));
        }
        return ConditionOutcome.noMatch(message.didNotFind(TRACING_ENABLED).atAll());
    }
}
