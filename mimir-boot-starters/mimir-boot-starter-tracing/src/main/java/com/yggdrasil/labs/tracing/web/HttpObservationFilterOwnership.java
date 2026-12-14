package com.yggdrasil.labs.tracing.web;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterRegistration;
import jakarta.servlet.ServletContext;

import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.web.servlet.DelegatingFilterProxyRegistrationBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.context.support.WebApplicationContextUtils;
import org.springframework.web.filter.DelegatingFilterProxy;
import org.springframework.web.filter.ServerHttpObservationFilter;

/** 接管 MVC 时显式拒绝应用注册的第二个 HTTP 观察所有者。 */
final class HttpObservationFilterOwnership implements ServletContextInitializer, InitializingBean {
    private final ConfigurableListableBeanFactory beanFactory;

    HttpObservationFilterOwnership(ConfigurableListableBeanFactory beanFactory) {
        this.beanFactory = beanFactory;
    }

    @Override
    public void onStartup(ServletContext servletContext) {
        check();
    }

    @Override
    public void afterPropertiesSet() {
        // Boot 分组执行初始化器；必须在收集 Bean 时校验，早于任何 Filter 注册。
        check();
    }

    private void check() {
        Set<Filter> registered = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> proxyTargets = new LinkedHashSet<>();
        Set<String> conflicts = new LinkedHashSet<>();
        beanFactory
                .getBeansOfType(FilterRegistrationBean.class, false, false)
                .forEach(
                        (name, registration) -> {
                            Filter filter = registration.getFilter();
                            registered.add(filter);
                            if (registration.isEnabled()
                                    && isApplicationObservation(
                                            filter,
                                            registration.getFilterName(),
                                            registration.getInitParameters(),
                                            null,
                                            beanFactory)) {
                                conflicts.add(name);
                            }
                        });
        beanFactory
                .getBeansOfType(DelegatingFilterProxyRegistrationBean.class, false, false)
                .forEach(
                        (name, registration) -> {
                            String target = proxyTarget(registration);
                            if (target != null) {
                                proxyTargets.add(target);
                                if (registration.isEnabled()
                                        && beanFactory.isTypeMatch(
                                                target, ServerHttpObservationFilter.class)) {
                                    conflicts.add(name);
                                }
                            }
                        });
        for (Class<? extends Filter> type :
                java.util.List.of(ServerHttpObservationFilter.class, DelegatingFilterProxy.class)) {
            beanFactory
                    .getBeansOfType(type, false, false)
                    .forEach(
                            (name, filter) -> {
                                if (!registered.contains(filter)
                                        && !proxyTargets.contains(name)
                                        && isApplicationObservation(
                                                filter, name, Map.of(), null, beanFactory)) {
                                    conflicts.add(name);
                                }
                            });
        }
        rejectConflicts(conflicts);
    }

    static void checkServletRegistrations(
            ServletContext context, ServletTraceCompletion completion) {
        Set<String> conflicts = new LinkedHashSet<>();
        ClassLoader loader = context.getClassLoader();
        // Filter 初始化晚于全部 ServletContextInitializer，也能看到程序注册的观察 Filter。
        context.getFilterRegistrations()
                .forEach(
                        (name, registration) -> {
                            if (isMappedObservation(context, completion, registration, loader)) {
                                conflicts.add(name);
                            }
                        });
        rejectConflicts(conflicts);
    }

    private static boolean isMappedObservation(
            ServletContext context,
            ServletTraceCompletion completion,
            FilterRegistration registration,
            ClassLoader loader) {
        String type = registration.getClassName();
        if ((registration.getUrlPatternMappings().isEmpty()
                        && registration.getServletNameMappings().isEmpty())
                || type == null
                || !ClassUtils.isPresent(type, loader)) {
            return false;
        }
        var filterClass = ClassUtils.resolveClassName(type, loader);
        if (!DelegatingFilterProxy.class.isAssignableFrom(filterClass)) {
            return ServerHttpObservationFilter.class.isAssignableFrom(filterClass)
                    && filterClass != TracingServletFilter.class;
        }
        String name = registration.getName();
        Filter filter = completion.registeredFilter(context, name);
        // 按 Class 注册时 Tomcat 的 FilterDef 不持有实例，目标由注册名和初始化参数决定。
        return isApplicationObservation(
                filter,
                name,
                registration.getInitParameters(),
                context,
                WebApplicationContextUtils.getWebApplicationContext(context));
    }

    private static void rejectConflicts(Set<String> conflicts) {
        if (!conflicts.isEmpty()) {
            throw new IllegalStateException(
                    "MVC 追踪与应用 ServerHttpObservationFilter 注册冲突："
                            + conflicts
                            + "。请移除冲突 Filter 注册以保留 Mimir 容器终态，或关闭"
                            + " mimir.boot.tracing.enabled / mimir.boot.web.enabled 并使用应用观察。");
        }
    }

    private static String proxyTarget(DelegatingFilterProxyRegistrationBean registration) {
        // Boot 3.3 按目标 Bean 名去重，代理注册关闭时也会排除目标 Filter 的自动注册。
        var method =
                ReflectionUtils.findMethod(
                        DelegatingFilterProxyRegistrationBean.class, "getTargetBeanName");
        if (method == null) {
            throw new IllegalStateException("无法核对 Boot 的 Servlet Filter 代理注册目标。");
        }
        ReflectionUtils.makeAccessible(method);
        return (String) ReflectionUtils.invokeMethod(method, registration);
    }

    private static boolean isApplicationObservation(
            Filter filter,
            String name,
            Map<String, String> parameters,
            ServletContext servletContext,
            BeanFactory beans) {
        Filter current = filter;
        DelegatingFilterProxy proxy = null;
        while (current instanceof DelegatingFilterProxy wrapper) {
            // Spring 6.1 的代理既可直接持有 Filter，也可在初始化时按名称查找目标。
            proxy = wrapper;
            current = (Filter) proxyField(proxy, "delegate");
        }
        if (current != null) {
            return current instanceof ServerHttpObservationFilter
                    && !(current instanceof TracingServletFilter);
        }
        String target = "targetBeanName";
        String configured = proxy == null ? null : (String) proxyField(proxy, target);
        String beanName = parameters.getOrDefault(target, configured == null ? name : configured);
        BeanFactory owner = proxyContext(proxy, parameters, servletContext, beans);
        return owner != null
                && owner.containsBean(beanName)
                && owner.isTypeMatch(beanName, ServerHttpObservationFilter.class);
    }

    private static BeanFactory proxyContext(
            DelegatingFilterProxy proxy,
            Map<String, String> parameters,
            ServletContext context,
            BeanFactory fallback) {
        if (proxy != null
                && proxyField(proxy, "webApplicationContext") instanceof BeanFactory explicit) {
            return explicit;
        }
        String attribute =
                parameters.getOrDefault(
                        "contextAttribute", proxy == null ? null : proxy.getContextAttribute());
        if (attribute == null) {
            return fallback;
        }
        return context == null
                ? null
                : WebApplicationContextUtils.getWebApplicationContext(context, attribute);
    }

    private static Object proxyField(DelegatingFilterProxy proxy, String name) {
        var field = ReflectionUtils.findField(DelegatingFilterProxy.class, name);
        if (field == null) {
            throw new IllegalStateException("无法核对 Spring Servlet Filter 代理注册目标。");
        }
        ReflectionUtils.makeAccessible(field);
        return ReflectionUtils.getField(field, proxy);
    }
}
