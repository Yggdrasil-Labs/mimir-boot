package com.yggdrasil.labs.rpc.feign.config;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.cloud.openfeign.clientconfig.FeignClientConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.PriorityOrdered;

import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.feign.client.RpcFeignCapability;

/** 在父上下文及命名客户端中为实际参与调用的旧 Capability 补齐追踪策略。 */
@Import(RpcFeignTracingConfiguration.ObservationConfiguration.class)
public class RpcFeignTracingConfiguration {

    /** 静态高优先级后处理器：避免提前创建命名客户端配置，并早于观察替换补齐旧 Capability 策略。 */
    @Bean
    static BeanPostProcessor tracingCapabilityPostProcessor(ConfigurableListableBeanFactory beans) {
        return new CapabilityTracingPostProcessor(beans);
    }

    /** 对齐 OpenFeign 聚合全部 Capability 的机制：只要任一实际参与的 RpcFeignCapability 启用了追踪即返回 true。 */
    static boolean hasTracingCapability(ConfigurableListableBeanFactory beans) {
        FeignClientConfigurer configurer =
                beans.getBeanProvider(FeignClientConfigurer.class).getIfUnique();
        if (configurer != null && !configurer.inheritParentConfiguration()) {
            for (String name : beans.getBeanNamesForType(RpcFeignCapability.class, false, false)) {
                RpcFeignCapability local = beans.getBean(name, RpcFeignCapability.class);
                if (local.isTracingEnabled()) {
                    return true;
                }
            }
            return false;
        }
        return beans.getBeanProvider(RpcFeignCapability.class).stream()
                .anyMatch(RpcFeignCapability::isTracingEnabled);
    }

    private static final class CapabilityTracingPostProcessor
            implements BeanPostProcessor, PriorityOrdered {
        private final ConfigurableListableBeanFactory beans;

        private CapabilityTracingPostProcessor(ConfigurableListableBeanFactory beans) {
            this.beans = beans;
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof RpcFeignCapability capability) {
                capability.initializeTracingStrategy(
                        beans.getBeanProvider(RpcTracingStrategy.class).getIfUnique());
            }
            return bean;
        }
    }

    @ConditionalOnClass(name = "feign.micrometer.MicrometerObservationCapability")
    @Import(RpcFeignObservationConfiguration.class)
    static class ObservationConfiguration {}
}
