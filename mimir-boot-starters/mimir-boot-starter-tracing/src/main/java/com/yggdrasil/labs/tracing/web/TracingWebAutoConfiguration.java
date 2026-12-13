package com.yggdrasil.labs.tracing.web;

import java.util.Map;
import java.util.Optional;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationConvention;
import org.springframework.web.filter.ServerHttpObservationFilter;

import com.yggdrasil.labs.log.web.AccessLogContext;
import com.yggdrasil.labs.tracing.tracing.TraceScope;
import com.yggdrasil.labs.tracing.tracing.TracingPipeline;
import com.yggdrasil.labs.web.config.WebAutoConfiguration;
import com.yggdrasil.labs.web.tracing.WebTraceIdentity;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;

/** 仅在 Mimir Web 和全局追踪均开启时接管 MVC 入口。 */
@AutoConfiguration(
        afterName = "com.yggdrasil.labs.tracing.config.TracingPipelineAutoConfiguration",
        beforeName =
                "org.springframework.boot.actuate.autoconfigure.observation.web.servlet.WebMvcObservationAutoConfiguration")
@ConditionalOnClass({WebAutoConfiguration.class, ServerHttpObservationFilter.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnBean(TracingPipeline.class)
@ConditionalOnProperty(
        prefix = "mimir.boot.web",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true)
public class TracingWebAutoConfiguration {
    private static final String REQUEST_ID_KEY = "requestId";

    @Bean
    @ConditionalOnMissingBean(WebTraceIdentity.class)
    WebTraceIdentity webTraceIdentity() {
        return () -> {
            var context = Span.current().getSpanContext();
            return context.isValid() ? Optional.of(context.getTraceId()) : Optional.empty();
        };
    }

    @Bean
    static HttpObservationFilterOwnership httpObservationFilterOwnership(
            ConfigurableListableBeanFactory beanFactory) {
        return new HttpObservationFilterOwnership(beanFactory);
    }

    @Bean
    FilterRegistrationBean<ServerHttpObservationFilter> mimirWebObservationFilter(
            TracingPipeline pipeline,
            ObjectProvider<ServerRequestObservationConvention> conventions,
            ObjectProvider<ServletTraceCompletion> completion,
            Environment environment) {
        String name =
                environment.getProperty(
                        "management.observations.http.server.requests.name",
                        "http.server.requests");
        var convention =
                conventions.getIfAvailable(
                        () -> new DefaultServerRequestObservationConvention(name));
        checkObservationEnabled(
                environment,
                org.springframework.util.StringUtils.hasText(convention.getName())
                        ? convention.getName()
                        : "http.server.requests");
        var filter =
                new TracingServletFilter(
                        pipeline, convention, completion.getIfAvailable(() -> context -> false));
        var registration = new FilterRegistrationBean<ServerHttpObservationFilter>(filter);
        registration.setName("webMvcObservationFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        registration.setAsyncSupported(true);
        registration.setDispatcherTypes(
                DispatcherType.REQUEST, DispatcherType.ASYNC, DispatcherType.ERROR);
        return registration;
    }

    private static void checkObservationEnabled(Environment environment, String name) {
        var enabled =
                Binder.get(environment)
                        .bind(
                                "management.observations.enable",
                                Bindable.mapOf(String.class, Boolean.class))
                        .orElseGet(Map::of);
        String candidate = name;
        while (true) {
            String key = "management.observations.enable." + candidate;
            Boolean value = enabled.get(candidate);
            if (value != null) {
                if (!value) {
                    throw new IllegalStateException(
                            "MVC 入口观察 "
                                    + name
                                    + " 被 "
                                    + key
                                    + "=false 禁用；启用该观察或关闭 mimir.boot.tracing.enabled /"
                                    + " mimir.boot.web.enabled。");
                }
                return;
            }
            int separator = candidate.lastIndexOf('.');
            if (separator < 0) {
                if ("all".equals(candidate)) {
                    return;
                }
                candidate = "all";
            } else {
                candidate = candidate.substring(0, separator);
            }
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.apache.catalina.Context")
    static class TomcatConfiguration {
        @Bean
        TomcatTraceCompletion tomcatTraceCompletion() {
            return new TomcatTraceCompletion();
        }

        @Bean
        WebServerFactoryCustomizer<TomcatServletWebServerFactory> traceTomcatCustomizer(
                TomcatTraceCompletion completion) {
            return factory -> factory.addContextCustomizers(completion);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(AccessLogContext.class)
    static class AccessLogConfiguration {
        @Bean
        @ConditionalOnMissingBean(AccessLogContext.class)
        AccessLogContext tracingAccessLogContext() {
            return new AccessLogContext() {
                @Override
                public RunnableScope capture() {
                    Context captured = Context.current();
                    String requestId = MDC.get(REQUEST_ID_KEY);
                    return action -> {
                        String previousRequestId = MDC.get(REQUEST_ID_KEY);
                        try (TraceScope ignored = new TraceScope(captured)) {
                            if (requestId == null) {
                                MDC.remove(REQUEST_ID_KEY);
                            } else {
                                MDC.put(REQUEST_ID_KEY, requestId);
                            }
                            action.run();
                        } finally {
                            if (previousRequestId == null) {
                                MDC.remove(REQUEST_ID_KEY);
                            } else {
                                MDC.put(REQUEST_ID_KEY, previousRequestId);
                            }
                        }
                    };
                }

                @Override
                public boolean deferUntilCompletion(HttpServletRequest request, Runnable action) {
                    return request.getAttribute(TraceRequestLifecycle.ATTRIBUTE)
                                    instanceof TraceRequestLifecycle lifecycle
                            && lifecycle.onCompletion(action);
                }
            };
        }
    }
}
