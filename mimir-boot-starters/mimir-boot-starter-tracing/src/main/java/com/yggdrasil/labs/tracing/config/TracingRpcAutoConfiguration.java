package com.yggdrasil.labs.tracing.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.tracing.core.ConditionalOnTracingProperty;
import com.yggdrasil.labs.tracing.core.TracingPipeline;
import com.yggdrasil.labs.tracing.rpc.OtelRpcTracingStrategy;

/** 在可选的 RPC Core 中提供 W3C 追踪策略。 */
@AutoConfiguration(after = TracingPipelineAutoConfiguration.class)
@ConditionalOnClass(name = "com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy")
@ConditionalOnProperty(
        prefix = "mimir.boot.rpc.core",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class TracingRpcAutoConfiguration {
    @Bean
    @ConditionalOnTracingProperty("mimir.boot.tracing.enabled")
    @ConditionalOnMissingBean
    RpcTracingStrategy mimirRpcTracingStrategy(TracingPipeline pipeline) {
        return new OtelRpcTracingStrategy(pipeline.tracer());
    }
}
