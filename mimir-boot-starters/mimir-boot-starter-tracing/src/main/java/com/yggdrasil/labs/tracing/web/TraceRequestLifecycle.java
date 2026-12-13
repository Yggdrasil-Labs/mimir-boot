package com.yggdrasil.labs.tracing.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.MDC;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.web.filter.ServerHttpObservationFilter;

import com.yggdrasil.labs.tracing.tracing.TraceScope;

import io.micrometer.observation.Observation;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;

/** 请求属性持有唯一观察；异步通知只采集错误，真正结束由容器终态提交。 */
final class TraceRequestLifecycle implements AsyncListener {
    static final String ATTRIBUTE = TraceRequestLifecycle.class.getName();
    private final AtomicBoolean completed = new AtomicBoolean();
    private final List<Runnable> completionActions = new ArrayList<>();
    private final String requestId;
    private static final String REQUEST_ID_KEY = "requestId";
    private static final Set<String> STANDARD_HTTP_METHODS =
            Set.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "TRACE");
    private volatile Observation observation;
    private volatile ServerRequestObservationContext observationContext;
    private volatile Context traceContext;
    private volatile String requestPathPattern;
    private volatile boolean errorDispatched;
    private AsyncContext activeAsyncContext;

    TraceRequestLifecycle(
            Observation observation, ServerRequestObservationContext context, String requestId) {
        this.observation = observation;
        this.observationContext = context;
        this.requestId = requestId;
    }

    Observation observation() {
        return observation;
    }

    String requestId() {
        return requestId;
    }

    Context traceContext() {
        return traceContext;
    }

    void traceContext(Context context) {
        traceContext = context;
    }

    void enterErrorDispatch() {
        if (!errorDispatched) {
            captureRoute();
            errorDispatched = true;
        }
    }

    boolean isErrorDispatched() {
        return errorDispatched;
    }

    void captureRoute() {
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

    void restoreRoute() {
        var context = observationContext;
        if (context != null) {
            context.setPathPattern(requestPathPattern);
        }
    }

    synchronized boolean onCompletion(Runnable action) {
        if (completed.get()) {
            return false;
        }
        completionActions.add(action);
        return true;
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按 Servlet AsyncContext 实例跟踪当前活跃异步周期。
    synchronized void registerAsync(HttpServletRequest request) {
        AsyncContext asyncContext = request.getAsyncContext();
        if (asyncContext != null && activeAsyncContext != asyncContext) {
            asyncContext.addListener(this);
            activeAsyncContext = asyncContext;
        }
    }

    void error(Throwable failure) {
        var context = observationContext;
        if (failure != null && context != null) {
            context.setError(
                    failure instanceof jakarta.servlet.ServletException
                                    && failure.getCause() != null
                            ? failure.getCause()
                            : failure);
        }
    }

    void finish(HttpServletRequest request, HttpServletResponse response) {
        List<Runnable> actions;
        synchronized (this) {
            if (!completed.compareAndSet(false, true)) {
                return;
            }
            actions = List.copyOf(completionActions);
            completionActions.clear();
        }
        String previousRequestId = MDC.get(REQUEST_ID_KEY);
        try (TraceScope ignored = traceContext == null ? null : new TraceScope(traceContext)) {
            MDC.put(REQUEST_ID_KEY, requestId);
            Object failure = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
            if (failure instanceof Throwable throwable) {
                error(throwable);
            }
            observationContext.setResponse(response);
            // ERROR 页的映射不能覆盖业务请求的低基数路由。
            restoreRoute();
            RuntimeException callbackFailure = runCompletionActions(actions);
            if (!observation.isNoop()) {
                recordHttpResult(request, response);
                if (observationContext.getError() != null) {
                    observation.error(observationContext.getError());
                }
                observation.stop();
            }
            if (callbackFailure != null) {
                throw callbackFailure;
            }
        } finally {
            if (previousRequestId == null) {
                MDC.remove(REQUEST_ID_KEY);
            } else {
                MDC.put(REQUEST_ID_KEY, previousRequestId);
            }
            observation = null;
            observationContext = null;
            traceContext = null;
            request.removeAttribute(ATTRIBUTE);
            request.removeAttribute(
                    ServerHttpObservationFilter.CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE);
        }
    }

    private static RuntimeException runCompletionActions(List<Runnable> actions) {
        RuntimeException callbackFailure = null;
        for (Runnable action : actions) {
            try {
                action.run();
            } catch (RuntimeException error) {
                if (callbackFailure == null) {
                    callbackFailure = error;
                } else {
                    callbackFailure.addSuppressed(error);
                }
            }
        }
        return callbackFailure;
    }

    private void recordHttpResult(HttpServletRequest request, HttpServletResponse response) {
        if (traceContext == null) {
            return;
        }
        Span span = Span.fromContext(traceContext);
        String method = request.getMethod();
        if (method != null && STANDARD_HTTP_METHODS.contains(method)) {
            span.setAttribute("http.method", method);
        }
        span.setAttribute("http.status_code", response.getStatus());
        String pathPattern = observationContext.getPathPattern();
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
                restarted.addListener(this);
                activeAsyncContext = restarted;
            }
        }
    }
}
