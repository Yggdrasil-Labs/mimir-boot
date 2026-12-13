package com.yggdrasil.labs.tracing.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.web.servlet.DelegatingFilterProxyRegistrationBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.mock.web.MockFilterConfig;
import org.springframework.web.filter.DelegatingFilterProxy;
import org.springframework.web.filter.ServerHttpObservationFilter;

import com.yggdrasil.labs.tracing.tracing.TracingPipeline;
import com.yggdrasil.labs.web.tracing.WebTraceIdentity;

import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.OpenTelemetry;

class TracingWebConfigurationTest {
    private final WebApplicationContextRunner runner =
            new WebApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(TracingWebAutoConfiguration.class))
                    .withBean(
                            TracingPipeline.class,
                            () ->
                                    new TracingPipeline(
                                            OpenTelemetry.noop().getTracer("test"),
                                            ObservationRegistry.create()));

    @ParameterizedTest
    @ValueSource(strings = {"http.server.requests", "http.server", "http", "all"})
    void rejectsActuallyDisabledObservationName(String disabledName) {
        runner.withPropertyValues("management.observations.enable." + disabledName + "=false")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining(
                                                "management.observations.enable." + disabledName)
                                        .hasStackTraceContaining("http.server.requests"));
    }

    @Test
    void moreSpecificEnableOverridesDisabledParent() {
        runner.withPropertyValues(
                        "management.observations.enable.http=false",
                        "management.observations.enable.http.server.requests=true")
                .run(
                        context ->
                                assertThat(context)
                                        .hasNotFailed()
                                        .hasSingleBean(WebTraceIdentity.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http.server.requests", "http.server", "http", "all"})
    void bracketMapKeysDisableObservation(String disabledName) {
        runner.withPropertyValues("management.observations.enable[" + disabledName + "]=false")
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining(disabledName)
                                        .hasStackTraceContaining("http.server.requests"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "on", "yes", "1"})
    void bootBooleanValuesEnableMoreSpecificObservation(String enabled) {
        runner.withPropertyValues(
                        "management.observations.enable.all=false",
                        "management.observations.enable[http.server.requests]=" + enabled)
                .run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsApplicationObservationFilter(boolean registrationBean) {
        var application =
                registrationBean
                        ? runner.withBean(
                                "applicationObservationFilter",
                                FilterRegistrationBean.class,
                                () -> new FilterRegistrationBean<>(applicationFilter()))
                        : runner.withBean(
                                "applicationObservationFilter",
                                ServerHttpObservationFilter.class,
                                TracingWebConfigurationTest::applicationFilter);
        application.run(
                context ->
                        assertThat(context.getStartupFailure())
                                .hasStackTraceContaining("applicationObservationFilter")
                                .hasStackTraceContaining("ServerHttpObservationFilter")
                                .hasStackTraceContaining("mimir.boot.web.enabled"));
    }

    @Test
    void disabledFilterRegistrationDoesNotConflict() {
        runner.withBean(
                        "disabledObservationFilter",
                        FilterRegistrationBean.class,
                        () -> {
                            var registration = new FilterRegistrationBean<>(applicationFilter());
                            registration.setEnabled(false);
                            return registration;
                        })
                .run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ordinaryProxyRegistrationChecksItsDelegateOnlyWhenEnabled(boolean enabled) {
        var proxy = new DelegatingFilterProxy(new DelegatingFilterProxy(applicationFilter()));
        var registration = new FilterRegistrationBean<>(proxy);
        registration.setEnabled(enabled);
        runner.withBean("wrappedObservation", FilterRegistrationBean.class, () -> registration)
                .run(
                        context -> {
                            if (enabled) {
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("wrappedObservation");
                            } else {
                                assertThat(context).hasNotFailed();
                            }
                        });
    }

    @Test
    void enabledNamedProxyConflictsEvenWhenTargetRegistrationIsDisabled() {
        var target = applicationFilter();
        var disabled = new FilterRegistrationBean<>(target);
        disabled.setEnabled(false);
        runner.withBean("target", ServerHttpObservationFilter.class, () -> target)
                .withBean("disabled", FilterRegistrationBean.class, () -> disabled)
                .withBean(
                        "wrappedObservation",
                        FilterRegistrationBean.class,
                        () -> new FilterRegistrationBean<>(new DelegatingFilterProxy("target")))
                .run(
                        context ->
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("wrappedObservation"));
    }

    @Test
    void unrelatedProxyDoesNotConflict() {
        runner.withBean(
                        "ordinaryProxy",
                        DelegatingFilterProxy.class,
                        () ->
                                new DelegatingFilterProxy(
                                        (request, response, chain) ->
                                                chain.doFilter(request, response)))
                .run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void directFilterCoveredByDisabledRegistrationDoesNotConflict() {
        var filter = applicationFilter();
        runner.withBean(
                        "applicationObservationFilter",
                        ServerHttpObservationFilter.class,
                        () -> filter)
                .withBean(
                        "disabledObservationFilter",
                        FilterRegistrationBean.class,
                        () -> {
                            var registration = new FilterRegistrationBean<>(filter);
                            registration.setEnabled(false);
                            return registration;
                        })
                .run(context -> assertThat(context).hasNotFailed());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void proxyRegistrationUsesBootTargetDeduplication(boolean enabled) {
        runner.withBean(
                        "applicationObservationFilter",
                        ServerHttpObservationFilter.class,
                        TracingWebConfigurationTest::applicationFilter)
                .withBean(
                        "applicationObservationProxy",
                        DelegatingFilterProxyRegistrationBean.class,
                        () -> {
                            var registration =
                                    new DelegatingFilterProxyRegistrationBean(
                                            "applicationObservationFilter");
                            registration.setEnabled(enabled);
                            return registration;
                        })
                .run(
                        context -> {
                            if (enabled) {
                                assertThat(context.getStartupFailure())
                                        .hasStackTraceContaining("applicationObservationProxy");
                            } else {
                                assertThat(context).hasNotFailed();
                            }
                        });
    }

    private static ServerHttpObservationFilter applicationFilter() {
        return new ServerHttpObservationFilter(ObservationRegistry.create());
    }

    @Test
    void disabledWebInstallsNoEntryOrIdentity() {
        runner.withPropertyValues("mimir.boot.web.enabled=false")
                .withBean(
                        ServerHttpObservationFilter.class,
                        TracingWebConfigurationTest::applicationFilter)
                .run(
                        context ->
                                assertThat(context)
                                        .doesNotHaveBean(WebTraceIdentity.class)
                                        .doesNotHaveBean("mimirWebObservationFilter")
                                        .doesNotHaveBean(ServletTraceCompletion.class));
    }

    @Test
    void servletContextWithoutInstalledValveIsRejectedAtFilterInitialization() {
        runner.run(
                context -> {
                    var registration =
                            (FilterRegistrationBean<?>)
                                    context.getBean("mimirWebObservationFilter");
                    assertThatThrownBy(
                                    () ->
                                            registration
                                                    .getFilter()
                                                    .init(
                                                            new MockFilterConfig(
                                                                    context.getServletContext())))
                            .hasMessageContaining("deployment=external-WAR-or-unsupported")
                            .hasMessageContaining("mimir.boot.tracing.enabled=true")
                            .hasMessageContaining("mimir.boot.web.enabled=true")
                            .hasMessageContaining("嵌入式 Tomcat");
                });
    }

    @Test
    void customWebTraceIdentityBeanBacksOffDefaultBean() {
        WebTraceIdentity custom = java.util.Optional::empty;
        runner.withBean("customWebTraceIdentity", WebTraceIdentity.class, () -> custom)
                .run(
                        context -> {
                            assertThat(context).hasSingleBean(WebTraceIdentity.class);
                            assertThat(context.getBean(WebTraceIdentity.class)).isSameAs(custom);
                        });
    }
}
