package com.yggdrasil.labs.exception.handler;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.slf4j.LoggerFactory;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestCookieException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.UnsatisfiedServletRequestParameterException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.yggdrasil.labs.common.exception.*;
import com.yggdrasil.labs.common.response.R;
import com.yggdrasil.labs.test.base.BaseUnitTest;
import com.yggdrasil.labs.test.util.AssertUtils;
import com.yggdrasil.labs.test.util.LogTestUtils;
import com.yggdrasil.labs.test.util.TestUtils;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * MimirExceptionHandler 测试
 *
 * @author Yggdrasil Labs
 * @since 2.1.0
 */
class MimirExceptionHandlerTest extends BaseUnitTest {

    private MimirExceptionHandler handler;

    @Mock private HttpServletRequest request;

    @Override
    @BeforeEach
    public void setUp() {
        super.setUp();
        handler = new MimirExceptionHandler(new DefaultExceptionResponseFactory());
        when(request.getRequestURI()).thenReturn(TestUtils.randomUri("/test/api"));
    }

    @Test
    void testHandleBizException() {
        BizException exception = new BizException("20001", "用户不存在");

        Object response = handler.handleBizException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals("20001", r.getCode());
        AssertUtils.assertEquals("用户不存在", r.getMessage());
        assertNull(r.getData());
    }

    @Test
    void testHandleBizExceptionWithErrorCode() {
        BizException exception = new BizException(ErrorCode.DATA_NOT_FOUND);

        Object response = handler.handleBizException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.DATA_NOT_FOUND.getCode(), r.getCode());
        AssertUtils.assertEquals(ErrorCode.DATA_NOT_FOUND.getMessage(), r.getMessage());
    }

    @Test
    void testHandleSystemException() {
        SystemException exception = new SystemException("10000", "系统错误");

        Object response = handler.handleSystemException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals("10000", r.getCode());
        AssertUtils.assertEquals("系统错误", r.getMessage());
        assertNull(r.getData());
    }

    @Test
    void shouldNotLogThrowableChainForSystemException() {
        String sensitiveValue = "system-exception-secret-4c72";
        SystemException exception =
                new SystemException(
                        "SYS_001",
                        "系统错误",
                        new IllegalStateException("downstream unavailable: " + sensitiveValue));
        Logger logger = (Logger) LoggerFactory.getLogger(MimirExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            handler.handleSystemException(exception, request);

            ILoggingEvent event =
                    appender.list.stream()
                            .filter(
                                    loggingEvent ->
                                            loggingEvent.getFormattedMessage().startsWith("系统异常:"))
                            .findFirst()
                            .orElseThrow();
            assertFalse(event.getFormattedMessage().contains(sensitiveValue));
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testHandleSystemExceptionWithErrorCode() {
        SystemException exception = new SystemException(ErrorCode.SYSTEM_ERROR);

        Object response = handler.handleSystemException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), r.getCode());
        AssertUtils.assertEquals(ErrorCode.SYSTEM_ERROR.getMessage(), r.getMessage());
    }

    @Test
    void testHandleBaseException() {
        BaseException exception = new BaseException("99999", "基础异常") {};

        Object response = handler.handleBaseException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals("99999", r.getCode());
        AssertUtils.assertEquals("基础异常", r.getMessage());
    }

    @Test
    void shouldNotLogThrowableChainForBaseException() {
        BaseException exception =
                new BaseException(
                        "BASE_001", "基础异常", new IllegalStateException("dependency failure")) {};
        Logger logger = (Logger) LoggerFactory.getLogger(MimirExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            handler.handleBaseException(exception, request);

            ILoggingEvent event =
                    appender.list.stream()
                            .filter(
                                    loggingEvent ->
                                            loggingEvent.getFormattedMessage().startsWith("框架异常:"))
                            .findFirst()
                            .orElseThrow();
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testHandleMethodArgumentNotValidException() {
        MethodArgumentNotValidException exception = mockMethodArgumentNotValidException();

        Object response = handler.handleMethodArgumentNotValidException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getMessage(), r.getMessage());
        assertNotNull(r.getData());
        assertInstanceOf(ArrayList.class, r.getData());
        assertEquals(List.of("username: 用户名不能为空", "email: 邮箱格式不正确"), r.getData());
    }

    @Test
    void testHandleBindException() {
        BindException exception = mockBindException();

        Object response = handler.handleBindException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getMessage(), r.getMessage());
        assertNotNull(r.getData());
        assertEquals(List.of("用户名不能为空"), r.getData());
    }

    @Test
    void method_argument_validation_keeps_raw_response_data_but_sanitizes_logs() {
        String maliciousField = "user\nname";
        String maliciousMessage = "用户名不能为空\n<script>alert('xss')</script>";
        BindingResult bindingResult = mock(BindingResult.class);
        when(bindingResult.getFieldErrors())
                .thenReturn(List.of(new FieldError("test", maliciousField, maliciousMessage)));
        MethodArgumentNotValidException exception =
                new MethodArgumentNotValidException(mock(MethodParameter.class), bindingResult);
        String loggerName = MimirExceptionHandler.class.getName();
        ListAppender<ILoggingEvent> appender = LogTestUtils.setupLogger(loggerName);

        try {
            R<?> response =
                    responseBody(handler.handleMethodArgumentNotValidException(exception, request));

            assertEquals(List.of(maliciousField + ": " + maliciousMessage), response.getData());
            String warning = assertSingleWarning(appender, "参数校验异常");
            assertTrue(warning.contains("username"));
            assertFalse(warning.contains(maliciousField));
            assertFalse(warning.contains(maliciousMessage));
        } finally {
            LogTestUtils.cleanupLogger(loggerName, appender);
        }
    }

    private static String assertSingleWarning(
            ListAppender<ILoggingEvent> appender, String expected) {
        assertEquals(1, LogTestUtils.getLogSize(appender), "应记录一条" + expected + "日志");
        LogTestUtils.assertLogLevel(appender, 0, Level.WARN);
        LogTestUtils.assertLogContains(appender, 0, expected);
        String message = LogTestUtils.getLogEvent(appender, 0).getFormattedMessage();
        assertFalse(message.contains("\n"));
        assertFalse(message.contains("\r"));
        return message;
    }

    @Test
    void testHandleMissingServletRequestParameterException() {
        MissingServletRequestParameterException exception =
                new MissingServletRequestParameterException("userId", "String");

        Object response = handler.handleMissingServletRequestParameterException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_MISSING.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("userId"));
    }

    @Test
    void testHandleMethodArgumentTypeMismatchException() {
        MethodArgumentTypeMismatchException exception =
                mock(MethodArgumentTypeMismatchException.class);
        when(exception.getName()).thenReturn("userId");
        when(exception.getRequiredType()).thenAnswer(invocation -> Integer.class);

        Object response = handler.handleMethodArgumentTypeMismatchException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("userId"));
        assertTrue(r.getMessage().contains("Integer"));
    }

    @Test
    @SuppressWarnings("deprecation")
    void testHandleHttpMessageNotReadableException() {
        HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException("JSON parse error", new Exception());

        Object response = handler.handleHttpMessageNotReadableException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
        AssertUtils.assertEquals("请求体格式错误", r.getMessage());
    }

    @Test
    @SuppressWarnings("deprecation")
    void shouldNotLogRawRequestValueFromJacksonParseError() throws JsonProcessingException {
        String sensitiveValue = "password-from-request-7f4b9a";
        String malformedJson = "{\"password\": \"" + sensitiveValue + "\", \"profile\":}";
        JsonMapper mapper =
                JsonMapper.builder().enable(StreamReadFeature.INCLUDE_SOURCE_IN_LOCATION).build();
        JsonProcessingException parseException;
        try {
            mapper.readTree(malformedJson);
            fail("malformed JSON should fail to parse");
            return;
        } catch (JsonProcessingException exception) {
            parseException = exception;
        }

        HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException(parseException.getMessage(), parseException);
        Logger logger = (Logger) LoggerFactory.getLogger(MimirExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            ILoggingEvent event = assertUnreadableMessageResponseAndLog(exception, appender);
            String formattedMessage = event.getFormattedMessage();
            assertTrue(
                    formattedMessage.contains("line=" + parseException.getLocation().getLineNr()));
            assertTrue(
                    formattedMessage.contains(
                            "column=" + parseException.getLocation().getColumnNr()));
            assertFalse(formattedMessage.contains(sensitiveValue));
            assertFalse(formattedMessage.contains(parseException.getMessage()));
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @SuppressWarnings("deprecation")
    void shouldNotLogRawRequestValueFromWrappedNonJacksonReadError() {
        String sensitiveValue = "opaque-secret-from-request-3c9d2e";
        String rawMessage = "request body decoder rejected value=" + sensitiveValue;
        IllegalStateException cause = new IllegalStateException("decoder detail=" + sensitiveValue);
        HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException(rawMessage, cause);
        Logger logger = (Logger) LoggerFactory.getLogger(MimirExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            ILoggingEvent event = assertUnreadableMessageResponseAndLog(exception, appender);
            String formattedMessage = event.getFormattedMessage();
            assertFalse(formattedMessage.contains(sensitiveValue));
            assertFalse(formattedMessage.contains(rawMessage));
            assertFalse(formattedMessage.contains(cause.getMessage()));
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private ILoggingEvent assertUnreadableMessageResponseAndLog(
            HttpMessageNotReadableException exception, ListAppender<ILoggingEvent> appender) {
        Object response = handler.handleHttpMessageNotReadableException(exception, request);

        R<?> result = responseBody(response);
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), result.getCode());
        assertEquals("请求体格式错误", result.getMessage());
        List<ILoggingEvent> events =
                appender.list.stream()
                        .filter(event -> event.getFormattedMessage().contains("HTTP 消息不可读异常"))
                        .toList();
        assertEquals(1, events.size());
        ILoggingEvent event = events.get(0);
        String formattedMessage = event.getFormattedMessage();
        assertTrue(formattedMessage.contains("type=HttpMessageNotReadableException"));
        assertTrue(formattedMessage.contains("uri=" + request.getRequestURI()));
        return event;
    }

    @Test
    void testHandleHttpRequestMethodNotSupportedException() {
        HttpRequestMethodNotSupportedException exception =
                mock(HttpRequestMethodNotSupportedException.class);
        when(exception.getMethod()).thenReturn("DELETE");
        when(exception.getSupportedMethods()).thenReturn(new String[] {"GET", "POST"});

        Object response = handler.handleHttpRequestMethodNotSupportedException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.OPERATION_NOT_ALLOWED.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("DELETE"));
        assertTrue(r.getMessage().contains("GET"));
    }

    @Test
    void testHandleNoHandlerFoundExceptionWithNullURL() {
        NoHandlerFoundException exception = mock(NoHandlerFoundException.class);
        when(exception.getHttpMethod()).thenReturn("GET");
        when(exception.getRequestURL()).thenReturn(null);

        Object response = handler.handleNoHandlerFoundException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.DATA_NOT_FOUND.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("GET"));
        assertTrue(r.getMessage().contains("null"));
    }

    @Test
    void testHandleExceptionWithIException() {
        IException exception = new BaseException("99999", "未知异常") {};

        Object response = handler.handleException((Exception) exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals("99999", r.getCode());
        AssertUtils.assertEquals("未知异常", r.getMessage());
    }

    @Test
    void shouldNotLogThrowableChainForUnhandledIException() {
        IException exception =
                new BaseException(
                        "BASE_002", "未捕获框架异常", new IllegalStateException("unexpected state")) {};
        Logger logger = (Logger) LoggerFactory.getLogger(MimirExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            handler.handleException((Exception) exception, request);

            ILoggingEvent event =
                    appender.list.stream()
                            .filter(
                                    loggingEvent ->
                                            loggingEvent
                                                    .getFormattedMessage()
                                                    .startsWith("框架异常（未捕获）:"))
                            .findFirst()
                            .orElseThrow();
            assertNull(event.getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testHandleExceptionWithoutIException() {
        Exception exception = new RuntimeException("普通运行时异常");

        Object response = handler.handleException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), r.getCode());
        AssertUtils.assertEquals(ErrorCode.SYSTEM_ERROR.getMessage(), r.getMessage());
    }

    @Test
    void testHandleNullPointerException() {
        NullPointerException exception = new NullPointerException("空指针异常");

        Object response = handler.handleException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), r.getCode());
        AssertUtils.assertEquals(ErrorCode.SYSTEM_ERROR.getMessage(), r.getMessage());
    }

    @Test
    void testSanitizeForLog() {
        when(request.getRequestURI()).thenReturn("/test/api\n<script>alert('xss')</script>");
        BizException exception = new BizException("20001", "正常消息");
        String loggerName = MimirExceptionHandler.class.getName();
        ListAppender<ILoggingEvent> appender = LogTestUtils.setupLogger(loggerName);
        try {
            R<?> result = responseBody(handler.handleBizException(exception, request));
            assertEquals("正常消息", result.getMessage());
            assertTrue(assertSingleWarning(appender, "业务异常").contains("/test/api"));
        } finally {
            LogTestUtils.cleanupLogger(loggerName, appender);
        }
    }

    @Test
    void testHandleExceptionWithSpecialCharacters() {
        MissingServletRequestParameterException exception =
                new MissingServletRequestParameterException("user\nName", "String");

        Object response = handler.handleMissingServletRequestParameterException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_MISSING.getCode(), r.getCode());
        assertEquals("缺少必需参数: userName", r.getMessage());
    }

    @Test
    void separatesResponseNamesFromLogSanitization() {
        String name = "X-用户\r\n编号\u2028";
        String loggerName = MimirExceptionHandler.class.getName();
        ListAppender<ILoggingEvent> appender = LogTestUtils.setupLogger(loggerName);
        try {
            MissingRequestHeaderException missing =
                    new MissingRequestHeaderException(name, mock(MethodParameter.class));
            R<?> result =
                    responseBody(handler.handleMissingRequestHeaderException(missing, request));
            assertEquals("缺少必需请求头: X-用户编号", result.getMessage());
            String warning = assertSingleWarning(appender, "缺少请求头异常");
            assertTrue(warning.contains("header=X-"));
            assertFalse(warning.contains("用户编号"));
        } finally {
            LogTestUtils.cleanupLogger(loggerName, appender);
        }
    }

    @Test
    void testHandleBindExceptionWithEmptyErrors() {
        BindException exception = mockBindExceptionWithEmptyErrors();

        Object response = handler.handleBindException(exception, request);

        R<?> r = responseBody(response);
        AssertUtils.assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
        assertNotNull(r.getData());
        assertInstanceOf(ArrayList.class, r.getData());
        assertTrue(((ArrayList<?>) r.getData()).isEmpty());
    }

    /** 测试自定义 factory 被正确调用 */
    @Test
    void shouldDelegateToCustomFactory() {
        ExceptionResponseFactory mockFactory = mock(ExceptionResponseFactory.class);
        Object customResponse = "custom-response";
        when(mockFactory.createResponse(anyString(), anyString(), any()))
                .thenReturn(customResponse);

        MimirExceptionHandler customHandler = new MimirExceptionHandler(mockFactory);
        BizException exception = new BizException("20001", "测试");

        Object response = customHandler.handleBizException(exception, request);

        assertEquals(HttpStatus.OK, ((ResponseEntity<?>) response).getStatusCode());
        assertSame(customResponse, ((ResponseEntity<?>) response).getBody());
        verify(mockFactory).createResponse("20001", "测试", null);
    }

    @Test
    void shouldMapHandlerMethodInputValidationToBadRequest() throws Exception {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(false);

        assertResponseEntity(
                handler.handleHandlerMethodValidationException(exception, request),
                HttpStatus.BAD_REQUEST,
                ErrorCode.PARAM_INVALID.getCode());
    }

    @Test
    void shouldMapHandlerMethodReturnValidationToInternalServerError() throws Exception {
        HandlerMethodValidationException exception = mock(HandlerMethodValidationException.class);
        when(exception.isForReturnValue()).thenReturn(true);

        assertResponseEntity(
                handler.handleHandlerMethodValidationException(exception, request),
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCode.SYSTEM_ERROR.getCode());
    }

    @Test
    void shouldMapEmptyConstraintViolationToInternalServerError() throws Exception {
        assertResponseEntity(
                handler.handleConstraintViolationException(
                        new ConstraintViolationException(Collections.emptySet()), request),
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCode.SYSTEM_ERROR.getCode());
        assertNoResponseStatus(
                "handleConstraintViolationException", ConstraintViolationException.class);
    }

    @Test
    void shouldMapMissingRequestHeaderToBadRequest() throws Exception {
        assertResponseEntity(
                handler.handleMissingRequestHeaderException(
                        new MissingRequestHeaderException(
                                "X-Request-Id", mock(MethodParameter.class)),
                        request),
                HttpStatus.BAD_REQUEST,
                ErrorCode.PARAM_MISSING.getCode());
        assertNoResponseStatus(
                "handleMissingRequestHeaderException", MissingRequestHeaderException.class);
    }

    @Test
    void shouldMapServletRequestBindingFamilyToBadRequestWithoutEchoingValues() throws Exception {
        List<ServletRequestBindingException> exceptions =
                List.of(
                        new UnsatisfiedServletRequestParameterException(
                                new String[] {"mode=expected"},
                                Map.of("mode", new String[] {"secret-value"})),
                        new MissingRequestCookieException("session", mock(MethodParameter.class)),
                        new ServletRequestBindingException("binding failed: secret-value"));
        for (ServletRequestBindingException exception : exceptions) {
            Object response = handler.handleServletRequestBindingException(exception, request);

            assertResponseEntity(
                    response, HttpStatus.BAD_REQUEST, ErrorCode.PARAM_INVALID.getCode());
            R<?> body = (R<?>) ((ResponseEntity<?>) response).getBody();
            assertFalse(body.getMessage().contains("secret-value"));
        }
        assertNoResponseStatus(
                "handleServletRequestBindingException", ServletRequestBindingException.class);
    }

    @Test
    void shouldMapMissingPathVariableToInternalServerError() throws Exception {
        assertResponseEntity(
                handler.handleMissingPathVariableException(
                        new MissingPathVariableException("id", mock(MethodParameter.class)),
                        request),
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCode.SYSTEM_ERROR.getCode());
        assertNoResponseStatus(
                "handleMissingPathVariableException", MissingPathVariableException.class);
    }

    @Test
    void shouldMapMissingPathVariableAfterConversionToBadRequest() {
        assertResponseEntity(
                handler.handleMissingPathVariableException(
                        new MissingPathVariableException("id", mock(MethodParameter.class), true),
                        request),
                HttpStatus.BAD_REQUEST,
                ErrorCode.PARAM_INVALID.getCode());

        ExceptionResponseFactory customFactory = mock(ExceptionResponseFactory.class);
        when(customFactory.createResponse(anyString(), anyString(), any()))
                .thenReturn("custom-response");
        MimirExceptionHandler customHandler = new MimirExceptionHandler(customFactory);
        assertResponseEntityBody(
                customHandler.handleMissingPathVariableException(
                        new MissingPathVariableException("id", mock(MethodParameter.class), true),
                        request),
                HttpStatus.BAD_REQUEST);
        verify(customFactory)
                .createResponse(eq(ErrorCode.PARAM_INVALID.getCode()), anyString(), isNull());
    }

    @Test
    void shouldMapNotAcceptableMediaType() throws Exception {
        assertResponseEntity(
                handler.handleHttpMediaTypeNotAcceptableException(
                        new HttpMediaTypeNotAcceptableException(Collections.emptyList()), request),
                HttpStatus.NOT_ACCEPTABLE,
                ErrorCode.OPERATION_NOT_ALLOWED.getCode());
        assertNoResponseStatus(
                "handleHttpMediaTypeNotAcceptableException",
                HttpMediaTypeNotAcceptableException.class);
    }

    @Test
    void shouldMapUnsupportedMediaType() throws Exception {
        assertResponseEntity(
                handler.handleHttpMediaTypeNotSupportedException(
                        new HttpMediaTypeNotSupportedException("unsupported"), request),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ErrorCode.OPERATION_NOT_ALLOWED.getCode());
        assertNoResponseStatus(
                "handleHttpMediaTypeNotSupportedException",
                HttpMediaTypeNotSupportedException.class);
    }

    @Test
    void shouldMapMaxUploadSize() throws Exception {
        assertResponseEntity(
                handler.handleMaxUploadSizeExceededException(
                        new MaxUploadSizeExceededException(1024), request),
                HttpStatus.PAYLOAD_TOO_LARGE,
                ErrorCode.PARAM_INVALID.getCode());
        assertNoResponseStatus(
                "handleMaxUploadSizeExceededException", MaxUploadSizeExceededException.class);
    }

    @Test
    void shouldMapNoResourceFound() throws Exception {
        assertResponseEntity(
                handler.handleNoResourceFoundException(
                        new NoResourceFoundException(HttpMethod.GET, "missing.js"), request),
                HttpStatus.NOT_FOUND,
                ErrorCode.DATA_NOT_FOUND.getCode());
        assertNoResponseStatus("handleNoResourceFoundException", NoResourceFoundException.class);
    }

    @Test
    void shouldDelegateAllSpringSixMappingsToResponseFactory() {
        ExceptionResponseFactory responseFactory = mock(ExceptionResponseFactory.class);
        when(responseFactory.createResponse(anyString(), anyString(), any()))
                .thenReturn("custom-response");
        MimirExceptionHandler customHandler = new MimirExceptionHandler(responseFactory);
        HandlerMethodValidationException validationException =
                mock(HandlerMethodValidationException.class);
        when(validationException.isForReturnValue()).thenReturn(false);

        Object validationResponse =
                customHandler.handleHandlerMethodValidationException(validationException, request);
        assertInstanceOf(ResponseEntity.class, validationResponse);
        assertEquals("custom-response", ((ResponseEntity<?>) validationResponse).getBody());
        assertResponseEntityBody(
                customHandler.handleConstraintViolationException(
                        new ConstraintViolationException(Collections.emptySet()), request),
                HttpStatus.INTERNAL_SERVER_ERROR);
        assertResponseEntityBody(
                customHandler.handleMissingRequestHeaderException(
                        new MissingRequestHeaderException(
                                "X-Request-Id", mock(MethodParameter.class)),
                        request),
                HttpStatus.BAD_REQUEST);
        assertResponseEntityBody(
                customHandler.handleMissingPathVariableException(
                        new MissingPathVariableException("id", mock(MethodParameter.class)),
                        request),
                HttpStatus.INTERNAL_SERVER_ERROR);
        assertResponseEntityBody(
                customHandler.handleHttpMediaTypeNotAcceptableException(
                        new HttpMediaTypeNotAcceptableException(Collections.emptyList()), request),
                HttpStatus.NOT_ACCEPTABLE);
        assertResponseEntityBody(
                customHandler.handleHttpMediaTypeNotSupportedException(
                        new HttpMediaTypeNotSupportedException("unsupported"), request),
                HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertResponseEntityBody(
                customHandler.handleMaxUploadSizeExceededException(
                        new MaxUploadSizeExceededException(1024), request),
                HttpStatus.PAYLOAD_TOO_LARGE);
        assertResponseEntityBody(
                customHandler.handleNoResourceFoundException(
                        new NoResourceFoundException(HttpMethod.GET, "missing.js"), request),
                HttpStatus.NOT_FOUND);

        verify(responseFactory, times(8)).createResponse(anyString(), anyString(), isNull());
    }

    // ========== fallback 测试：factory 抛异常时降级返回 R.fail ==========

    private MimirExceptionHandler createHandlerWithFailingFactory() {
        ExceptionResponseFactory failingFactory =
                (code, message, data) -> {
                    throw new RuntimeException("factory error");
                };
        return new MimirExceptionHandler(failingFactory);
    }

    @Test
    void shouldPreserveStatusAndFallbackWhenNewHandlerFactoryFails() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        HandlerMethodValidationException validationException =
                mock(HandlerMethodValidationException.class);
        when(validationException.isForReturnValue()).thenReturn(true);

        assertResponseEntity(
                failHandler.handleHandlerMethodValidationException(validationException, request),
                HttpStatus.INTERNAL_SERVER_ERROR,
                ErrorCode.SYSTEM_ERROR.getCode());
        assertResponseEntity(
                failHandler.handleNoResourceFoundException(
                        new NoResourceFoundException(HttpMethod.GET, "missing.js"), request),
                HttpStatus.NOT_FOUND,
                ErrorCode.DATA_NOT_FOUND.getCode());
    }

    @Test
    void shouldPreserveStaticStatusInMvcWhenFactoryReturnsResponseEntity() throws Exception {
        reset(request);
        ExceptionResponseFactory factory =
                (code, message, data) -> ResponseEntity.ok("factory-response");
        MockMvc mvc =
                MockMvcBuilders.standaloneSetup(new ThrowingController())
                        .setControllerAdvice(new MimirExceptionHandler(factory))
                        .build();

        mvc.perform(get("/missing-resource"))
                .andExpect(status().isNotFound())
                .andExpect(content().string("factory-response"));
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnSystemException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        SystemException exception = new SystemException("SYS_001", "系统错误");

        Object result = failHandler.handleSystemException(exception, request);

        R<?> r = responseBody(result);
        assertEquals("SYS_001", r.getCode());
        assertEquals("系统错误", r.getMessage());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnBaseException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        BaseException exception = new BaseException("BASE_001", "基础异常") {};

        Object result = failHandler.handleBaseException(exception, request);

        R<?> r = responseBody(result);
        assertEquals("BASE_001", r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnMethodArgumentNotValidException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        MethodArgumentNotValidException exception = mockMethodArgumentNotValidException();

        Object result = failHandler.handleMethodArgumentNotValidException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnBindException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        BindException exception = mockBindException();

        Object result = failHandler.handleBindException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnMissingServletRequestParameterException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        MissingServletRequestParameterException exception =
                new MissingServletRequestParameterException("userId", "String");

        Object result =
                failHandler.handleMissingServletRequestParameterException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.PARAM_MISSING.getCode(), r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnHandleException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        Exception exception = new RuntimeException("普通异常");

        Object result = failHandler.handleException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.SYSTEM_ERROR.getCode(), r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnHandleExceptionWithIException() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        IException exception = new BaseException("IE_001", "IException异常") {};

        Object result = failHandler.handleException((Exception) exception, request);

        R<?> r = responseBody(result);
        assertEquals("IE_001", r.getCode());
    }

    // ========== null-safe 分支测试 ==========

    @Test
    void testHandleHttpRequestMethodNotSupportedExceptionWithNullSupportedMethods() {
        HttpRequestMethodNotSupportedException exception =
                mock(HttpRequestMethodNotSupportedException.class);
        when(exception.getMethod()).thenReturn("DELETE");
        when(exception.getSupportedMethods()).thenReturn(null);

        Object response = handler.handleHttpRequestMethodNotSupportedException(exception, request);

        R<?> r = responseBody(response);
        assertEquals(ErrorCode.OPERATION_NOT_ALLOWED.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("DELETE"));
    }

    @Test
    void testHandleMethodArgumentTypeMismatchExceptionWithNullRequiredType() {
        MethodArgumentTypeMismatchException exception =
                mock(MethodArgumentTypeMismatchException.class);
        when(exception.getName()).thenReturn("userId");
        when(exception.getRequiredType()).thenReturn(null);

        Object response = handler.handleMethodArgumentTypeMismatchException(exception, request);

        R<?> r = responseBody(response);
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("unknown"));
    }

    @Test
    void testHandleNoHandlerFoundExceptionWithNormalURL() {
        NoHandlerFoundException exception = mock(NoHandlerFoundException.class);
        when(exception.getHttpMethod()).thenReturn("GET");
        when(exception.getRequestURL()).thenReturn("http://localhost/api/users");

        Object response = handler.handleNoHandlerFoundException(exception, request);

        R<?> r = responseBody(response);
        assertEquals(ErrorCode.DATA_NOT_FOUND.getCode(), r.getCode());
        assertTrue(r.getMessage().contains("GET"));
        assertTrue(r.getMessage().contains("http://localhost/api/users"));
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnMethodArgumentTypeMismatch() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        MethodArgumentTypeMismatchException exception =
                mock(MethodArgumentTypeMismatchException.class);
        when(exception.getName()).thenReturn("userId");
        when(exception.getRequiredType()).thenAnswer(invocation -> Integer.class);

        Object result = failHandler.handleMethodArgumentTypeMismatchException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
    }

    @Test
    @SuppressWarnings("deprecation")
    void shouldFallbackToRFailWhenFactoryThrowsOnHttpMessageNotReadable() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        HttpMessageNotReadableException exception =
                new HttpMessageNotReadableException("JSON parse error", new Exception());

        Object result = failHandler.handleHttpMessageNotReadableException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.PARAM_INVALID.getCode(), r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnHttpRequestMethodNotSupported() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        HttpRequestMethodNotSupportedException exception =
                mock(HttpRequestMethodNotSupportedException.class);
        when(exception.getMethod()).thenReturn("DELETE");
        when(exception.getSupportedMethods()).thenReturn(new String[] {"GET", "POST"});

        Object result =
                failHandler.handleHttpRequestMethodNotSupportedException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.OPERATION_NOT_ALLOWED.getCode(), r.getCode());
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsOnNoHandlerFound() {
        MimirExceptionHandler failHandler = createHandlerWithFailingFactory();
        NoHandlerFoundException exception = mock(NoHandlerFoundException.class);
        when(exception.getHttpMethod()).thenReturn("GET");
        when(exception.getRequestURL()).thenReturn("http://localhost/api/users");

        Object result = failHandler.handleNoHandlerFoundException(exception, request);

        R<?> r = responseBody(result);
        assertEquals(ErrorCode.DATA_NOT_FOUND.getCode(), r.getCode());
    }

    // ========== 辅助方法 ==========

    private MethodArgumentNotValidException mockMethodArgumentNotValidException() {
        BindingResult bindingResult = mock(BindingResult.class);
        List<FieldError> fieldErrors = new ArrayList<>();
        fieldErrors.add(new FieldError("test", "username", "用户名不能为空"));
        fieldErrors.add(new FieldError("test", "email", "邮箱格式不正确"));
        when(bindingResult.getFieldErrors()).thenReturn(fieldErrors);

        MethodParameter methodParameter = mock(MethodParameter.class);
        return new MethodArgumentNotValidException(methodParameter, bindingResult);
    }

    private BindException mockBindException() {
        BindingResult bindingResult = mock(BindingResult.class);
        List<FieldError> fieldErrors = new ArrayList<>();
        fieldErrors.add(new FieldError("test", "username", "用户名不能为空"));
        when(bindingResult.getFieldErrors()).thenReturn(fieldErrors);

        return new BindException(bindingResult);
    }

    private BindException mockBindExceptionWithEmptyErrors() {
        BindingResult bindingResult = mock(BindingResult.class);
        when(bindingResult.getFieldErrors()).thenReturn(Collections.emptyList());

        return new BindException(bindingResult);
    }

    private R<?> responseBody(Object response) {
        ResponseEntity<?> entity = assertInstanceOf(ResponseEntity.class, response);
        return assertInstanceOf(R.class, entity.getBody());
    }

    @Test
    void allPublicHandlerDescriptorsAndOriginalConstructorRemainCompatible() throws Exception {
        reset(request);
        assertNotNull(MimirExceptionHandler.class.getConstructor(ExceptionResponseFactory.class));
        List<Method> handlers =
                java.util.Arrays.stream(MimirExceptionHandler.class.getMethods())
                        .filter(
                                method ->
                                        method.isAnnotationPresent(
                                                org.springframework.web.bind.annotation
                                                        .ExceptionHandler.class))
                        .toList();
        // v2.4.0 新增 ServletRequestBindingException 分支
        assertEquals(22, handlers.size());
        for (Method method : handlers) {
            assertEquals(Object.class, method.getReturnType(), method.getName());
            assertEquals(2, method.getParameterCount(), method.getName());
            assertEquals(HttpServletRequest.class, method.getParameterTypes()[1]);
        }
    }

    @Test
    void doesNotCatchJvmErrorsFromFactory() {
        AssertionError failure = new AssertionError("factory fatal");
        MimirExceptionHandler failing =
                new MimirExceptionHandler(
                        (code, message, data) -> {
                            throw failure;
                        });
        assertSame(
                failure,
                assertThrows(
                        AssertionError.class,
                        () -> failing.handleBizException(new BizException("B", "业务"), request)));
    }

    private void assertResponseEntity(Object response, HttpStatus status, String code) {
        assertInstanceOf(ResponseEntity.class, response);
        ResponseEntity<?> entity = (ResponseEntity<?>) response;
        assertEquals(status, entity.getStatusCode());
        R<?> body = assertInstanceOf(R.class, entity.getBody());
        assertEquals(code, body.getCode());
    }

    private void assertResponseEntityBody(Object response, HttpStatus status) {
        assertInstanceOf(ResponseEntity.class, response);
        ResponseEntity<?> entity = (ResponseEntity<?>) response;
        assertEquals(status, entity.getStatusCode());
        assertEquals("custom-response", entity.getBody());
    }

    @RestController
    private static final class ThrowingController {

        @GetMapping("/missing-resource")
        String missingResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "missing.js");
        }
    }

    private void assertNoResponseStatus(String methodName, Class<? extends Exception> exceptionType)
            throws NoSuchMethodException {
        Method method =
                MimirExceptionHandler.class.getMethod(
                        methodName, exceptionType, HttpServletRequest.class);
        assertNull(method.getAnnotation(ResponseStatus.class));
    }

    @Test
    void shouldFallbackToRFailWhenFactoryThrowsException() {
        ExceptionResponseFactory failingFactory =
                (code, message, data) -> {
                    throw new RuntimeException("factory error");
                };
        MimirExceptionHandler failHandler = new MimirExceptionHandler(failingFactory);

        BizException bizException = new BizException("BIZ_001", "业务错误");
        Object result = failHandler.handleBizException(bizException, request);

        assertNotNull(result);
        R<?> r = responseBody(result);
        assertEquals("BIZ_001", r.getCode());
    }

    @Test
    void shouldMaskBindingFailureRejectedValueInLegacyModeServerLog() {
        org.springframework.validation.BeanPropertyBindingResult bindingResult =
                new org.springframework.validation.BeanPropertyBindingResult(new Object(), "cmd");
        bindingResult.addError(
                new org.springframework.validation.FieldError(
                        "cmd",
                        "secretMap[clientKey]",
                        "secret-bind-999",
                        true,
                        new String[] {"typeMismatch"},
                        null,
                        "Failed to convert property value; For input string: \"secret-bind-999\""));
        org.springframework.validation.BindException bindException =
                new org.springframework.validation.BindException(bindingResult);

        String loggerName = MimirExceptionHandler.class.getName();
        ListAppender<ILoggingEvent> appender = LogTestUtils.setupLogger(loggerName);
        try {
            Object response = handler.handleBindException(bindException, request);
            R<?> body = responseBody(response);
            assertEquals(ErrorCode.PARAM_INVALID.getCode(), body.getCode());
            String warning = assertSingleWarning(appender, "参数绑定异常");
            assertTrue(warning.contains("[bindingFailure]"), warning);
            assertFalse(warning.contains("secret-bind-999"), warning);
            assertFalse(warning.contains("clientKey"), warning);

            appender.list.clear();
            org.springframework.web.bind.MethodArgumentNotValidException invalidException =
                    new org.springframework.web.bind.MethodArgumentNotValidException(
                            (org.springframework.core.MethodParameter) null, bindingResult);
            Object invalidResponse =
                    handler.handleMethodArgumentNotValidException(invalidException, request);
            R<?> invalidBody = responseBody(invalidResponse);
            assertEquals(ErrorCode.PARAM_INVALID.getCode(), invalidBody.getCode());
            String validationWarning = assertSingleWarning(appender, "参数校验异常");
            assertTrue(validationWarning.contains("[bindingFailure]"), validationWarning);
            assertFalse(validationWarning.contains("secret-bind-999"), validationWarning);
            assertFalse(validationWarning.contains("clientKey"), validationWarning);
        } finally {
            LogTestUtils.cleanupLogger(loggerName, appender);
        }
    }
}
