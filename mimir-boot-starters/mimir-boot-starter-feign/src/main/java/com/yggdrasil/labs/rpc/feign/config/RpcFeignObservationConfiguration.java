package com.yggdrasil.labs.rpc.feign.config;

import java.lang.reflect.Field;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.annotation.Bean;

import com.yggdrasil.labs.rpc.feign.client.RpcFeignObservationCapability;
import com.yggdrasil.labs.rpc.feign.client.RpcFeignTransportClients;

import feign.Client;
import feign.micrometer.FeignObservationConvention;
import feign.micrometer.MicrometerObservationCapability;
import io.micrometer.observation.ObservationRegistry;

/** 由 Feign 默认配置在命名子上下文加载，替换实际拥有观察能力的 Bean。 */
public class RpcFeignObservationConfiguration {

    /** 保留应用的注册表及约定；静态声明避免提前实例化命名配置。 */
    @Bean
    static BeanPostProcessor rpcFeignObservationPostProcessor(
            ConfigurableListableBeanFactory beans) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!(bean instanceof MicrometerObservationCapability)
                        || bean instanceof RpcFeignObservationCapability) {
                    return bean;
                }
                if (!RpcFeignTracingConfiguration.hasTracingCapability(beans)) {
                    return bean;
                }
                if (bean.getClass() != MicrometerObservationCapability.class) {
                    throw new IllegalStateException(
                            "Mimir Feign 追踪无法接管自定义 MicrometerObservationCapability 子类，请显式使用"
                                    + " RpcFeignObservationCapability");
                }
                return new RpcFeignObservationCapability(
                        read(bean, "observationRegistry", ObservationRegistry.class),
                        read(
                                bean,
                                "customFeignObservationConvention",
                                FeignObservationConvention.class),
                        () -> {
                            Client client = beans.getBeanProvider(Client.class).getIfUnique();
                            return client == null || RpcFeignTransportClients.allowsTracing(client);
                        });
            }
        };
    }

    private static <T> T read(Object bean, String name, Class<T> type) {
        try {
            Field field = MicrometerObservationCapability.class.getDeclaredField(name);
            field.setAccessible(true);
            return type.cast(field.get(bean));
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalStateException("Mimir Feign 无法接管原生观察能力；支持基线为 Feign 13.5", error);
        }
    }
}
