package com.yggdrasil.labs.web.advice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.JsonTypeName;
import com.yggdrasil.labs.common.constant.HttpHeaderConstants;
import com.yggdrasil.labs.common.response.R;
import com.yggdrasil.labs.exception.handler.MimirExceptionHandler;

/**
 * 验证响应增强器通过真实 Spring MVC advice 链处理成功和异常响应。
 *
 * @author Yggdrasil Labs
 * @since 2.2.1
 */
@SpringBootTest(
        classes = ResponseBodyEnhancerMvcIntegrationTest.TestApplication.class,
        properties = "logging.level.root=OFF")
@AutoConfigureMockMvc
class ResponseBodyEnhancerMvcIntegrationTest {

    private static final String TRACE_ID = "mvc-response-trace";

    @Autowired private MockMvc mockMvc;

    @Autowired private ResponseBodyEnhancer responseBodyEnhancer;

    @Autowired private ApplicationContext applicationContext;

    @Autowired private CountingExceptionResponseBodyAdvice countingExceptionResponseBodyAdvice;

    @BeforeEach
    void resetCountingExceptionResponseBodyAdvice() {
        countingExceptionResponseBodyAdvice.reset();
    }

    @Test
    void supportsExceptionHandlerObjectReturnType() throws Exception {
        Method method =
                MimirExceptionHandler.class.getMethod(
                        "handleException",
                        Exception.class,
                        jakarta.servlet.http.HttpServletRequest.class);

        ResponseBodyAdvice<?> responseBodyAdvice =
                applicationContext.getBean("responseBodyEnhancerAdvice", ResponseBodyAdvice.class);

        org.junit.jupiter.api.Assertions.assertTrue(
                responseBodyAdvice.supports(
                        new MethodParameter(method, -1),
                        MappingJackson2HttpMessageConverter.class));
    }

    @Test
    void preservesResponseBodyAdviceSourceContract() {
        ResponseBodyAdvice<R<?>> advice = responseBodyEnhancer;

        assertThat(advice).isSameAs(responseBodyEnhancer);
    }

    @Test
    void fillsTraceIdForControllerResponse() throws Exception {
        mockMvc.perform(
                        get("/response-enhancer/success")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(jsonPath("$.data").value("payload"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));
    }

    @Test
    void fillsTraceIdForResponseEntityBody() throws Exception {
        mockMvc.perform(
                        get("/response-enhancer/response-entity")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(jsonPath("$.data").value("response-entity"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));
    }

    @Test
    void fillsTraceIdForDefaultExceptionResponse() throws Exception {
        mockMvc.perform(
                        get("/response-enhancer/failure")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isInternalServerError())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(jsonPath("$.code").isNotEmpty())
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));
    }

    @Test
    void fillsTraceIdForExistingResponseEntityExceptionBranch() throws Exception {
        mockMvc.perform(
                        get("/response-enhancer/required-header")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));
    }

    @Test
    void executesDownstreamExceptionAdviceExactlyOnce() throws Exception {
        mockMvc.perform(
                        get("/response-enhancer/failure")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isInternalServerError());

        assertThat(countingExceptionResponseBodyAdvice.invocationCount()).isEqualTo(1);
    }

    @Test
    void respectsIgnoredTraceIdOnResponseSubclasses() throws Exception {
        for (String path : new String[] {"ignored-getter", "ignored-property"}) {
            mockMvc.perform(
                            get("/response-enhancer/" + path)
                                    .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                    .andExpect(jsonPath("$.data").value("visible"))
                    .andExpect(jsonPath("$.traceId").doesNotHaveJsonPath());
        }
    }

    @Test
    void preservesPolymorphicTypeWhenAddingTraceId() throws Exception {
        mockMvc.perform(
                        get("/response-enhancer/shared-subclass")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, TRACE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("app"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID));
        assertThat(ResponseController.SHARED_SUBCLASS.getTraceId()).isNull();
    }

    @Test
    void reusedStaticResponseAndSubclassKeepPerRequestTraceIdSequentiallyAndConcurrently()
            throws Exception {
        // 串行复用普通 R
        mockMvc.perform(
                        get("/response-enhancer/shared")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, "seq-trace-1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, "seq-trace-1"))
                .andExpect(jsonPath("$.traceId").value("seq-trace-1"))
                .andExpect(jsonPath("$.data").value("shared"));
        mockMvc.perform(
                        get("/response-enhancer/shared")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, "seq-trace-2"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, "seq-trace-2"))
                .andExpect(jsonPath("$.traceId").value("seq-trace-2"));
        assertThat(ResponseController.SHARED.getTraceId()).isNull();

        // 串行复用自定义子类 R（含额外字段与嵌套同名 traceId 字段）
        mockMvc.perform(
                        get("/response-enhancer/shared-subclass")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, "sub-trace-1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, "sub-trace-1"))
                .andExpect(jsonPath("$.traceId").value("sub-trace-1"))
                .andExpect(jsonPath("$.extra").value("custom-field"))
                .andExpect(jsonPath("$.data.traceId").value("nested-keep"));
        mockMvc.perform(
                        get("/response-enhancer/shared-subclass")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, "sub-trace-2"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.TRACE_ID_HEADER, "sub-trace-2"))
                .andExpect(jsonPath("$.traceId").value("sub-trace-2"))
                .andExpect(jsonPath("$.extra").value("custom-field"))
                .andExpect(jsonPath("$.data.traceId").value("nested-keep"));
        assertThat(ResponseController.SHARED_SUBCLASS.getTraceId()).isNull();

        // 显式业务 traceId 不被覆盖
        mockMvc.perform(
                        get("/response-enhancer/explicit-trace")
                                .header(HttpHeaderConstants.TRACE_ID_HEADER, "header-trace"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.traceId").value("business-trace"));

        // 并发复用
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<Void>>();
            for (int i = 0; i < 8; i++) {
                String expected = "concurrent-" + i;
                futures.add(
                        pool.submit(
                                () -> {
                                    mockMvc.perform(
                                                    get("/response-enhancer/shared")
                                                            .header(
                                                                    HttpHeaderConstants
                                                                            .TRACE_ID_HEADER,
                                                                    expected))
                                            .andExpect(status().isOk())
                                            .andExpect(
                                                    header().string(
                                                                    HttpHeaderConstants
                                                                            .TRACE_ID_HEADER,
                                                                    expected))
                                            .andExpect(jsonPath("$.traceId").value(expected));
                                    return null;
                                }));
            }
            for (var future : futures) {
                future.get(5, java.util.concurrent.TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(ResponseController.SHARED.getTraceId()).isNull();
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @Import({ResponseController.class, CountingExceptionResponseBodyAdvice.class})
    static class TestApplication {}

    @RestController
    static class ResponseController {

        static final R<String> SHARED = R.success("shared");
        static final SharedCustomResponse SHARED_SUBCLASS =
                new SharedCustomResponse("custom-field", new NestedPayload("nested-keep"));

        @GetMapping("/response-enhancer/success")
        R<String> success() {
            return R.success("payload");
        }

        @GetMapping("/response-enhancer/shared")
        R<String> shared() {
            return SHARED;
        }

        @GetMapping("/response-enhancer/shared-subclass")
        SharedCustomResponse sharedSubclass() {
            return SHARED_SUBCLASS;
        }

        @GetMapping("/response-enhancer/ignored-getter")
        R<String> ignoredGetter() {
            return new IgnoredGetterResponse();
        }

        @GetMapping("/response-enhancer/ignored-property")
        R<String> ignoredProperty() {
            return new IgnoredPropertyResponse();
        }

        @GetMapping("/response-enhancer/explicit-trace")
        R<String> explicitTrace() {
            R<String> result = R.success("explicit");
            result.setTraceId("business-trace");
            return result;
        }

        @GetMapping("/response-enhancer/response-entity")
        ResponseEntity<R<String>> responseEntity() {
            return ResponseEntity.ok(R.success("response-entity"));
        }

        @GetMapping("/response-enhancer/failure")
        R<String> failure() {
            throw new IllegalStateException("failure");
        }

        @GetMapping("/response-enhancer/required-header")
        R<String> requiredHeader(@RequestHeader("X-Required-Value") String value) {
            return R.success(value);
        }
    }

    static class NestedPayload implements java.io.Serializable {
        private final String traceId;

        NestedPayload(String traceId) {
            this.traceId = traceId;
        }

        public String getTraceId() {
            return traceId;
        }
    }

    static class IgnoredGetterResponse extends R<String> {
        IgnoredGetterResponse() {
            setData("visible");
        }

        @JsonIgnore
        @Override
        public String getTraceId() {
            return super.getTraceId();
        }
    }

    @JsonIgnoreProperties("traceId")
    static class IgnoredPropertyResponse extends R<String> {
        IgnoredPropertyResponse() {
            setData("visible");
        }
    }

    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "kind")
    @JsonTypeName("app")
    static class SharedCustomResponse extends R<NestedPayload> {
        private final String extra;

        SharedCustomResponse(String extra, NestedPayload data) {
            super("0000", "ok", data);
            this.extra = extra;
        }

        public String getExtra() {
            return extra;
        }
    }

    @RestControllerAdvice
    static class CountingExceptionResponseBodyAdvice implements ResponseBodyAdvice<Object> {

        private final AtomicInteger invocationCount = new AtomicInteger();

        @Override
        public boolean supports(
                MethodParameter returnType,
                Class<? extends HttpMessageConverter<?>> converterType) {
            return returnType.getContainingClass() == MimirExceptionHandler.class;
        }

        @Override
        public Object beforeBodyWrite(
                Object body,
                MethodParameter returnType,
                MediaType selectedContentType,
                Class<? extends HttpMessageConverter<?>> selectedConverterType,
                ServerHttpRequest request,
                ServerHttpResponse response) {
            invocationCount.incrementAndGet();
            return body;
        }

        int invocationCount() {
            return invocationCount.get();
        }

        void reset() {
            invocationCount.set(0);
        }
    }
}
