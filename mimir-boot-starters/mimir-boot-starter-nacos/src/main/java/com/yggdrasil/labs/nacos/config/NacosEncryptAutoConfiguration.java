package com.yggdrasil.labs.nacos.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import com.yggdrasil.labs.nacos.decrypt.ConfigDecryptProcessor;

/**
 * Nacos 配置加密自动配置
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>自动处理 Nacos 配置中的加密值
 *   <li>支持 ENC(encrypted_value) 格式的配置解密
 *   <li>在应用启动早期阶段进行配置解密
 *   <li>支持配置动态刷新时的解密
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@AutoConfiguration
@ConditionalOnClass(name = "com.alibaba.cloud.nacos.NacosConfigProperties")
@EnableConfigurationProperties(NacosEncryptProperties.class)
public class NacosEncryptAutoConfiguration implements ApplicationContextAware {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(NacosEncryptAutoConfiguration.class);

    private final NacosEncryptProperties properties;
    private ApplicationContext applicationContext;

    public NacosEncryptAutoConfiguration(NacosEncryptProperties properties) {
        this.properties = properties;
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) {
        this.applicationContext = applicationContext;
    }

    /**
     * 监听配置刷新事件，在配置动态刷新时重新解密
     *
     * @param event 环境变更事件
     */
    void onEnvironmentChange(EnvironmentChangeEvent event) {
        if (applicationContext != null
                && applicationContext.getEnvironment()
                        instanceof ConfigurableEnvironment environment) {
            if (NacosConfigDataContextRefresher.consumeRecentlySynced(environment)) {
                LOGGER.debug(
                        "本轮 ConfigData 刷新已同步完成 Nacos 解密覆盖层更新，跳过重复解密，变更的配置键: {}", event.getKeys());
                return;
            }
            if (!NacosEncryptPropertiesResolver.isAnyPrefixBound(environment)) {
                ConfigDecryptProcessor.clearDecryptedPropertySources(environment);
                LOGGER.debug("检测到配置变更但未配置 Nacos 加密前缀，已清理解密覆盖层，变更的配置键: {}", event.getKeys());
                return;
            }
            LOGGER.debug("检测到配置变更，重新处理配置解密，变更的配置键: {}", event.getKeys());
            processDecrypt(environment);
        }
    }

    /**
     * 在配置属性重绑定前更新解密覆盖层，避免绑定 Bean 接收到密文或上一次的明文。
     *
     * @return 最高优先级的环境变更监听器
     */
    @Bean
    public ApplicationListener<EnvironmentChangeEvent> nacosEncryptRefreshListener() {
        return new NacosEncryptRefreshListener(this);
    }

    /**
     * 处理配置解密
     *
     * @param environment Spring 环境配置
     */
    void processDecrypt(ConfigurableEnvironment environment) {
        NacosEncryptProperties activeProperties =
                NacosEncryptPropertiesResolver.resolve(environment, properties);
        LOGGER.debug("开始处理 Nacos 配置解密");
        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(activeProperties);
        processor.process(environment);
    }

    private static final class NacosEncryptRefreshListener
            implements ApplicationListener<EnvironmentChangeEvent>, Ordered {

        private final NacosEncryptAutoConfiguration configuration;

        private NacosEncryptRefreshListener(NacosEncryptAutoConfiguration configuration) {
            this.configuration = configuration;
        }

        @Override
        public void onApplicationEvent(EnvironmentChangeEvent event) {
            configuration.onEnvironmentChange(event);
        }

        @Override
        public int getOrder() {
            return Ordered.HIGHEST_PRECEDENCE;
        }
    }
}
