package com.yggdrasil.labs.web.advice;

import org.springframework.core.MethodParameter;
import org.springframework.core.ResolvableType;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpEntity;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import com.yggdrasil.labs.common.constant.CommonConstants;
import com.yggdrasil.labs.common.response.R;
import com.yggdrasil.labs.web.config.WebProperties;
import com.yggdrasil.labs.web.tracing.WebTraceIdentity;

import lombok.extern.slf4j.Slf4j;

/**
 * 响应体增强器
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>自动为 R 响应对象填充 traceId
 *   <li>支持跳过已包含 traceId 的响应
 *   <li>仅增强 {@code R} 响应对象
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@Slf4j
public class ResponseBodyEnhancer implements ResponseBodyAdvice<R<?>> {

    private final WebProperties webProperties;
    private final WebTraceIdentity traceIdentity;

    public ResponseBodyEnhancer(WebProperties webProperties) {
        this(webProperties, null);
    }

    public ResponseBodyEnhancer(WebProperties webProperties, WebTraceIdentity traceIdentity) {
        this.webProperties = webProperties;
        this.traceIdentity = traceIdentity;
    }

    /**
     * 判断是否支持增强
     *
     * <p>支持 {@code R}、{@code ResponseEntity<R>} 及异常 Advice 的 Object 返回候选；实际响应体由内部 MVC Advice 检查是否为
     * {@code R}。
     *
     * @param returnType 返回类型
     * @param converterType 转换器类型
     * @return 是否支持增强
     */
    @Override
    public boolean supports(
            MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
        // 检查是否启用响应增强
        if (!isEnabled()) {
            return false;
        }

        // 检查是否为 R 类型
        if (!isResponseBodyType(returnType)) {
            return false;
        }

        // 检查是否为 @RestController 或 @RestControllerAdvice
        Class<?> containingClass = returnType.getContainingClass();
        return AnnotatedElementUtils.hasAnnotation(containingClass, RestController.class)
                || AnnotatedElementUtils.hasAnnotation(containingClass, RestControllerAdvice.class);
    }

    private boolean isResponseBodyType(MethodParameter returnType) {
        Class<?> returnClass = returnType.getParameterType();
        if (R.class.isAssignableFrom(returnClass)) {
            return true;
        }
        if (Object.class == returnClass
                && AnnotatedElementUtils.hasAnnotation(
                        returnType.getContainingClass(), RestControllerAdvice.class)) {
            return true;
        }
        if (!HttpEntity.class.isAssignableFrom(returnClass)) {
            return false;
        }
        Class<?> responseBodyType =
                ResolvableType.forMethodParameter(returnType).getGeneric(0).resolve();
        // 异常处理器声明 Object、实际返回 ResponseEntity 时，Spring 保留 Object 泛型。
        // 这里只放行候选，内部 MVC Advice 会在调用增强器前确认响应体是 R。
        return (responseBodyType != null && R.class.isAssignableFrom(responseBodyType))
                || (returnType.getGenericParameterType() == Object.class
                        && ResponseEntity.class.isAssignableFrom(returnClass)
                        && AnnotatedElementUtils.hasAnnotation(
                                returnType.getContainingClass(), RestControllerAdvice.class));
    }

    /**
     * 判断响应增强是否启用。
     *
     * @return 是否启用
     */
    public boolean isEnabled() {
        return webProperties.getResponse().isEnabled();
    }

    /**
     * 增强响应体
     *
     * <p>自动为 R 响应对象填充 traceId
     *
     * @param body 响应体
     * @param returnType 返回类型
     * @param selectedContentType 选中的内容类型
     * @param selectedConverterType 选中的转换器类型
     * @param request 请求对象
     * @param response 响应对象
     * @return 增强后的响应体
     */
    @Override
    public R<?> beforeBodyWrite(
            R<?> body,
            MethodParameter returnType,
            MediaType selectedContentType,
            Class<? extends HttpMessageConverter<?>> selectedConverterType,
            ServerHttpRequest request,
            ServerHttpResponse response) {
        // 如果响应体为 null，直接返回
        if (body == null) {
            return null;
        }

        // 如果已禁用自动填充 traceId，直接返回
        if (!webProperties.getResponse().isAutoFillTraceId()) {
            return body;
        }

        // 如果响应已包含 traceId，跳过填充
        if (body.getTraceId() != null && !body.getTraceId().isEmpty()) {
            return body;
        }

        // 从 MDC 获取 traceId；不原地修改入参，避免共享响应体在多次请求间串用旧 ID。
        String traceId = getTraceId();
        if (traceId != null && !traceId.isEmpty()) {
            return body.copyWithTraceId(traceId);
        }

        return body;
    }

    /**
     * 获取当前请求的 traceId。
     *
     * <p>启用 {@link WebTraceIdentity} 时仅使用其返回的真实 traceId（被谓词拒绝时返回 {@code null}，不得以 {@code requestId}
     * 冒充）；未安装该策略时兼容旧模式，依次从 MDC 的 {@code traceId} 与 {@code requestId} 获取。
     *
     * @return traceId
     */
    private String getTraceId() {
        if (traceIdentity != null) {
            return traceIdentity.currentTraceId().orElse(null);
        }

        // 优先从 MDC 的 traceId 获取（Micrometer Tracing 自动注入）
        String traceId = org.slf4j.MDC.get(CommonConstants.TRACE_ID);
        if (traceId != null && !traceId.isEmpty()) {
            return traceId;
        }

        // 如果不存在，尝试从 requestId 获取
        String requestId = org.slf4j.MDC.get("requestId");
        if (requestId != null && !requestId.isEmpty()) {
            return requestId;
        }

        return null;
    }
}
