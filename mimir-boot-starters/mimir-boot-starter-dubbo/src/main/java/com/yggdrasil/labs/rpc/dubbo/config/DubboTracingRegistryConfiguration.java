package com.yggdrasil.labs.rpc.dubbo.config;

import org.apache.dubbo.config.AbstractConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.spring.ReferenceBean;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.apache.dubbo.rpc.model.ModuleModel;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;

import com.yggdrasil.labs.rpc.core.config.RpcTracingEnabledCondition;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

import io.micrometer.observation.ObservationRegistry;

/** 在服务导出和引用初始化之前发布同一观测注册表。 */
@AutoConfiguration(after = DubboAutoConfiguration.class)
@ConditionalOnClass(ObservationRegistry.class)
@ConditionalOnProperty(
        prefix = "mimir.boot.dubbo",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class DubboTracingRegistryConfiguration {
    @Bean
    @Conditional(RpcTracingEnabledCondition.class)
    static BeanPostProcessor rpcDubboObservationRegistryBridge(
            ListableBeanFactory beanFactory,
            ObjectProvider<ObservationRegistry> registries,
            ObjectProvider<RpcDubboSupportHolder> holders) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String name) {
                if (bean instanceof ServiceConfig<?>
                        || bean instanceof ReferenceConfig<?>
                        || bean instanceof ReferenceBean<?>) {
                    RpcDubboSupportHolder holder = holders.getIfAvailable();
                    if (holder != null && RpcDubboSupportHolder.current().tracingEnabled()) {
                        ApplicationModel model = resolveApplicationModel(bean, beanFactory);
                        ObservationRegistry registry = registries.getIfUnique();
                        if (model != null && registry != null) {
                            bind(model, registry);
                        }
                    }
                }
                return bean;
            }
        };
    }

    private static ApplicationModel resolveApplicationModel(
            Object bean, ListableBeanFactory beanFactory) {
        // 优先从当前 Spring 容器解析专属模型，避免过早调用 AbstractConfig.getScopeModel() 触发绑定到全局默认模型的副作用。
        ApplicationModel fromContainer =
                beanFactory.getBeanProvider(ApplicationModel.class).getIfUnique();
        if (fromContainer != null) {
            return fromContainer;
        }
        ModuleModel moduleModel = beanFactory.getBeanProvider(ModuleModel.class).getIfUnique();
        if (moduleModel != null) {
            return moduleModel.getApplicationModel();
        }
        if (bean instanceof AbstractConfig config) {
            return config.getApplicationModel();
        }
        return null;
    }

    // 必须比较实例身份，equals 相同不能证明两端使用同一处理器管线。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    static void bind(ApplicationModel model, ObservationRegistry registry) {
        ObservationRegistry existing = model.getBeanFactory().getBean(ObservationRegistry.class);
        if (existing != null && existing != registry) {
            throw new IllegalStateException(
                    "Dubbo 与 Spring 的 ObservationRegistry 不一致，请在服务导出前使用同一注册表，或关闭"
                            + " mimir.boot.dubbo.context-propagation-enabled");
        }
        if (existing == null) {
            model.getBeanFactory().registerBean(registry);
        }
    }
}
