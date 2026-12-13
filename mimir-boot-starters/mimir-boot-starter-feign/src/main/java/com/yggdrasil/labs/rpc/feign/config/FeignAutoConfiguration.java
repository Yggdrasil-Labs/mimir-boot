package com.yggdrasil.labs.rpc.feign.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.openfeign.FeignClientSpecification;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import com.yggdrasil.labs.rpc.core.config.RpcCoreAutoConfiguration;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.feign.client.RpcFeignCapability;

/** 将统一 RPC Hook 与上下文传播接入 Feign 客户端。 */
@AutoConfiguration(
        value = "mimirFeignAutoConfiguration",
        after = RpcCoreAutoConfiguration.class,
        afterName = "com.yggdrasil.labs.tracing.config.TracingRpcAutoConfiguration")
@EnableConfigurationProperties(FeignProperties.class)
@ConditionalOnProperty(
        prefix = "mimir.boot.feign",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class FeignAutoConfiguration {
    private static final Logger LOGGER = LoggerFactory.getLogger(FeignAutoConfiguration.class);

    /** 在 RPC 核心组件就绪后提供 Feign 客户端增强能力。 */
    @Bean
    @ConditionalOnProperty(
            prefix = "mimir.boot.rpc.core",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    @ConditionalOnBean({RpcHookChain.class, RpcTracerBridge.class})
    @ConditionalOnMissingBean(RpcFeignCapability.class)
    public RpcFeignCapability rpcFeignCapability(
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            FeignProperties properties,
            ObjectProvider<RpcTracingStrategy> strategy,
            Environment environment) {
        LOGGER.debug(
                "Creating RpcFeignCapability with enabled={}, contextPropagationEnabled={}",
                properties.isEnabled(),
                properties.isContextPropagationEnabled());
        boolean tracingEnabled =
                Boolean.TRUE.equals(
                        environment.getProperty("mimir.boot.tracing.enabled", Boolean.class));
        return new RpcFeignCapability(
                hookChain,
                tracerBridge,
                properties,
                tracingEnabled ? strategy.getIfUnique() : null);
    }

    /** 保留手动构造自动配置时既有的方法入口。 */
    public RpcFeignCapability rpcFeignCapability(
            RpcHookChain hookChain, RpcTracerBridge tracerBridge, FeignProperties properties) {
        return new RpcFeignCapability(hookChain, tracerBridge, properties);
    }

    /** 只在真实追踪明确启用时介入命名客户端的原生观察。 */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(
            name = {"mimir.boot.feign.context-propagation-enabled", "mimir.boot.rpc.core.enabled"},
            havingValue = "true",
            matchIfMissing = true)
    static class TracingConfiguration {
        /** 旧三参 Capability Bean 也必须拥有策略，且不依赖可选的指标观察组件。 */
        @Bean
        @ConditionalOnProperty(name = "mimir.boot.tracing.enabled", havingValue = "true")
        static BeanPostProcessor rpcFeignTracingCapabilityPostProcessor(
                ConfigurableListableBeanFactory beans) {
            return RpcFeignTracingConfiguration.tracingCapabilityPostProcessor(beans);
        }

        @Bean
        @ConditionalOnClass(name = "feign.micrometer.MicrometerObservationCapability")
        @ConditionalOnProperty(name = "mimir.boot.tracing.enabled", havingValue = "true")
        static BeanPostProcessor rpcFeignParentObservationPostProcessor(
                ConfigurableListableBeanFactory beans) {
            return RpcFeignObservationConfiguration.rpcFeignObservationPostProcessor(beans);
        }

        @Bean
        @ConditionalOnProperty(name = "mimir.boot.tracing.enabled", havingValue = "true")
        FeignClientSpecification mimirFeignObservationSpecification() {
            return new FeignClientSpecification(
                    "default.mimirTracing",
                    null,
                    new Class<?>[] {RpcFeignTracingConfiguration.class});
        }
    }
}
