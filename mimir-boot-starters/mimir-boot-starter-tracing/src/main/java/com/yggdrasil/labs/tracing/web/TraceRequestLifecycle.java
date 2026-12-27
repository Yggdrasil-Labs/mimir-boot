package com.yggdrasil.labs.tracing.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.web.filter.ServerHttpObservationFilter;

import com.yggdrasil.labs.tracing.core.TraceMdcScope;
import com.yggdrasil.labs.tracing.core.TraceScope;

import io.micrometer.observation.Observation;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;

/** 请求属性持有唯一观察；异步通知只采集错误，真正结束由容器终态提交。 */
final class TraceRequestLifecycle implements AsyncListener {
    static final String ATTRIBUTE = TraceRequestLifecycle.class.getName();
    private final List<Runnable> completionActions = new ArrayList<>();
    private final String requestId;
    private static final String REQUEST_ID_KEY = "requestId";
    private static final Set<String> STANDARD_HTTP_METHODS =
            Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE");
    // 观察及上下文引用由生命周期锁统一发布、访问和释放。
    private Observation observation;
    private ServerRequestObservationContext observationContext;
    private Context traceContext;
    private boolean completed;
    private String requestPathPattern;
    private boolean errorDispatched;
    private AsyncContext activeAsyncContext;

    TraceRequestLifecycle(
            Observation observation, ServerRequestObservationContext context, String requestId) {
        this.observation = observation;
        this.observationContext = context;
        this.requestId = requestId;
    }

    synchronized Observation observation() {
        return observation;
    }

    String requestId() {
        return requestId;
    }

    synchronized Context traceContext() {
        return traceContext;
    }

    synchronized void traceContext(Context context) {
        if (!completed) {
            traceContext = context;
        }
    }

    synchronized void enterErrorDispatch() {
        if (!errorDispatched) {
            captureRoute();
            errorDispatched = true;
        }
    }

    synchronized boolean isErrorDispatched() {
        return errorDispatched;
    }

    synchronized void captureRoute() {
        if (errorDispatched) {
            return;
        }
        var context = observationContext;
        if (context == null) {
            return;
        }
        String pattern = context.getPathPattern();
        if (pattern != null) {
            requestPathPattern = pattern;
        }
    }

    synchronized void restoreRoute() {
        var context = observationContext;
        if (context != null) {
            context.setPathPattern(requestPathPattern);
        }
    }

    synchronized boolean onCompletion(Runnable action) {
        if (completed) {
            return false;
        }
        completionActions.add(action);
        return true;
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按 Servlet AsyncContext 实例跟踪当前活跃异步周期。
    synchronized void registerAsync(HttpServletRequest request) {
        if (completed) {
            return;
        }
        AsyncContext asyncContext = request.getAsyncContext();
        if (asyncContext != null && activeAsyncContext != asyncContext) {
            asyncContext.addListener(this);
            activeAsyncContext = asyncContext;
        }
    }

    synchronized void error(Throwable failure) {
        recordError(observationContext, failure);
    }

    private static void recordError(ServerRequestObservationContext context, Throwable failure) {
        if (failure != null && context != null) {
            context.setError(
                    failure instanceof jakarta.servlet.ServletException
                                    && failure.getCause() != null
                            ? failure.getCause()
                            : failure);
        }
    }

    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域由 try-with-resources 释放。
    void finish(HttpServletRequest request, HttpServletResponse response) {
        Completion completion = prepareCompletion();
        if (completion == null) {
            return;
        }
        try (TraceMdcScope requestScope = TraceMdcScope.put(REQUEST_ID_KEY, requestId);
                TraceScope ignored =
                        completion.traceContext() == null
                                ? null
                                : new TraceScope(completion.traceContext())) {
            var context = completion.observationContext();
            Object failure = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
            if (failure instanceof Throwable throwable) {
                recordError(context, throwable);
            }
            context.setResponse(response);
            // ERROR 页的映射不能覆盖业务请求的低基数路由。
            context.setPathPattern(completion.pathPattern());
            RuntimeException primaryFailure = runCompletionActions(completion.actions());
            Observation observation = completion.observation();
            if (!observation.isNoop()) {
                try {
                    recordHttpResult(request, response, completion);
                } catch (RuntimeException error) {
                    primaryFailure = collectFailure(primaryFailure, error);
                }
                if (context.getError() != null) {
                    try {
                        observation.error(context.getError());
                    } catch (RuntimeException error) {
                        primaryFailure = collectFailure(primaryFailure, error);
                    }
                }
                try {
                    observation.stop();
                } catch (RuntimeException error) {
                    primaryFailure = collectFailure(primaryFailure, error);
                }
            }
            if (primaryFailure != null) {
                throw primaryFailure;
            }
        } finally {
            request.removeAttribute(ATTRIBUTE);
            request.removeAttribute(
                    ServerHttpObservationFilter.CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE);
        }
    }

    private synchronized Completion prepareCompletion() {
        if (completed) {
            return null;
        }
        completed = true;
        Completion completion =
                new Completion(
                        observation,
                        observationContext,
                        traceContext,
                        requestPathPattern,
                        List.copyOf(completionActions));
        completionActions.clear();
        // 锁内将观察及上下文移交给唯一终态线程，迟到的通知不再访问这些可变对象。
        observation = null;
        observationContext = null;
        traceContext = null;
        activeAsyncContext = null;
        return completion;
    }

    private record Completion(
            Observation observation,
            ServerRequestObservationContext observationContext,
            Context traceContext,
            String pathPattern,
            List<Runnable> actions) {}

    private static RuntimeException runCompletionActions(List<Runnable> actions) {
        RuntimeException callbackFailure = null;
        for (Runnable action : actions) {
            try {
                action.run();
            } catch (RuntimeException error) {
                callbackFailure = collectFailure(callbackFailure, error);
            }
        }
        return callbackFailure;
    }

    // 按异常对象身份排除自抑制。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private static RuntimeException collectFailure(
            RuntimeException primary, RuntimeException additional) {
        if (primary == null) {
            return additional;
        }
        if (primary != additional) {
            primary.addSuppressed(additional);
        }
        return primary;
    }

    private static void recordHttpResult(
            HttpServletRequest request, HttpServletResponse response, Completion completion) {
        if (completion.traceContext() == null) {
            return;
        }
        Span span = Span.fromContext(completion.traceContext());
        String method = request.getMethod();
        if (method != null && STANDARD_HTTP_METHODS.contains(method)) {
            span.setAttribute("http.method", method);
        }
        span.setAttribute("http.status_code", response.getStatus());
        String pathPattern = completion.observationContext().getPathPattern();
        if (pathPattern != null && !pathPattern.isBlank()) {
            span.setAttribute("http.route", pathPattern);
        }
        if (response.getStatus() >= 500) {
            span.setStatus(StatusCode.ERROR);
        }
    }

    @Override
    public void onComplete(AsyncEvent event) {
        /* ERROR 页可能尚未派发，等待容器终态；仅释放本轮周期引用以支持后续 ERROR 页独立开启新异步。 */
        synchronized (this) {
            activeAsyncContext = null;
        }
    }

    @Override
    public void onTimeout(AsyncEvent event) {
        /* 仅以最终 HTTP 状态和可见异常判定结果。 */
    }

    @Override
    public void onError(AsyncEvent event) {
        error(event.getThrowable());
    }

    @Override
    public void onStartAsync(AsyncEvent event) {
        AsyncContext restarted = event.getAsyncContext();
        if (restarted != null) {
            synchronized (this) {
                if (!completed) {
                    restarted.addListener(this);
                    activeAsyncContext = restarted;
                }
            }
        }
    }
}
