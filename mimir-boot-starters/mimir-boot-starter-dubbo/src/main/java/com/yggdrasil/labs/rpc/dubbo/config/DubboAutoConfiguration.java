package com.yggdrasil.labs.rpc.dubbo.config;

import java.util.concurrent.atomic.AtomicReference;

import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.spring.ReferenceBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;

import com.yggdrasil.labs.rpc.core.config.RpcCoreAutoConfiguration;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

/** 为 Dubbo SPI 过滤器发布 Spring 管理的 RPC 依赖快照。 */
@AutoConfiguration(
        after = RpcCoreAutoConfiguration.class,
        afterName = "com.yggdrasil.labs.tracing.config.TracingRpcAutoConfiguration")
@EnableConfigurationProperties(DubboProperties.class)
@ConditionalOnProperty(
        prefix = "mimir.boot.dubbo",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class DubboAutoConfiguration implements DisposableBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(DubboAutoConfiguration.class);
    private final AtomicReference<RpcDubboSupportHolder.Snapshot> publishedSnapshot =
            new AtomicReference<>();

    /** 在 RPC 核心组件就绪后发布 Dubbo 过滤器使用的依赖。 */
    @Bean
    @ConditionalOnProperty(
            prefix = "mimir.boot.rpc.core",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    @ConditionalOnBean({RpcHookChain.class, RpcTracerBridge.class})
    public RpcDubboSupportHolder rpcDubboSupportHolder(
            DubboProperties properties,
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            ObjectProvider<RpcTracingStrategy> tracingStrategy,
            Environment environment) {
        LOGGER.debug(
                "Creating RpcDubboSupportHolder with enabled={}, contextPropagationEnabled={}",
                properties.isEnabled(),
                properties.isContextPropagationEnabled());
        boolean tracingEnabled =
                Boolean.TRUE.equals(
                        environment.getProperty("mimir.boot.tracing.enabled", Boolean.class));
        this.publishedSnapshot.set(
                RpcDubboSupportHolder.publish(
                        hookChain,
                        tracerBridge,
                        properties,
                        tracingEnabled ? tracingStrategy.getIfUnique() : null));
        return RpcDubboSupportHolder.getInstance();
    }

    /** 在 Dubbo 服务导出与引用代理创建前触发依赖快照发布，避免初始化时序失效。 */
    @Bean
    @ConditionalOnClass(name = "org.apache.dubbo.config.spring.ReferenceBean")
    static BeanPostProcessor rpcDubboSupportBootstrapPostProcessor(
            ObjectProvider<RpcDubboSupportHolder> holders) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessBeforeInitialization(Object bean, String name) {
                if (bean instanceof ServiceConfig<?>
                        || bean instanceof ReferenceConfig<?>
                        || bean instanceof ReferenceBean<?>) {
                    holders.getIfAvailable();
                }
                return bean;
            }
        };
    }

    /** 保留直接调用自动配置工厂方法的兼容入口。 */
    public RpcDubboSupportHolder rpcDubboSupportHolder(
            DubboProperties properties, RpcHookChain hookChain, RpcTracerBridge tracerBridge) {
        this.publishedSnapshot.set(
                RpcDubboSupportHolder.publish(hookChain, tracerBridge, properties, null));
        return RpcDubboSupportHolder.getInstance();
    }

    @Override
    public void destroy() {
        RpcDubboSupportHolder.clear(this.publishedSnapshot.getAndSet(null));
    }
}
