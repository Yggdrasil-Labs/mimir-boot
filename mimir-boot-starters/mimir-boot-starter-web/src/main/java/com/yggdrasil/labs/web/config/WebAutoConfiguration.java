package com.yggdrasil.labs.web.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import com.yggdrasil.labs.web.advice.ResponseBodyEnhancer;
import com.yggdrasil.labs.web.interceptor.TraceInterceptor;
import com.yggdrasil.labs.web.interceptor.WebInterceptor;
import com.yggdrasil.labs.web.tracing.WebTraceIdentity;

/**
 * Web 层自动配置
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>自动配置 Web 层通用特性
 *   <li>注册响应体增强器、拦截器等组件
 *   <li>支持通过配置文件控制功能开关
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@AutoConfiguration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(
        prefix = "mimir.boot.web",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
@EnableConfigurationProperties(WebProperties.class)
@Import({JacksonConfig.class, CorsConfig.class, WebMvcConfig.class})
public class WebAutoConfiguration {

    /**
     * 注册响应体增强器
     *
     * @param webProperties Web 配置属性
     * @param identity 可选的 Web 追踪身份提供者
     * @return 响应体增强器
     */
    @Bean
    @ConditionalOnMissingBean(ResponseBodyEnhancer.class)
    public ResponseBodyEnhancer responseBodyEnhancer(
            WebProperties webProperties, ObjectProvider<WebTraceIdentity> identity) {
        return new ResponseBodyEnhancer(webProperties, identity.getIfAvailable());
    }

    /** 保留直接调用配置方法的兼容入口。 */
    public ResponseBodyEnhancer responseBodyEnhancer(WebProperties webProperties) {
        return new ResponseBodyEnhancer(webProperties);
    }

    /**
     * 创建内部 MVC advice 包装器，保留 {@link ResponseBodyEnhancer} 的可替换扩展点。
     *
     * @param responseBodyEnhancer 响应体增强器
     * @return MVC 响应 advice
     */
    @Bean
    ResponseBodyEnhancerAdviceFactory.MvcResponseBodyEnhancer responseBodyEnhancerAdvice(
            ResponseBodyEnhancer responseBodyEnhancer) {
        return new ResponseBodyEnhancerAdviceFactory().create(responseBodyEnhancer);
    }

    /**
     * 注册 Trace 拦截器
     *
     * <p>如果应用已提供同类型 Bean，则不创建默认实现。
     *
     * @param identity 可选的 Web 追踪身份提供者
     * @return Trace 拦截器
     */
    @Bean(name = "traceInterceptor")
    @ConditionalOnMissingBean(TraceInterceptor.class)
    public TraceInterceptor traceInterceptor(ObjectProvider<WebTraceIdentity> identity) {
        return new TraceInterceptor(identity.getIfAvailable());
    }

    /** 保留直接调用配置方法的兼容入口。 */
    public TraceInterceptor traceInterceptor() {
        return new TraceInterceptor();
    }

    /**
     * 注册 Web 拦截器
     *
     * @return Web 拦截器
     */
    @Bean
    @ConditionalOnMissingBean(WebInterceptor.class)
    public WebInterceptor webInterceptor() {
        return new WebInterceptor();
    }
}
