package com.yggdrasil.labs.tracing.web;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerHttpObservationDocumentation;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationConvention;
import org.springframework.web.filter.ServerHttpObservationFilter;

import com.yggdrasil.labs.tracing.tracing.TraceContextPropagation;
import com.yggdrasil.labs.tracing.tracing.TraceMdcScope;
import com.yggdrasil.labs.tracing.tracing.TraceScope;
import com.yggdrasil.labs.tracing.tracing.TracingPipeline;

import io.micrometer.observation.Observation;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;

/** 保留 Spring HTTP 观察类型与约定，仅替换请求生命周期所有者。 */
final class TracingServletFilter extends ServerHttpObservationFilter {
    private static final String REQUEST_ID_KEY = "requestId";
    private static final String REQUEST_ID_HEADER = "X-Request-Id";
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private final TracingPipeline pipeline;
    private final ServerRequestObservationConvention convention;
    private final ServletTraceCompletion completion;

    TracingServletFilter(
            TracingPipeline pipeline,
            ServerRequestObservationConvention convention,
            ServletTraceCompletion completion) {
        super(pipeline.registry(), convention);
        this.pipeline = pipeline;
        this.convention = convention;
        this.completion = completion;
    }

    @Override
    protected void initFilterBean() throws ServletException {
        HttpObservationFilterOwnership.checkServletRegistrations(getServletContext(), completion);
        if (!completion.isInstalled(getServletContext())) {
            throw new ServletException(
                    "MVC 追踪缺少已安装的容器终态适配器：container="
                            + getServletContext().getServerInfo()
                            + ", deployment=external-WAR-or-unsupported; "
                            + "mimir.boot.tracing.enabled=true, mimir.boot.web.enabled=true。"
                            + "请使用 Boot 管理的嵌入式 Tomcat，或关闭全局追踪，或关闭 Mimir Web。");
        }
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }

    @Override
    protected void doFilterNestedErrorDispatch(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        doFilterInternal(request, response, chain);
    }

    @Override
    @SuppressWarnings({
        "java:S1181",
        "PMD.UnusedLocalVariable"
    }) // 保留原始异常，作用域由 try-with-resources 释放。
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var lifecycle = lifecycle(request, response);
        if (request.getDispatcherType() == DispatcherType.ERROR) {
            // 嵌套 ERROR 可能早于外层 REQUEST 的 finally，先锁定业务阶段已匹配的路由并屏蔽错误页路由写入。
            lifecycle.enterErrorDispatch();
        }
        Observation observation = lifecycle.observation();
        boolean noop = observation == null || observation.isNoop();
        // 守卫必须在 openScope 之前捕获进入前的线程上下文与 MDC，确保 Scope.reset 或异常退出时精准归还。
        try (TraceScope outerGuard = noop ? null : new TraceScope(Context.current());
                Observation.Scope ignored = noop ? null : observation.openScope();
                TraceMdcScope spanMdc = prepareActiveSpanMdc(response, lifecycle, noop);
                TraceMdcScope requestIdMdc = prepareActiveRequestIdMdc(response, lifecycle)) {
            try {
                chain.doFilter(request, response);
            } catch (IOException | ServletException | RuntimeException | Error failure) {
                lifecycle.error(failure);
                throw failure;
            } finally {
                finalizeDispatch(request, lifecycle);
            }
        }
    }

    private static TraceMdcScope prepareActiveSpanMdc(
            HttpServletResponse response, TraceRequestLifecycle lifecycle, boolean noop) {
        if (!noop) {
            lifecycle.traceContext(Context.current());
            var spanContext = Span.current().getSpanContext();
            if (spanContext.isValid()) {
                TraceMdcScope spanScope =
                        TraceMdcScope.put(
                                "traceId",
                                spanContext.getTraceId(),
                                "spanId",
                                spanContext.getSpanId());
                response.setHeader("X-Trace-Id", spanContext.getTraceId());
                return spanScope;
            }
        }
        return TraceMdcScope.noop();
    }

    private static TraceMdcScope prepareActiveRequestIdMdc(
            HttpServletResponse response, TraceRequestLifecycle lifecycle) {
        response.setHeader(REQUEST_ID_HEADER, lifecycle.requestId());
        return TraceMdcScope.put(REQUEST_ID_KEY, lifecycle.requestId());
    }

    private void finalizeDispatch(HttpServletRequest request, TraceRequestLifecycle lifecycle) {
        if (request.getDispatcherType() == DispatcherType.ERROR || lifecycle.isErrorDispatched()) {
            lifecycle.restoreRoute();
        } else {
            lifecycle.captureRoute();
        }
        if (request.isAsyncStarted()) {
            try {
                lifecycle.registerAsync(request);
            } catch (IllegalStateException ignoredCompletion) {
                logger.debug("异步监听器注册时请求已结束，交由容器终态收尾。");
            }
        }
    }

    private TraceRequestLifecycle lifecycle(
            HttpServletRequest request, HttpServletResponse response) {
        if (request.getAttribute(TraceRequestLifecycle.ATTRIBUTE)
                instanceof TraceRequestLifecycle existing) {
            return existing;
        }
        String requestId = response.getHeader(REQUEST_ID_HEADER);
        if (!validRequestId(requestId)) {
            requestId = request.getHeader(REQUEST_ID_HEADER);
        }
        if (!validRequestId(requestId)) {
            requestId = UUID.randomUUID().toString().replace("-", "");
        }
        var context = new ServerRequestObservationContext(request, response);
        context.put(SpanKind.class, SpanKind.SERVER);
        context.put(Context.class, TraceContextPropagation.extract(request::getHeader));
        var observation = startObservation(context);
        var lifecycle = new TraceRequestLifecycle(observation, context, requestId);
        request.setAttribute(TraceRequestLifecycle.ATTRIBUTE, lifecycle);
        if (!observation.isNoop()) {
            request.setAttribute(CURRENT_OBSERVATION_CONTEXT_ATTRIBUTE, context);
        }
        return lifecycle;
    }

    @SuppressWarnings({
        "PMD.CloseResource",
        "PMD.UnusedLocalVariable"
    }) // 只临时解除线程绑定，原 scope 仍由调用方释放。
    private Observation startObservation(ServerRequestObservationContext context) {
        var registry = pipeline.registry();
        Observation.Scope previous = registry.getCurrentObservationScope();
        registry.setCurrentObservationScope(null);
        try (TraceScope ignored = new TraceScope(Context.root())) {
            // 原生 propagator 从当前上下文提取；入口只能继承有效入站父身份。
            return ServerHttpObservationDocumentation.HTTP_SERVLET_SERVER_REQUESTS
                    .observation(
                            convention,
                            new DefaultServerRequestObservationConvention(),
                            () -> context,
                            registry)
                    .start();
        } finally {
            registry.setCurrentObservationScope(previous);
        }
    }

    private static boolean validRequestId(String value) {
        return value != null && REQUEST_ID.matcher(value).matches();
    }
}
