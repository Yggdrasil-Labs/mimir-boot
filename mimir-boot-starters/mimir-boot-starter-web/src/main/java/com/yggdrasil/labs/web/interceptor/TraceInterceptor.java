package com.yggdrasil.labs.web.interceptor;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.util.StringUtils;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import com.yggdrasil.labs.common.constant.CommonConstants;
import com.yggdrasil.labs.common.constant.HttpHeaderConstants;
import com.yggdrasil.labs.web.tracing.WebTraceIdentity;

import lombok.extern.slf4j.Slf4j;

/**
 * Trace 拦截器
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>自动生成或从请求头获取 traceId
 *   <li>将 traceId 设置到 MDC 和响应头
 *   <li>将 requestId 设置到 MDC，并在响应中尚无该头时回传 {@code X-Request-Id}
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Slf4j
public class TraceInterceptor implements AsyncHandlerInterceptor {

    private final WebTraceIdentity traceIdentity;

    public TraceInterceptor() {
        this(null);
    }

    public TraceInterceptor(WebTraceIdentity traceIdentity) {
        this.traceIdentity = traceIdentity;
    }

    public static final String TRACE_ID = CommonConstants.TRACE_ID;
    private static final String MDC_STACK_ATTRIBUTE =
            TraceInterceptor.class.getName() + ".mdcStack";
    private static final String TRACE_ID_ATTRIBUTE = TraceInterceptor.class.getName() + ".traceId";
    private static final String REQUEST_ID_ATTRIBUTE =
            TraceInterceptor.class.getName() + ".requestId";
    private static final Pattern TRACE_ID_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    /**
     * 请求处理前
     *
     * <p>设置 traceId：从请求头获取或生成新的
     *
     * @param request 请求对象
     * @param response 响应对象
     * @param handler 处理器
     * @return 是否继续处理
     */
    @Override
    public boolean preHandle(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 入口 Filter 已统一设置真实身份；被谓词拒绝时也不得回退生成旧 trace ID。
        if (traceIdentity != null) {
            return true;
        }
        // 获取或生成 traceId
        String traceId = getOrGenerateTraceId(request);
        String requestId = getOrGenerateRequestId(request);

        // 将 traceId 添加到响应头
        response.setHeader(HttpHeaderConstants.TRACE_ID_HEADER, traceId);
        // 回传 requestId；响应中已有该头（前置 Filter 写入或再派发）时保留原值。
        // 两个响应头须先于请求属性与 MDC 写入，写头失败时不残留本次状态
        if (!response.containsHeader(HttpHeaderConstants.REQUEST_ID_HEADER)) {
            response.setHeader(HttpHeaderConstants.REQUEST_ID_HEADER, requestId);
        }

        request.setAttribute(TRACE_ID_ATTRIBUTE, traceId);
        request.setAttribute(REQUEST_ID_ATTRIBUTE, requestId);
        mdcStack(request)
                .push(
                        new MdcState(
                                org.slf4j.MDC.get(TRACE_ID),
                                org.slf4j.MDC.get(CommonConstants.REQUEST_ID)));
        org.slf4j.MDC.put(TRACE_ID, traceId);
        org.slf4j.MDC.put(CommonConstants.REQUEST_ID, requestId);

        return true;
    }

    /**
     * 请求处理后
     *
     * <p>仅恢复此拦截器写入前的 traceId 与 requestId，其他 MDC 键由其所有者负责。
     *
     * @param request 请求对象
     * @param response 响应对象
     * @param handler 处理器
     * @param ex 异常（如果有）
     */
    @Override
    public void afterCompletion(
            HttpServletRequest request,
            HttpServletResponse response,
            Object handler,
            Exception ex) {
        if (traceIdentity != null) {
            return;
        }
        restorePreviousMdcState(request);
    }

    @Override
    public void afterConcurrentHandlingStarted(
            HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (traceIdentity != null) {
            return;
        }
        restorePreviousMdcState(request);
    }

    private void restorePreviousMdcState(HttpServletRequest request) {
        Deque<MdcState> stack = mdcStackOrNull(request);
        if (stack == null || stack.isEmpty()) {
            return;
        }
        MdcState previous = stack.pop();
        restoreMdcValue(TRACE_ID, previous.traceId());
        restoreMdcValue(CommonConstants.REQUEST_ID, previous.requestId());
        if (stack.isEmpty()) {
            request.removeAttribute(MDC_STACK_ATTRIBUTE);
        }
    }

    /**
     * 获取或生成 traceId。
     *
     * @param request HTTP 请求
     * @return traceId
     */
    private String getOrGenerateTraceId(HttpServletRequest request) {
        String storedTraceId = requestAttribute(request, TRACE_ID_ATTRIBUTE);
        if (isValidTraceId(storedTraceId)) {
            return storedTraceId;
        }
        String traceId = request.getHeader(HttpHeaderConstants.TRACE_ID_HEADER);
        if (traceId != null) {
            return isValidTraceId(traceId) ? traceId : generateTraceId();
        }
        traceId = org.slf4j.MDC.get(TRACE_ID);
        return isValidTraceId(traceId) ? traceId : generateTraceId();
    }

    private String generateTraceId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private String getOrGenerateRequestId(HttpServletRequest request) {
        String storedRequestId = requestAttribute(request, REQUEST_ID_ATTRIBUTE);
        if (isValidTraceId(storedRequestId)) {
            return storedRequestId;
        }
        String requestId = request.getHeader(HttpHeaderConstants.REQUEST_ID_HEADER);
        return isValidTraceId(requestId) ? requestId : generateTraceId();
    }

    private String requestAttribute(HttpServletRequest request, String name) {
        Object value = request.getAttribute(name);
        return value instanceof String stringValue ? stringValue : null;
    }

    private boolean isValidTraceId(String traceId) {
        return StringUtils.hasText(traceId) && TRACE_ID_PATTERN.matcher(traceId).matches();
    }

    @SuppressWarnings("unchecked")
    private Deque<MdcState> mdcStack(HttpServletRequest request) {
        Deque<MdcState> stack = mdcStackOrNull(request);
        if (stack == null) {
            stack = new ArrayDeque<>();
            request.setAttribute(MDC_STACK_ATTRIBUTE, stack);
        }
        return stack;
    }

    @SuppressWarnings("unchecked")
    private Deque<MdcState> mdcStackOrNull(HttpServletRequest request) {
        return (Deque<MdcState>) request.getAttribute(MDC_STACK_ATTRIBUTE);
    }

    private void restoreMdcValue(String key, String previousValue) {
        if (previousValue == null) {
            org.slf4j.MDC.remove(key);
        } else {
            org.slf4j.MDC.put(key, previousValue);
        }
    }

    private record MdcState(String traceId, String requestId) {}
}
