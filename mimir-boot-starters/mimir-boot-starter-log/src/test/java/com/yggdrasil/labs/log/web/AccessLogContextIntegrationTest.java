package com.yggdrasil.labs.log.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockAsyncContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

class AccessLogContextIntegrationTest {

    private Logger accessLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void setUp() {
        accessLogger = (Logger) LoggerFactory.getLogger("access.log");
        appender = new ListAppender<>();
        appender.start();
        accessLogger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        accessLogger.detachAppender(appender);
        appender.stop();
    }

    @Test
    void containerManaged500WithoutExceptionKeepsCompletedOutcome() throws Exception {
        AtomicReference<Runnable> deferred = new AtomicReference<>();
        AccessLogContext context =
                new AccessLogContext() {
                    @Override
                    public RunnableScope capture() {
                        return Runnable::run;
                    }

                    @Override
                    public boolean deferUntilCompletion(
                            HttpServletRequest request, Runnable action) {
                        deferred.set(action);
                        return true;
                    }
                };
        AccessLogFilter filter = new AccessLogFilter(3000L, List.of(), context);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/server-error");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request, response, (req, res) -> ((MockHttpServletResponse) res).setStatus(500));
        assertThat(appender.list).isEmpty();
        assertThat(deferred.get()).isNotNull();

        deferred.get().run();
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("Status=[500]")
                .contains("Outcome=[COMPLETED]")
                .contains("ErrorType=[-]");
    }

    @Test
    void containerManagedAsyncTimeoutPreservesTimeoutOutcomeAndErrorType() throws Exception {
        AtomicReference<Runnable> deferred = new AtomicReference<>();
        AccessLogContext context =
                new AccessLogContext() {
                    @Override
                    public RunnableScope capture() {
                        return Runnable::run;
                    }

                    @Override
                    public boolean deferUntilCompletion(
                            HttpServletRequest request, Runnable action) {
                        deferred.set(action);
                        return true;
                    }
                };
        AccessLogFilter filter = new AccessLogFilter(3000L, List.of(), context);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/async-timeout");
        request.setAsyncSupported(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> {
                    req.startAsync(req, res);
                    ((MockHttpServletResponse) res).setStatus(503);
                });

        MockAsyncContext asyncContext = (MockAsyncContext) request.getAsyncContext();
        for (AsyncListener listener : asyncContext.getListeners()) {
            listener.onTimeout(new AsyncEvent(asyncContext));
        }
        assertThat(appender.list).isEmpty();

        deferred.get().run();
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("Status=[503]")
                .contains("Outcome=[TIMEOUT]")
                .contains("ErrorType=[ASYNC_TIMEOUT]");
    }

    @Test
    void containerManagedMultiRoundStartAsyncReusingSameAsyncContextPreservesSecondRoundTimeout()
            throws Exception {
        AtomicReference<Runnable> deferred = new AtomicReference<>();
        AccessLogContext context =
                new AccessLogContext() {
                    @Override
                    public RunnableScope capture() {
                        return Runnable::run;
                    }

                    @Override
                    public boolean deferUntilCompletion(
                            HttpServletRequest request, Runnable action) {
                        deferred.set(action);
                        return true;
                    }
                };
        AccessLogFilter filter = new AccessLogFilter(3000L, List.of(), context);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/multi-async");
        request.setAsyncSupported(true);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> req.startAsync(req, res));

        MockAsyncContext reusedContext = (MockAsyncContext) request.getAsyncContext();
        List<AsyncListener> firstRound = List.copyOf(reusedContext.getListeners());
        assertThat(firstRound).hasSize(1);
        // 模拟 Tomcat 10.1：新一轮 startAsync 先清空同一 AsyncContext 实例的监听器，再回调 onStartAsync。
        reusedContext.getListeners().clear();
        for (AsyncListener listener : firstRound) {
            listener.onStartAsync(new AsyncEvent(reusedContext, request, response));
        }
        assertThat(reusedContext.getListeners()).hasSize(1);

        // 模拟同一轮内重入 doFilter，验证不会对当前活跃周期重复挂载监听器。
        filter.doFilter(
                request, response, (req, res) -> ((MockHttpServletResponse) res).setStatus(504));
        assertThat(reusedContext.getListeners()).hasSize(1);

        for (AsyncListener listener : List.copyOf(reusedContext.getListeners())) {
            listener.onTimeout(new AsyncEvent(reusedContext));
        }
        deferred.get().run();
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("Status=[504]")
                .contains("Outcome=[TIMEOUT]")
                .contains("ErrorType=[ASYNC_TIMEOUT]");
    }

    @Test
    void containerManagedReadsRequestDispatcherErrorException() throws Exception {
        AtomicReference<Runnable> deferred = new AtomicReference<>();
        AccessLogContext context =
                new AccessLogContext() {
                    @Override
                    public RunnableScope capture() {
                        return Runnable::run;
                    }

                    @Override
                    public boolean deferUntilCompletion(
                            HttpServletRequest request, Runnable action) {
                        deferred.set(action);
                        return true;
                    }
                };
        AccessLogFilter filter = new AccessLogFilter(3000L, List.of(), context);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/error-dispatch");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> {
                    req.setAttribute(
                            RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("boom"));
                    ((MockHttpServletResponse) res).setStatus(500);
                });

        deferred.get().run();
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage())
                .contains("Outcome=[ERROR]")
                .contains("ErrorType=[java.lang.IllegalStateException]");
    }

    @Test
    void isolatesFaultyAccessLogContextAndNullCapture() throws Exception {
        AccessLogContext faulty =
                new AccessLogContext() {
                    @Override
                    public RunnableScope capture() {
                        throw new IllegalStateException("capture boom");
                    }

                    @Override
                    public boolean deferUntilCompletion(
                            HttpServletRequest request, Runnable action) {
                        throw new IllegalStateException("defer boom");
                    }
                };
        AccessLogFilter filter = new AccessLogFilter(3000L, List.of(), faulty);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/safe");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request, response, (req, res) -> ((MockHttpServletResponse) res).setStatus(200));
        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.get(0).getFormattedMessage()).contains("Outcome=[COMPLETED]");
    }

    @Test
    void autoConfigurationWiresAccessLogContext() {
        List<String> events = new CopyOnWriteArrayList<>();
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(AccessLogAutoConfiguration.class))
                .withBean(
                        AccessLogContext.class,
                        () ->
                                () ->
                                        action -> {
                                            events.add("wrapped");
                                            action.run();
                                        })
                .run(
                        context -> {
                            var registration =
                                    context.getBean(
                                            "accessLogFilter",
                                            org.springframework.boot.web.servlet
                                                    .FilterRegistrationBean.class);
                            registration
                                    .getFilter()
                                    .doFilter(
                                            new MockHttpServletRequest("GET", "/api/wired"),
                                            new MockHttpServletResponse(),
                                            (req, res) -> {});
                            assertThat(events).containsExactly("wrapped");
                        });
    }
}
