package com.yggdrasil.labs.web.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.yggdrasil.labs.common.constant.CommonConstants;
import com.yggdrasil.labs.common.constant.HttpHeaderConstants;
import com.yggdrasil.labs.common.response.R;
import com.yggdrasil.labs.web.advice.ResponseBodyEnhancer;
import com.yggdrasil.labs.web.config.WebAutoConfiguration;
import com.yggdrasil.labs.web.config.WebProperties;
import com.yggdrasil.labs.web.interceptor.TraceInterceptor;

class WebTraceIdentityIntegrationTest {

    private final WebApplicationContextRunner contextRunner =
            new WebApplicationContextRunner()
                    .withConfiguration(AutoConfigurations.of(WebAutoConfiguration.class));

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void traceInterceptorSkipsGenerationAndCleanupWhenIdentityPresent() {
        TraceInterceptor interceptor = new TraceInterceptor(Optional::empty);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/test");
        request.addHeader(HttpHeaderConstants.TRACE_ID_HEADER, "legacy-header-id");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MDC.put(CommonConstants.TRACE_ID, "existing-mdc-trace");
        MDC.put(CommonConstants.REQUEST_ID, "existing-mdc-request");

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
        assertThat(response.getHeader(HttpHeaderConstants.TRACE_ID_HEADER)).isNull();
        assertThat(response.getHeader(HttpHeaderConstants.REQUEST_ID_HEADER)).isNull();
        assertThat(MDC.get(CommonConstants.TRACE_ID)).isEqualTo("existing-mdc-trace");
        assertThat(MDC.get(CommonConstants.REQUEST_ID)).isEqualTo("existing-mdc-request");

        interceptor.afterConcurrentHandlingStarted(request, response, new Object());
        interceptor.afterCompletion(request, response, new Object(), null);
        assertThat(MDC.get(CommonConstants.TRACE_ID)).isEqualTo("existing-mdc-trace");
        assertThat(MDC.get(CommonConstants.REQUEST_ID)).isEqualTo("existing-mdc-request");
    }

    @Test
    void responseBodyEnhancerUsesWebTraceIdentityAndDoesNotFallbackToRequestId() {
        WebProperties properties = new WebProperties();
        MDC.put(CommonConstants.REQUEST_ID, "req-only-1");

        ResponseBodyEnhancer denied = new ResponseBodyEnhancer(properties, Optional::empty);
        R<String> deniedBody = R.success("ok");
        R<?> deniedResult = denied.beforeBodyWrite(deniedBody, null, null, null, null, null);
        assertThat(deniedResult.getTraceId()).isNull();
        assertThat(deniedBody.getTraceId()).isNull();

        ResponseBodyEnhancer active =
                new ResponseBodyEnhancer(properties, () -> Optional.of("0123456789abcdef"));
        R<String> activeBody = R.success("ok");
        R<?> activeResult = active.beforeBodyWrite(activeBody, null, null, null, null, null);
        assertThat(activeResult.getTraceId()).isEqualTo("0123456789abcdef");
        assertThat(activeBody.getTraceId()).isNull();
    }

    @Test
    void autoConfigurationInjectsWebTraceIdentityIntoInterceptorAndEnhancer() {
        contextRunner
                .withBean(WebTraceIdentity.class, () -> Optional::empty)
                .run(
                        context -> {
                            MDC.put(CommonConstants.REQUEST_ID, "req-from-filter");
                            ResponseBodyEnhancer enhancer =
                                    context.getBean(ResponseBodyEnhancer.class);
                            R<String> body = R.success("ok");
                            R<?> result =
                                    enhancer.beforeBodyWrite(body, null, null, null, null, null);
                            assertThat(result.getTraceId()).isNull();
                            assertThat(body.getTraceId()).isNull();

                            TraceInterceptor interceptor = context.getBean(TraceInterceptor.class);
                            MockHttpServletResponse response = new MockHttpServletResponse();
                            interceptor.preHandle(
                                    new MockHttpServletRequest("GET", "/hello"),
                                    response,
                                    new Object());
                            assertThat(response.getHeader(HttpHeaderConstants.TRACE_ID_HEADER))
                                    .isNull();
                        });
    }
}
