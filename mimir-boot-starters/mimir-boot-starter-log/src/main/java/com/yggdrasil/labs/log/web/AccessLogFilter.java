package com.yggdrasil.labs.log.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.event.Level;
import org.slf4j.spi.LoggingEventBuilder;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.ClassUtils;
import org.springframework.util.PathMatcher;

import com.yggdrasil.labs.common.util.IpUtils;
import com.yggdrasil.labs.common.util.LogSanitizer;
import com.yggdrasil.labs.log.json.LogJsonKeys;

/**
 * 访问日志过滤器
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>记录每个请求的详细信息：IP、URI、耗时、状态码
 *   <li>根据耗时判断是否为慢接口，慢接口输出 WARN 级别日志
 *   <li>慢接口阈值可配置
 *   <li>记录容器提供的直连对端 IP
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
public class AccessLogFilter implements Filter {

    private static final Logger ACCESS_LOG = LoggerFactory.getLogger("access.log");
    private static final Logger LOGGER = LoggerFactory.getLogger(AccessLogFilter.class);
    private static final boolean LOGBACK_AVAILABLE =
            ClassUtils.isPresent(
                    "ch.qos.logback.classic.Logger", AccessLogFilter.class.getClassLoader());
    private static final String SLOW_ENDPOINT_SUFFIX = " [慢接口]";
    private static final String LIFECYCLE_ATTRIBUTE =
            AccessLogFilter.class.getName() + ".lifecycle";
    private static final String COMPLETED = "COMPLETED";
    private static final String ERROR = "ERROR";
    private static final String REGISTRATION_ERROR = "REGISTRATION_ERROR";
    private static final String ASYNC_ALREADY_COMPLETED = "ASYNC_ALREADY_COMPLETED";
    private final AccessLogContext context;
    private final long slowThresholdMs;
    private final List<String> excludePaths;
    private final PathMatcher pathMatcher;

    public AccessLogFilter(long slowThresholdMs, List<String> excludePaths) {
        this(slowThresholdMs, excludePaths, null);
    }

    public AccessLogFilter(
            long slowThresholdMs, List<String> excludePaths, AccessLogContext context) {
        this.context = context;
        this.slowThresholdMs = slowThresholdMs;
        this.excludePaths = excludePaths != null ? excludePaths : List.of();
        this.pathMatcher = new AntPathMatcher();
    }

    @SuppressWarnings("java:S1181") // 必须记录同步 Error 后原样重抛，保持 Servlet 处理链契约。
    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest httpRequest = (HttpServletRequest) request;
        HttpServletResponse httpResponse = (HttpServletResponse) response;

        RequestLifecycle lifecycle = lifecycleFor(httpRequest, httpResponse);
        boolean async = false;
        Throwable failure = null;
        try {
            chain.doFilter(request, httpResponse);
            async = httpRequest.isAsyncStarted();
            if (async) {
                if (lifecycle.containerManaged) {
                    lifecycle.registerDeferredAsyncObserver(httpRequest);
                } else {
                    lifecycle.registerCurrentContext(httpRequest);
                }
            }
        } catch (IOException | ServletException | RuntimeException | Error e) {
            failure = e;
            lifecycle.failure.set(new TerminalState(ERROR, e.getClass().getName()));
            throw e;
        } finally {
            if (!async && !lifecycle.containerManaged) {
                lifecycle.terminate(
                        httpResponse,
                        -1,
                        failure == null ? COMPLETED : ERROR,
                        failure == null ? "-" : failure.getClass().getName());
            }
        }
    }

    private RequestLifecycle lifecycleFor(
            HttpServletRequest request, HttpServletResponse response) {
        Object existing = request.getAttribute(LIFECYCLE_ATTRIBUTE);
        if (existing instanceof RequestLifecycle lifecycle) {
            return lifecycle;
        }
        RequestLifecycle lifecycle = new RequestLifecycle(request, response);
        request.setAttribute(LIFECYCLE_ATTRIBUTE, lifecycle);
        lifecycle.bindContainerCompletion();
        return lifecycle;
    }

    private final class RequestLifecycle {
        private final HttpServletRequest request;
        private final HttpServletResponse response;
        private final AccessLogContext.RunnableScope logScope;
        private final Object deferredAsyncLock = new Object();
        private AsyncContext activeDeferredContext;
        private volatile boolean containerManaged;
        private final AtomicReference<TerminalState> failure = new AtomicReference<>();
        private final AtomicReference<TerminalState> deferredTerminal = new AtomicReference<>();
        private final long startNanos = System.nanoTime();
        private final AtomicReference<LifecycleState> state =
                new AtomicReference<>(LifecycleState.initial());

        private AsyncListener listenerFor(int registrationGeneration) {
            return new AsyncListener() {
                @Override
                public void onComplete(AsyncEvent event) {
                    TerminalState terminal = resolveDeferredTerminalState();
                    safeTerminate(
                            event,
                            registrationGeneration,
                            terminal.outcome(),
                            terminal.errorType());
                }

                @Override
                public void onTimeout(AsyncEvent event) {
                    recordAsyncTerminal(
                            registrationGeneration, new TerminalState("TIMEOUT", "ASYNC_TIMEOUT"));
                }

                @Override
                public void onError(AsyncEvent event) {
                    Throwable failure = event.getThrowable();
                    recordAsyncTerminal(
                            registrationGeneration,
                            new TerminalState(
                                    ERROR,
                                    failure == null
                                            ? "ASYNC_ERROR_WITHOUT_THROWABLE"
                                            : failure.getClass().getName()));
                }

                @Override
                public void onStartAsync(AsyncEvent event) {
                    try {
                        registerRestartedContext(event, registrationGeneration);
                    } catch (RuntimeException e) {
                        safeTerminate(
                                event,
                                registrationGeneration,
                                REGISTRATION_ERROR,
                                e.getClass().getName());
                    }
                }
            };
        }

        private RequestLifecycle(HttpServletRequest request, HttpServletResponse response) {
            this.request = request;
            this.response = response;
            this.logScope = captureLogScope();
        }

        private AccessLogContext.RunnableScope captureLogScope() {
            if (context == null) {
                return Runnable::run;
            }
            try {
                AccessLogContext.RunnableScope captured = context.capture();
                return captured != null ? captured : Runnable::run;
            } catch (RuntimeException e) {
                LOGGER.debug("Failed to capture access log context", e);
                return Runnable::run;
            }
        }

        private void bindContainerCompletion() {
            if (context == null) {
                return;
            }
            try {
                this.containerManaged =
                        context.deferUntilCompletion(
                                request,
                                () -> {
                                    TerminalState terminal = resolveDeferredTerminalState();
                                    safeTerminate(
                                            response,
                                            -1,
                                            terminal.outcome(),
                                            terminal.errorType(),
                                            true);
                                });
            } catch (RuntimeException e) {
                LOGGER.debug("Failed to defer access log completion", e);
                this.containerManaged = false;
            }
        }

        private void recordAsyncTerminal(int registrationGeneration, TerminalState terminal) {
            LifecycleState current = state.get();
            if (current.phase() == Phase.TERMINAL
                    || (registrationGeneration >= 0
                            && current.generation() != registrationGeneration)) {
                return;
            }
            deferredTerminal.compareAndSet(null, terminal);
        }

        private TerminalState resolveDeferredTerminalState() {
            TerminalState recordedFailure = failure.get();
            if (recordedFailure != null) {
                return recordedFailure;
            }
            TerminalState observedTerminal = deferredTerminal.get();
            if (observedTerminal != null) {
                return observedTerminal;
            }
            Object errorException = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
            if (errorException instanceof Throwable throwable) {
                return new TerminalState(ERROR, throwable.getClass().getName());
            }
            return new TerminalState(COMPLETED, "-");
        }

        @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按 Servlet AsyncContext 实例跟踪当前活跃周期。
        private void registerDeferredAsyncObserver(HttpServletRequest httpRequest) {
            try {
                AsyncContext asyncContext = httpRequest.getAsyncContext();
                if (asyncContext == null || state.get().phase() == Phase.TERMINAL) {
                    return;
                }
                synchronized (deferredAsyncLock) {
                    if (activeDeferredContext == asyncContext) {
                        return;
                    }
                    activeDeferredContext = asyncContext;
                    asyncContext.addListener(deferredAsyncObserver());
                }
            } catch (RuntimeException e) {
                LOGGER.debug("Failed to register deferred async observer", e);
            }
        }

        private AsyncListener deferredAsyncObserver() {
            return new AsyncListener() {
                @Override
                public void onComplete(AsyncEvent event) {
                    // 容器终态回调负责最终输出；仅释放当前周期引用，允许后续 ERROR 页开启独立新异步周期。
                    synchronized (deferredAsyncLock) {
                        activeDeferredContext = null;
                    }
                }

                @Override
                public void onTimeout(AsyncEvent event) {
                    deferredTerminal.set(new TerminalState("TIMEOUT", "ASYNC_TIMEOUT"));
                }

                @Override
                public void onError(AsyncEvent event) {
                    Throwable throwable = event.getThrowable();
                    deferredTerminal.set(
                            new TerminalState(
                                    ERROR,
                                    throwable == null
                                            ? "ASYNC_ERROR_WITHOUT_THROWABLE"
                                            : throwable.getClass().getName()));
                }

                @Override
                public void onStartAsync(AsyncEvent event) {
                    // Tomcat 在触发 onStartAsync 前已清空旧监听器且复用同一 AsyncContext 实例，须重新挂载。
                    AsyncContext restarted = event.getAsyncContext();
                    if (restarted != null && state.get().phase() != Phase.TERMINAL) {
                        try {
                            synchronized (deferredAsyncLock) {
                                activeDeferredContext = restarted;
                                restarted.addListener(this);
                            }
                        } catch (RuntimeException e) {
                            LOGGER.debug("Failed to re-register deferred async observer", e);
                        }
                    }
                }
            };
        }

        private void registerCurrentContext(HttpServletRequest request) {
            try {
                registerInitialContext(request.getAsyncContext());
            } catch (IllegalStateException e) {
                safeTerminate(REGISTRATION_ERROR, ASYNC_ALREADY_COMPLETED);
            }
        }

        private void registerInitialContext(AsyncContext context) {
            if (context == null) {
                safeTerminate(REGISTRATION_ERROR, ASYNC_ALREADY_COMPLETED);
                return;
            }
            while (true) {
                LifecycleState current = state.get();
                if (current.phase() == Phase.TERMINAL || current.contains(context)) {
                    return;
                }
                LifecycleState claimed = current.claim(context);
                if (state.compareAndSet(current, claimed)) {
                    try {
                        context.addListener(listenerFor(claimed.generation()));
                    } catch (RuntimeException e) {
                        safeTerminate(
                                response,
                                claimed.generation(),
                                REGISTRATION_ERROR,
                                e.getClass().getName());
                    }
                    return;
                }
            }
        }

        private void registerRestartedContext(AsyncEvent event, int previousGeneration) {
            AsyncContext context = event.getAsyncContext();
            HttpServletResponse terminalResponse = resolveResponse(event);
            if (context == null) {
                safeTerminate(
                        terminalResponse,
                        previousGeneration,
                        REGISTRATION_ERROR,
                        ASYNC_ALREADY_COMPLETED);
                return;
            }
            while (true) {
                LifecycleState current = state.get();
                if (current.phase() == Phase.TERMINAL
                        || current.generation() != previousGeneration) {
                    return;
                }
                LifecycleState claimed = current.claim(context);
                if (state.compareAndSet(current, claimed)) {
                    try {
                        context.addListener(listenerFor(claimed.generation()));
                    } catch (RuntimeException e) {
                        safeTerminate(
                                terminalResponse,
                                claimed.generation(),
                                REGISTRATION_ERROR,
                                e.getClass().getName());
                    }
                    return;
                }
            }
        }

        private void safeTerminate(
                AsyncEvent event, int registrationGeneration, String outcome, String errorType) {
            safeTerminate(resolveResponse(event), registrationGeneration, outcome, errorType);
        }

        private void safeTerminate(String outcome, String errorType) {
            safeTerminate(response, -1, outcome, errorType);
        }

        private void safeTerminate(
                HttpServletResponse terminalResponse,
                int registrationGeneration,
                String outcome,
                String errorType) {
            safeTerminate(terminalResponse, registrationGeneration, outcome, errorType, false);
        }

        private void safeTerminate(
                HttpServletResponse terminalResponse,
                int registrationGeneration,
                String outcome,
                String errorType,
                boolean removeAttribute) {
            try {
                terminate(
                        terminalResponse,
                        registrationGeneration,
                        outcome,
                        errorType,
                        removeAttribute);
            } catch (RuntimeException e) {
                LOGGER.warn("Failed to finalize access log lifecycle", e);
            }
        }

        private HttpServletResponse resolveResponse(AsyncEvent event) {
            try {
                ServletResponse asyncResponse = event.getAsyncContext().getResponse();
                if (asyncResponse instanceof HttpServletResponse httpServletResponse) {
                    return httpServletResponse;
                }
            } catch (RuntimeException e) {
                LOGGER.debug("Failed to resolve async response", e);
            }
            return response;
        }

        /** 记录访问日志。 */
        private void logAccess(
                HttpServletRequest request,
                HttpServletResponse response,
                long durationMs,
                String outcome,
                String errorType) {
            try {
                String ip = sanitize(getClientIp(request));
                String method = sanitize(request.getMethod());
                String uri = sanitize(request.getRequestURI());
                int statusCode = response.getStatus();
                String userAgent = sanitize(request.getHeader("User-Agent"));

                // 查询参数可能包含令牌、口令等敏感信息，只记录请求路径。
                logAccessByStatus(
                        new AccessLogEntry(
                                ip,
                                method,
                                uri,
                                statusCode,
                                durationMs,
                                userAgent != null ? userAgent : "Unknown",
                                new TerminalState(outcome, errorType)));
            } catch (Exception e) {
                ACCESS_LOG.error("Failed to log access", e);
            }
        }

        /** 根据 HTTP 状态码和耗时决定日志级别。 */
        private void logAccessByStatus(AccessLogEntry entry) {
            boolean isSlow = entry.durationMs() > slowThresholdMs;

            // 使用参数化日志，防止日志注入攻击
            String message =
                    "IP=[{}], Method=[{}], URI=[{}], Status=[{}], Outcome=[{}], ErrorType=[{}], "
                            + "Duration=[{}ms], UserAgent=[{}]";
            Object[] args =
                    new Object[] {
                        entry.ip(),
                        entry.method(),
                        entry.uri(),
                        entry.statusCode(),
                        entry.terminal().outcome(),
                        entry.terminal().errorType(),
                        entry.durationMs(),
                        entry.userAgent()
                    };

            Level level =
                    entry.statusCode() >= 500
                            ? Level.ERROR
                            : entry.statusCode() >= 400 || isSlow ? Level.WARN : Level.INFO;
            // 5xx 沿用原消息；其他慢请求保留既有后缀。
            String template =
                    isSlow && entry.statusCode() < 500 ? message + SLOW_ENDPOINT_SUFFIX : message;
            // Logback 的流式入口不执行完整消息过滤，先保留旧 API 的 TurboFilter 判定。
            LoggingEventBuilder builder =
                    (LOGBACK_AVAILABLE
                                    ? LogbackAccessLogSupport.makeBuilder(
                                            ACCESS_LOG, level, template, args)
                                    : ACCESS_LOG.atLevel(level))
                            .setMessage(template);
            for (Object argument : args) {
                builder.addArgument(argument);
            }
            builder.addKeyValue(LogJsonKeys.METHOD, entry.method())
                    .addKeyValue(LogJsonKeys.PATH, entry.uri())
                    .addKeyValue(LogJsonKeys.STATUS_CODE, entry.statusCode())
                    .addKeyValue(LogJsonKeys.DURATION_MS, entry.durationMs())
                    .addKeyValue(LogJsonKeys.CLIENT_IP, entry.ip())
                    .addKeyValue(LogJsonKeys.USER_AGENT, entry.userAgent())
                    .addKeyValue(LogJsonKeys.OUTCOME, entry.terminal().outcome())
                    .addKeyValue(LogJsonKeys.SLOW, isSlow);
            String errorType = entry.terminal().errorType();
            if (errorType != null && !"-".equals(errorType)) {
                builder.addKeyValue(LogJsonKeys.ERROR_TYPE, errorType);
            }
            builder.log();
        }

        private void terminate(
                HttpServletResponse terminalResponse,
                int registrationGeneration,
                String outcome,
                String errorType) {
            terminate(
                    terminalResponse, registrationGeneration, outcome, errorType, containerManaged);
        }

        private void terminate(
                HttpServletResponse terminalResponse,
                int registrationGeneration,
                String outcome,
                String errorType,
                boolean removeAttribute) {
            while (true) {
                LifecycleState current = state.get();
                if (current.phase() == Phase.TERMINAL
                        || (registrationGeneration >= 0
                                && current.generation() != registrationGeneration)) {
                    return;
                }
                if (state.compareAndSet(current, current.terminal())) {
                    long duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                    try {
                        if (shouldLogAccess(request)) {
                            logScope.run(
                                    () ->
                                            logAccess(
                                                    request,
                                                    terminalResponse,
                                                    duration,
                                                    outcome,
                                                    errorType));
                        }
                    } finally {
                        if (removeAttribute || containerManaged) {
                            request.removeAttribute(LIFECYCLE_ATTRIBUTE);
                        }
                    }
                    return;
                }
            }
        }
    }

    private enum Phase {
        NEW,
        REGISTERED,
        TERMINAL
    }

    private record LifecycleState(Phase phase, int generation, List<AsyncContext> claimedContexts) {
        private static LifecycleState initial() {
            return new LifecycleState(Phase.NEW, 0, List.of());
        }

        // Servlet 异步周期按 AsyncContext 实例去重，不合并内容相等的独立周期。
        @SuppressWarnings("PMD.CompareObjectsWithEquals")
        private boolean contains(AsyncContext candidate) {
            return claimedContexts.stream().anyMatch(existing -> existing == candidate);
        }

        private LifecycleState claim(AsyncContext context) {
            List<AsyncContext> claimed =
                    contains(context) ? claimedContexts : new ArrayList<>(claimedContexts);
            if (!contains(context)) {
                claimed.add(context);
            }
            return new LifecycleState(Phase.REGISTERED, generation + 1, List.copyOf(claimed));
        }

        private LifecycleState terminal() {
            return new LifecycleState(Phase.TERMINAL, generation, claimedContexts);
        }
    }

    private record TerminalState(String outcome, String errorType) {}

    private record AccessLogEntry(
            String ip,
            String method,
            String uri,
            int statusCode,
            long durationMs,
            String userAgent,
            TerminalState terminal) {}

    /**
     * 判断是否应该记录访问日志 如果请求路径匹配排除列表中的任何模式，则不记录
     *
     * @param request HTTP 请求
     * @return true 如果应该记录日志，false 如果应该排除
     */
    private boolean shouldLogAccess(HttpServletRequest request) {
        if (excludePaths.isEmpty()) {
            return true;
        }

        String requestPath = request.getRequestURI();
        String contextPath = request.getContextPath();

        // 移除 context path（如果有）
        if (contextPath != null && !contextPath.isEmpty() && requestPath.startsWith(contextPath)) {
            requestPath = requestPath.substring(contextPath.length());
        }

        // 检查是否匹配任何排除模式
        for (String pattern : excludePaths) {
            if (pathMatcher.match(pattern, requestPath)) {
                return false;
            }
        }

        return true;
    }

    /**
     * 获取容器提供的直连对端 IP。
     *
     * <p>转发头仅应由已建立可信边界的容器改写为 remoteAddr 后使用。
     *
     * @param request HTTP 请求
     * @return 客户端真实 IP
     */
    private String getClientIp(HttpServletRequest request) {
        return IpUtils.resolveClientIp(request::getRemoteAddr);
    }

    /**
     * 清理用户输入，防止日志注入攻击
     *
     * <p>移除换行符、回车符、制表符等控制字符，防止恶意用户通过构造特殊字符来伪造日志条目
     *
     * @param input 原始输入
     * @return 清理后的字符串，如果输入为 null 则返回 null
     */
    private String sanitize(String input) {
        return LogSanitizer.escapeControls(input);
    }
}
