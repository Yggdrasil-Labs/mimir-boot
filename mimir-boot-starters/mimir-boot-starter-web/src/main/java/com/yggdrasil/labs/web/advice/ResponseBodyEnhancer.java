package com.yggdrasil.labs.web.advice;

import java.io.IOException;
import java.io.Serializable;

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

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.SerializableString;
import com.fasterxml.jackson.core.util.JsonGeneratorDelegate;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.introspect.BeanPropertyDefinition;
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
            return withTraceId(body, traceId);
        }

        return body;
    }

    // 精确区分原生 R 与自定义子类，避免丢失子类额外字段与注解。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private static <T extends Serializable> R<T> withTraceId(R<T> source, String traceId) {
        if (source.getClass() == R.class) {
            R<T> copy = new R<>();
            copy.setCode(source.getCode());
            copy.setMessage(source.getMessage());
            copy.setData(source.getData());
            copy.setTimestamp(source.getTimestamp());
            copy.setTraceId(traceId);
            return copy;
        }
        return new TracedSubclassResponse<>(source, traceId);
    }

    /** 包装自定义 R 子类，将本次请求的 traceId 限定在当前序列化输出中而不污染原实例。 */
    @JsonSerialize(using = TracedSubclassSerializer.class)
    private static final class TracedSubclassResponse<T extends Serializable> extends R<T> {
        private final R<T> delegate;
        private final String injectedTraceId;

        private TracedSubclassResponse(R<T> delegate, String injectedTraceId) {
            super();
            this.delegate = delegate;
            this.injectedTraceId = injectedTraceId;
            setCode(delegate.getCode());
            setMessage(delegate.getMessage());
            setData(delegate.getData());
            setTimestamp(delegate.getTimestamp());
            setTraceId(injectedTraceId);
        }
    }

    private static final class TracedSubclassSerializer
            extends JsonSerializer<TracedSubclassResponse<?>> {
        @Override
        // 仅包装 Jackson 托管的 JsonGenerator，关闭权仍归 Jackson。
        @SuppressWarnings("PMD.CloseResource")
        public void serialize(
                TracedSubclassResponse<?> value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            R<?> delegate = value.delegate;
            String propertyName = resolveTraceIdPropertyName(delegate.getClass(), serializers);
            JsonGenerator wrapped =
                    new TraceIdInjectingGenerator(gen, propertyName, value.injectedTraceId);
            serializers
                    .findValueSerializer(delegate.getClass())
                    .serialize(delegate, wrapped, serializers);
        }

        private static String resolveTraceIdPropertyName(
                Class<?> beanClass, SerializerProvider serializers) {
            for (BeanPropertyDefinition property :
                    serializers
                            .getConfig()
                            .introspect(serializers.constructType(beanClass))
                            .findProperties()) {
                if ("traceId".equals(property.getInternalName())) {
                    return property.getName();
                }
            }
            return "traceId";
        }
    }

    /** 仅在根对象层级注入当前请求的 traceId，避免覆盖嵌套对象中的同名字段。 */
    private static final class TraceIdInjectingGenerator extends JsonGeneratorDelegate {
        private final String propertyName;
        private final String traceId;
        private int objectDepth;
        private boolean traceFieldMatched;
        private boolean traceWritten;

        private TraceIdInjectingGenerator(
                JsonGenerator delegate, String propertyName, String traceId) {
            super(delegate, false);
            this.propertyName = propertyName;
            this.traceId = traceId;
        }

        @Override
        public void writeStartObject() throws IOException {
            traceFieldMatched = false;
            objectDepth++;
            super.writeStartObject();
        }

        @Override
        public void writeStartObject(Object forValue) throws IOException {
            traceFieldMatched = false;
            objectDepth++;
            super.writeStartObject(forValue);
        }

        @Override
        public void writeStartObject(Object forValue, int size) throws IOException {
            traceFieldMatched = false;
            objectDepth++;
            super.writeStartObject(forValue, size);
        }

        @Override
        public void writeEndObject() throws IOException {
            traceFieldMatched = false;
            if (objectDepth == 1 && !traceWritten) {
                super.writeFieldName(propertyName);
                super.writeString(traceId);
                traceWritten = true;
            }
            objectDepth--;
            super.writeEndObject();
        }

        @Override
        public void writeFieldName(String name) throws IOException {
            traceFieldMatched = objectDepth == 1 && propertyName.equals(name);
            super.writeFieldName(name);
        }

        @Override
        public void writeFieldName(SerializableString name) throws IOException {
            traceFieldMatched =
                    objectDepth == 1 && name != null && propertyName.equals(name.getValue());
            super.writeFieldName(name);
        }

        @Override
        public void writeNull() throws IOException {
            if (traceFieldMatched) {
                traceFieldMatched = false;
                traceWritten = true;
                super.writeString(traceId);
                return;
            }
            super.writeNull();
        }

        @Override
        public void writeString(String text) throws IOException {
            if (traceFieldMatched) {
                traceFieldMatched = false;
                traceWritten = true;
                super.writeString(text == null || text.isEmpty() ? traceId : text);
                return;
            }
            super.writeString(text);
        }

        @Override
        public void writeString(SerializableString text) throws IOException {
            if (traceFieldMatched) {
                traceFieldMatched = false;
                traceWritten = true;
                if (text == null || text.getValue().isEmpty()) {
                    super.writeString(traceId);
                } else {
                    super.writeString(text);
                }
                return;
            }
            super.writeString(text);
        }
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
