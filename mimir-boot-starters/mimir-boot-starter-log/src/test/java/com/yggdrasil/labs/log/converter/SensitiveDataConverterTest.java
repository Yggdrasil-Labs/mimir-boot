package com.yggdrasil.labs.log.converter;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yggdrasil.labs.test.base.BaseUnitTest;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * 敏感数据转换器测试
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
class SensitiveDataConverterTest extends BaseUnitTest {

    private SensitiveDataConverter converter;
    private LoggerContext context;

    @Override
    @BeforeEach
    public void setUp() {
        super.setUp();
        converter = new SensitiveDataConverter();
        // 设置 Logback context
        context = (LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory();
        converter.setContext(context);
        converter.start();
        // 清空自定义规则和系统属性
        SensitiveDataConverter.clearCustomPatterns();
        SensitiveDataConverter.reloadConfig();
        // 清理系统属性
        System.clearProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY);
        System.clearProperty(SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY);
        System.clearProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY);
        // 清理上下文属性
        if (context != null) {
            context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, null);
            context.putProperty(SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY, null);
            context.putProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY, null);
        }
    }

    @Override
    @AfterEach
    public void tearDown() {
        super.tearDown();
        SensitiveDataConverter.clearCustomPatterns();
        SensitiveDataConverter.reloadConfig();
        // 清理系统属性
        System.clearProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY);
        System.clearProperty(SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY);
        System.clearProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY);
        // 清理上下文属性
        if (context != null) {
            context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, null);
            context.putProperty(SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY, null);
            context.putProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY, null);
        }
        // 用例中启动的转换器会重绑全局 Context，恢复为 SLF4J 当前 LoggerContext 并清除快照与缓存
        SensitiveDataConverter.resetForTest(
                (LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory());
    }

    @Test
    void testConvertWithNullMessage() {
        ILoggingEvent event = mock(ILoggingEvent.class);
        when(event.getFormattedMessage()).thenReturn(null);

        String result = converter.convert(event);

        assertNull(result);
    }

    @Test
    void testConvertWithEmptyMessage() {
        ILoggingEvent event = mock(ILoggingEvent.class);
        when(event.getFormattedMessage()).thenReturn("");

        String result = converter.convert(event);

        assertEquals("", result);
    }

    @Test
    void testConvertWithNormalMessage() {
        ILoggingEvent event = mock(ILoggingEvent.class);
        when(event.getFormattedMessage()).thenReturn("用户登录成功");

        String result = converter.convert(event);

        assertEquals("用户登录成功", result);
    }

    @Test
    void testStart() {
        SensitiveDataConverter conv = new SensitiveDataConverter();
        assertDoesNotThrow(conv::start);
    }

    @Test
    void testGetContextProperty() {
        // 这个测试需要 Logback context
        assertNotNull(converter.getContext());
    }

    @Test
    void testConstants() {
        assertEquals(
                "mimir.boot.log.mask.enabledPatterns",
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY);
        assertEquals(
                "mimir.boot.log.mask.customPatterns",
                SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY);
        assertEquals(
                "mimir.boot.log.mask.replacement",
                SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY);
    }

    @Test
    void testConvertWithMultipleMessages() {
        String[] messages = {"用户登录成功", "订单创建完成", "查询用户信息"};

        for (String message : messages) {
            ILoggingEvent event = mock(ILoggingEvent.class);
            when(event.getFormattedMessage()).thenReturn(message);

            String result = converter.convert(event);

            assertEquals(message, result);
        }
    }

    @Test
    void testMaskSensitiveDataWithNull() {
        String result = converter.maskSensitiveData(null);
        assertNull(result);
    }

    @Test
    void testMaskSensitiveDataWithEmpty() {
        String result = converter.maskSensitiveData("");
        assertEquals("", result);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "password,'登录信息: password=123456','password=','123456'",
        "token,'token=abc123xyz','token=','abc123xyz'",
        "phone,'手机号: phone=13812345678','phone=','13812345678'",
        "email,'邮箱: email=test@example.com','email=','test@example.com'"
    })
    void testMaskSensitiveDataWithEnabledPatterns(
            String enabledPattern, String message, String keyPrefix, String secret) {
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, enabledPattern);
        SensitiveDataConverter.reloadConfig();

        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains(keyPrefix));
        assertTrue(result.contains("****"));
        assertFalse(result.contains(secret));
    }

    @Test
    void testMaskSensitiveDataWithIdCardPattern() {
        // 启用身份证规则
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "id_card");
        SensitiveDataConverter.reloadConfig();

        String message = "身份证: 110101199001011234, idCard=110101199001011234";
        String result = converter.maskSensitiveData(message);

        assertEquals("身份证: ****, idCard=****", result);
    }

    @Test
    void testMaskSensitiveDataWithMultiplePatterns() {
        // 启用多个规则
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password,token,phone");
        SensitiveDataConverter.reloadConfig();

        String message = "登录信息: password=123456, token=abc123, phone=13812345678";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
        assertFalse(result.contains("123456"));
        assertFalse(result.contains("abc123"));
    }

    @Test
    void testMaskSensitiveDataWithCustomPattern() {
        // 使用自定义规则
        context.putProperty(SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY, "test\\d+");
        SensitiveDataConverter.reloadConfig();

        String message = "测试 test123 匹配";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
        assertFalse(result.contains("test123"));
    }

    @Test
    void testMaskSensitiveDataWithProgrammaticPattern() {
        // 编程式添加自定义规则
        SensitiveDataConverter.addCustomPattern("custom\\d+");

        String message = "测试 custom456 匹配";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
        assertFalse(result.contains("custom456"));
    }

    @Test
    void testMaskSensitiveDataWithQuotedValue() {
        // 启用密码规则
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message1 = "password=\"secret123\"";
        String result1 = converter.maskSensitiveData(message1);
        assertTrue(result1.contains("password=\"****\""));

        String message2 = "password='secret123'";
        String result2 = converter.maskSensitiveData(message2);
        assertTrue(result2.contains("password='****'"));
    }

    @Test
    void testMaskSensitiveDataWithColonSeparator() {
        // 启用密码规则
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message = "password: secret123";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("password:"));
        assertTrue(result.contains("****"));
    }

    @Test
    void testMaskSensitiveDataWithIdCardNumber() {
        // 启用身份证号规则（纯数字）
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "id_card_number");
        SensitiveDataConverter.reloadConfig();

        String message = "身份证号: 110101199001011234";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertEquals("身份证号: ****", result);
    }

    @Test
    void testMaskSensitiveDataWithPhoneNumber() {
        // 启用手机号规则（纯数字）
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "phone_number");
        SensitiveDataConverter.reloadConfig();

        String message = "手机号: 13812345678";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertEquals("手机号: ****", result);
    }

    @Test
    void testMaskSensitiveDataWithEmailAddress() {
        // 启用邮箱地址规则（纯邮箱）
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "email_address");
        SensitiveDataConverter.reloadConfig();

        String message = "邮箱: test@example.com";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
        assertFalse(result.contains("test@example.com"));
    }

    @Test
    void testMaskSensitiveDataWithBankCardNumber() {
        // 启用银行卡号规则
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "bank_card_number");
        SensitiveDataConverter.reloadConfig();

        String message = "银行卡号: 6222021234567890123";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
        assertFalse(result.contains("6222021234567890123"));
    }

    @Test
    void testCustomReplacement() {
        // 设置自定义替换字符
        context.putProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY, "***MASKED***");
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message = "password=123456";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("***MASKED***"));
        assertFalse(result.contains("123456"));
    }

    @Test
    void testReplacementFromSystemProperty() {
        // 通过系统属性设置替换字符
        System.setProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY, "###");
        System.setProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message = "password=123456";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("###"));
    }

    @Test
    void testContextPropertyPriority() {
        // 上下文属性优先级高于系统属性
        context.putProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY, "context_value");
        System.setProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY, "system_value");
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        // 创建新的converter实例以确保replacement字段从配置重新读取
        SensitiveDataConverter newConverter = new SensitiveDataConverter();
        newConverter.setContext(context);
        newConverter.start();

        String message = "password=123456";
        String result = newConverter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("context_value"));
        assertFalse(result.contains("system_value"));
    }

    @Test
    void testInvalidCustomPattern() {
        // 无效的正则表达式应该被忽略，不会抛出异常
        context.putProperty(SensitiveDataConverter.MASK_CUSTOM_PATTERNS_PROPERTY, "[invalid(regex");
        SensitiveDataConverter.reloadConfig();

        String message = "测试消息";
        assertDoesNotThrow(
                () -> {
                    String result = converter.maskSensitiveData(message);
                    assertEquals(message, result);
                });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("provideInvalidOrEmptyEnabledPatterns")
    void testEnabledPatterns_invalid_or_empty_are_ignored(String enabledPatternsValue) {
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, enabledPatternsValue);
        SensitiveDataConverter.reloadConfig();

        String message = "测试消息";
        String result = converter.maskSensitiveData(message);
        assertEquals(message, result);
    }

    private static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments>
            provideInvalidOrEmptyEnabledPatterns() {
        return java.util.stream.Stream.of(
                org.junit.jupiter.params.provider.Arguments.of("invalid_pattern_name"),
                org.junit.jupiter.params.provider.Arguments.of(""),
                org.junit.jupiter.params.provider.Arguments.of((String) null));
    }

    @Test
    void testConfigAsListWithCommaSeparated() {
        // 测试逗号分隔的配置值
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password,token,phone");
        SensitiveDataConverter.reloadConfig();

        String message = "password=123, token=abc, phone=138";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
    }

    @Test
    void testConfigAsListFromSystemProperty() {
        // 从系统属性读取配置
        System.setProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message = "password=123456";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
    }

    @Test
    void testReloadConfig() {
        // 先设置一个规则
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message1 = "password=123";
        String result1 = converter.maskSensitiveData(message1);
        assertTrue(result1.contains("****"));

        // 重新加载配置，清空规则
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, null);
        SensitiveDataConverter.reloadConfig();

        String message2 = "password=123";
        String result2 = converter.maskSensitiveData(message2);
        assertEquals(message2, result2);
    }

    @Test
    void testAddCustomPattern() {
        // 添加自定义规则
        SensitiveDataConverter.addCustomPattern("secret\\d+");

        String message = "secret123";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        assertTrue(result.contains("****"));
        assertFalse(result.contains("secret123"));
    }

    @Test
    void testAddMultipleCustomPatterns() {
        // 添加多个自定义规则
        SensitiveDataConverter.addCustomPattern("pattern1\\d+");
        SensitiveDataConverter.addCustomPattern("pattern2\\d+");

        String message1 = "pattern1123";
        String result1 = converter.maskSensitiveData(message1);
        assertTrue(result1.contains("****"));

        String message2 = "pattern2456";
        String result2 = converter.maskSensitiveData(message2);
        assertTrue(result2.contains("****"));
    }

    @Test
    void testClearCustomPatterns() {
        // 先添加规则
        SensitiveDataConverter.addCustomPattern("test\\d+");

        String message1 = "test123";
        String result1 = converter.maskSensitiveData(message1);
        assertTrue(result1.contains("****"));

        // 清空规则
        SensitiveDataConverter.clearCustomPatterns();
        SensitiveDataConverter.reloadConfig();

        String message2 = "test123";
        String result2 = converter.maskSensitiveData(message2);
        assertEquals(message2, result2);
    }

    @Test
    void testGetAllPresetPatternNames() {
        List<String> names = SensitiveDataConverter.getAllPresetPatternNames();

        assertNotNull(names);
        assertFalse(names.isEmpty());
        // 验证包含所有预置规则
        assertTrue(names.contains("password"));
        assertTrue(names.contains("token"));
        assertTrue(names.contains("secret"));
        assertTrue(names.contains("api_key"));
        assertTrue(names.contains("account"));
        assertTrue(names.contains("id_card"));
        assertTrue(names.contains("phone"));
        assertTrue(names.contains("bank_card"));
        assertTrue(names.contains("email"));
        assertTrue(names.contains("name"));
        assertTrue(names.contains("id_card_number"));
        assertTrue(names.contains("phone_number"));
        assertTrue(names.contains("bank_card_number"));
        assertTrue(names.contains("email_address"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("provideMaskValueCases")
    void testMaskValueCases(
            String enabledPattern,
            String message,
            String expectContains,
            String secret,
            String expectedExact) {
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, enabledPattern);
        SensitiveDataConverter.reloadConfig();

        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        if (expectedExact != null) {
            assertEquals(expectedExact, result);
        }
        if (expectContains != null) {
            assertTrue(result.contains(expectContains));
            assertTrue(result.contains("****"));
        }
        if (secret != null) {
            assertFalse(result.contains(secret));
        }
    }

    private static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments>
            provideMaskValueCases() {
        return java.util.stream.Stream.of(
                // 带等号，无引号
                org.junit.jupiter.params.provider.Arguments.of(
                        "password", "password=123456", "password=", "123456", null),
                // 带双引号（使用包含断言，避免实现差异引起的引号重复问题）
                org.junit.jupiter.params.provider.Arguments.of(
                        "password", "password=\"123456\"", "password=\"****\"", null, null),
                // 带单引号（使用包含断言）
                org.junit.jupiter.params.provider.Arguments.of(
                        "password", "password='123456'", "password='****'", null, null),
                // 不带等号（纯数字匹配）
                org.junit.jupiter.params.provider.Arguments.of(
                        "id_card_number", "110101199001011234", null, null, "****"));
    }

    @Test
    void testConverterWithoutContext() {
        // 测试没有context的情况
        SensitiveDataConverter newConverter = new SensitiveDataConverter();
        newConverter.start();

        String message = "测试消息";
        String result = newConverter.maskSensitiveData(message);

        assertEquals(message, result);
    }

    @Test
    void testConverterWithNullContextProperty() {
        // context为null的情况，使用系统属性
        System.setProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        // 创建新的converter实例，不设置context
        SensitiveDataConverter newConverter = new SensitiveDataConverter();
        newConverter.start();

        String message = "password=123";
        String result = newConverter.maskSensitiveData(message);

        assertTrue(result.contains("****"));
    }

    @Test
    void testThreadSafety() throws Exception {
        // 测试线程安全
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        int threadCount = 10;
        int iterations = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        List<Future<?>> futures = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < threadCount; i++) {
                futures.add(
                        executor.submit(
                                () -> {
                                    for (int j = 0; j < iterations; j++) {
                                        String message = "password=123456" + j;
                                        String result = converter.maskSensitiveData(message);
                                        assertEquals("password=****", result);
                                    }
                                }));
            }

            // 收集每个任务的异常，避免工作线程中的断言失败被线程池吞掉。
            assertAll(
                    "所有并发脱敏任务都应完成",
                    futures.stream().map(future -> () -> future.get(10, TimeUnit.SECONDS)));
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "脱敏线程池未按时停止");
        }
    }

    @Test
    void testConcurrentPatternUpdate() throws Exception {
        // 测试并发更新模式
        int threadCount = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < threadCount; i++) {
                final int patternId = i;
                futures.add(
                        executor.submit(
                                () -> {
                                    ready.countDown();
                                    assertTrue(start.await(10, TimeUnit.SECONDS), "并发规则任务未收到起跑信号");
                                    SensitiveDataConverter.addCustomPattern(
                                            "pattern" + patternId + "\\d+");
                                    SensitiveDataConverter.reloadConfig();
                                    String message = "前缀 pattern" + patternId + "123 后缀";
                                    String result = converter.maskSensitiveData(message);
                                    assertEquals("前缀 **** 后缀", result, "规则未生效：pattern" + patternId);
                                    return null;
                                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS), "并发规则任务未全部就绪");
            start.countDown();
            assertAll(
                    "所有并发规则任务都应完成",
                    futures.stream().map(future -> () -> future.get(10, TimeUnit.SECONDS)));

            // 全部更新结束后仍须同时保留五条规则，防止并发写入相互覆盖。
            assertEquals(
                    "**** **** **** **** ****",
                    converter.maskSensitiveData(
                            "pattern0123 pattern1123 pattern2123 pattern3123 pattern4123"));
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS), "规则更新线程池未按时停止");
        }
    }

    @Test
    void testStartMethod() {
        SensitiveDataConverter newConverter = new SensitiveDataConverter();
        assertDoesNotThrow(newConverter::start);
    }

    @Test
    void testMultiplePatternsInOneMessage() {
        // 测试一条消息中包含多个敏感信息
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password,token,phone");
        SensitiveDataConverter.reloadConfig();

        String message = "用户登录 password=123456 token=abc789 phone=13812345678";
        String result = converter.maskSensitiveData(message);

        assertNotNull(result);
        // 应该包含脱敏标记
        assertTrue(result.contains("****"));
        assertFalse(result.contains("123456"));
        assertFalse(result.contains("abc789"));
        assertFalse(result.contains("13812345678"));
    }

    @Test
    void testPatternWithWhitespace() {
        // 测试带空格的配置
        context.putProperty(
                SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, " password , token ");
        SensitiveDataConverter.reloadConfig();

        String message = "password=123";
        String result = converter.maskSensitiveData(message);

        assertTrue(result.contains("****"));
    }

    @Test
    void testGetReplacementDefault() {
        // 测试默认替换字符
        context.putProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");
        SensitiveDataConverter.reloadConfig();

        String message = "password=123";
        String result = converter.maskSensitiveData(message);

        assertTrue(result.contains("****"));
    }

    @Test
    void testGetReplacementFromSystemPropertyWithDefault() {
        // 系统属性为空时使用默认值
        // 先清理系统属性，然后不设置，让代码使用默认值
        System.clearProperty(SensitiveDataConverter.MASK_REPLACEMENT_PROPERTY);
        System.setProperty(SensitiveDataConverter.MASK_ENABLED_PATTERNS_PROPERTY, "password");

        // 创建新的converter实例来测试默认值
        SensitiveDataConverter newConverter = new SensitiveDataConverter();
        newConverter.setContext(context);
        newConverter.start();
        SensitiveDataConverter.reloadConfig();

        String message = "password=123";
        String result = newConverter.maskSensitiveData(message);

        assertTrue(result.contains("****"));
    }

    @Test
    void masksEveryFieldAliasInJsonAndAssignmentFormsAndPreservesFollowingText() {
        List<SensitiveDataPattern> fieldPatterns =
                List.of(
                        SensitiveDataPattern.PASSWORD,
                        SensitiveDataPattern.TOKEN,
                        SensitiveDataPattern.SECRET,
                        SensitiveDataPattern.API_KEY,
                        SensitiveDataPattern.ACCOUNT,
                        SensitiveDataPattern.ID_CARD,
                        SensitiveDataPattern.PHONE,
                        SensitiveDataPattern.BANK_CARD,
                        SensitiveDataPattern.EMAIL,
                        SensitiveDataPattern.NAME);

        for (SensitiveDataPattern fieldPattern : fieldPatterns) {
            SensitiveDataConverter.publishConfiguration(
                    List.of(fieldPattern.getName()), List.of(), "****");
            for (String alias : SensitiveDataPattern.keyValueFieldNames(List.of(fieldPattern))) {
                String json = "{\"" + alias + "\":\"sensitive-value\",\"tail\":\"sentinel\"}";
                assertEquals(
                        "{\"" + alias + "\":\"****\",\"tail\":\"sentinel\"}",
                        converter.maskSensitiveData(json),
                        fieldPattern.getName() + " JSON alias " + alias);

                for (String separator : List.of("=", ":")) {
                    String quotedMessage = alias + separator + "\"sensitive-value\", tail=sentinel";
                    assertEquals(
                            alias + separator + "\"****\", tail=sentinel",
                            converter.maskSensitiveData(quotedMessage),
                            fieldPattern.getName()
                                    + " quoted assignment alias "
                                    + alias
                                    + separator);

                    String unquotedSeparator = separator.equals(":") ? ": " : separator;
                    String unquotedMessage =
                            alias + unquotedSeparator + "sensitive-value, tail=sentinel";
                    assertEquals(
                            alias + unquotedSeparator + "****, tail=sentinel",
                            converter.maskSensitiveData(unquotedMessage),
                            fieldPattern.getName()
                                    + " unquoted assignment alias "
                                    + alias
                                    + unquotedSeparator);
                }
            }
        }
    }

    @Test
    void leavesJsonUnchangedWhenNoFieldRuleIsEnabled() {
        String message = "{\"account\":\"alice\"}";
        List<List<String>> ruleSets =
                List.of(
                        List.of(),
                        List.of(""),
                        List.of(" "),
                        List.of("\t"),
                        List.of("\\t"),
                        Arrays.asList((String) null),
                        List.of("unknown-pattern"));

        for (List<String> ruleSet : ruleSets) {
            SensitiveDataConverter.publishConfiguration(ruleSet, List.of(), "****");
            assertEquals(message, converter.maskSensitiveData(message), ruleSet.toString());
        }
    }

    @Test
    void masksCaseInsensitiveQuotedKeyAndScalarValuesExactly() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");

        assertEquals(
                "'ACCOUNT' : '****', tail=sentinel",
                converter.maskSensitiveData("'ACCOUNT' : 'alice', tail=sentinel"));
        assertEquals(
                "account=****, tail=sentinel",
                converter.maskSensitiveData("account=123, tail=sentinel"));
        assertEquals(
                "account=****, tail=sentinel",
                converter.maskSensitiveData("account=true, tail=sentinel"));
        assertEquals(
                "account=****, tail=sentinel",
                converter.maskSensitiveData("account=null, tail=sentinel"));
    }

    @Test
    void masksQuotedValuesContainingSeparatorsAndBracketsAsOneScalar() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");

        assertEquals(
                "account=\"****\", tail=sentinel",
                converter.maskSensitiveData("account=\"alice, bob ] }\", tail=sentinel"));
    }

    @Test
    void honorsEscapedQuoteParityAndMasksUnclosedQuotedValuesToEndOfMessage() {
        SensitiveDataConverter.publishConfiguration(List.of("api_key"), List.of(), "****");

        assertEquals(
                "api_key=\"****\", tail=sentinel",
                converter.maskSensitiveData("api_key=\"secret\\\"still-secret\", tail=sentinel"));
        assertEquals(
                "api_key=\"****\", tail=sentinel",
                converter.maskSensitiveData("api_key=\"secret\\\\\", tail=sentinel"));
        assertEquals(
                "api_key='****', tail=sentinel",
                converter.maskSensitiveData("api_key='secret\\'still-secret', tail=sentinel"));
        assertEquals(
                "api_key=\"****\"",
                converter.maskSensitiveData("api_key=\"secret\\\"still-secret, tail=sentinel"));
        assertEquals(
                "api_key=\"****\"", converter.maskSensitiveData("api_key=\"secret, tail=sentinel"));
        assertEquals(
                "api_key='****'", converter.maskSensitiveData("api_key='secret, tail=sentinel"));
    }

    @Test
    void preservesUnquotedValueDelimitersAndFollowingText() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");

        assertEquals("account=****}", converter.maskSensitiveData("account=alice}"));
        assertEquals("account=****]", converter.maskSensitiveData("account=alice]"));
        assertEquals(
                "account=**** tail=sentinel",
                converter.maskSensitiveData("account=alice tail=sentinel"));
        assertEquals("account=****", converter.maskSensitiveData("account=alice"));
    }

    @Test
    void preservesDocumentedSuffixMatchingAndRejectsRightSideNearMatches() {
        SensitiveDataConverter.publishConfiguration(List.of("name", "account"), List.of(), "****");

        assertEquals("service_name=****", converter.maskSensitiveData("service_name=orders"));
        assertEquals("not_account=****", converter.maskSensitiveData("not_account=alice"));
        assertEquals("account_extra=alice", converter.maskSensitiveData("account_extra=alice"));
        assertEquals("account text alice", converter.maskSensitiveData("account text alice"));
    }

    @Test
    void preservesMissingFieldValuesAndMasksEmptyQuotedValues() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");

        assertEquals("account=", converter.maskSensitiveData("account="));
        assertEquals(
                "account=, tail=sentinel", converter.maskSensitiveData("account=, tail=sentinel"));
        assertEquals("account=\"****\"", converter.maskSensitiveData("account=\"\""));
        assertEquals("account='****'", converter.maskSensitiveData("account=''"));
    }

    @Test
    void preservesNullAndEmptyMessagesWithFieldRulesEnabled() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");

        assertNull(converter.maskSensitiveData(null));
        assertEquals("", converter.maskSensitiveData(""));
    }

    @Test
    void acceptsSingleUnpairedQuoteAfterFieldAlias() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");

        assertEquals("account\"=****", converter.maskSensitiveData("account\"=alice"));
    }

    @Test
    void keepsPureValuePresetRulesOnRegexPath() {
        List<String> cases =
                List.of(
                        "110105194912310021",
                        "13800138000",
                        "6222021234567890123",
                        "alice@example.com");
        List<String> rules =
                List.of("id_card_number", "phone_number", "bank_card_number", "email_address");

        for (int index = 0; index < rules.size(); index++) {
            SensitiveDataConverter.publishConfiguration(
                    List.of(rules.get(index)), List.of(), "****");
            assertEquals("****", converter.maskSensitiveData(cases.get(index)), rules.get(index));
        }
    }

    @Test
    void scansFieldsBeforeCustomRegexesAndRunsCustomRegexesOnTheScannedMessage() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of("alice"), "[MASK]");
        assertEquals(
                "account=[MASK], other=[MASK]",
                converter.maskSensitiveData("account=alice, other=alice"));

        SensitiveDataConverter.publishConfiguration(
                List.of("account"), List.of("\\*{4},\\x20"), "****");
        assertEquals(
                "account=****other=alice",
                converter.maskSensitiveData("account=alice, other=alice"));
    }

    @Test
    void appliesNewCustomPatternSnapshotAndWarnsWhenAnotherPatternIsInvalid() {
        SensitiveDataConverter.clearCustomPatterns();
        Logger logger = (Logger) org.slf4j.LoggerFactory.getLogger(SensitiveDataConverter.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> warningAppender = new ListAppender<>();
        warningAppender.setContext(context);
        warningAppender.start();
        logger.setLevel(Level.WARN);
        logger.addAppender(warningAppender);
        try {
            SensitiveDataConverter.publishConfiguration(List.of(), List.of("old-only"), "****");
            assertEquals("**** new-only", converter.maskSensitiveData("old-only new-only"));

            SensitiveDataConverter.publishConfiguration(
                    List.of(), List.of("new-only", "sensitive-literal["), "****");
            assertEquals("old-only ****", converter.maskSensitiveData("old-only new-only"));
            ILoggingEvent warning =
                    warningAppender.list.stream()
                            .filter(event -> event.getLevel() == Level.WARN)
                            .findFirst()
                            .orElseThrow();
            assertEquals(
                    "Invalid custom mask pattern: invalid expression ignored",
                    warning.getFormattedMessage());
            assertFalse(warning.getFormattedMessage().contains("sensitive-literal"));
            assertNull(warning.getThrowableProxy());
        } finally {
            logger.detachAppender(warningAppender);
            warningAppender.stop();
            logger.setLevel(previousLevel);
            SensitiveDataConverter.clearCustomPatterns();
        }
    }

    @Test
    void warnsWithoutExposingInvalidProgrammaticPattern() {
        SensitiveDataConverter.clearCustomPatterns();
        Logger logger = (Logger) org.slf4j.LoggerFactory.getLogger(SensitiveDataConverter.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> warningAppender = new ListAppender<>();
        warningAppender.setContext(context);
        warningAppender.start();
        logger.setLevel(Level.WARN);
        logger.addAppender(warningAppender);
        try {
            SensitiveDataConverter.addCustomPattern("sensitive-literal[");
            assertEquals("visible", converter.maskSensitiveData("visible"));

            ILoggingEvent warning =
                    warningAppender.list.stream()
                            .filter(event -> event.getLevel() == Level.WARN)
                            .findFirst()
                            .orElseThrow();
            assertEquals(
                    "Invalid programmatic mask pattern: invalid expression ignored",
                    warning.getFormattedMessage());
            assertFalse(warning.getFormattedMessage().contains("sensitive-literal"));
            assertNull(warning.getThrowableProxy());
        } finally {
            logger.detachAppender(warningAppender);
            warningAppender.stop();
            logger.setLevel(previousLevel);
            SensitiveDataConverter.clearCustomPatterns();
        }
    }

    @Test
    void formatsMessageArgumentsBeforeApplyingFieldMasking() {
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "****");
        Logger logger = context.getLogger("SENSITIVE_FORMATTED_MESSAGE_TEST");
        LoggingEvent event =
                new LoggingEvent(
                        SensitiveDataConverterTest.class.getName(),
                        logger,
                        Level.INFO,
                        "account={} tail={}",
                        null,
                        new Object[] {"alice", "sentinel"});

        assertEquals("account=**** tail=sentinel", converter.convert(event));
    }

    @Test
    void publishesOnlyCompleteAccountOrTokenSnapshotsDuringConcurrentRefresh() throws Exception {
        String message = "account=alice token=secret";
        Set<String> allowedResults = Set.of("account=A token=secret", "account=alice token=B");
        SensitiveDataConverter.publishConfiguration(List.of("account"), List.of(), "A");
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<String> observedResults = new ConcurrentLinkedQueue<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> publisher =
                    executor.submit(
                            () -> {
                                start.await();
                                for (int index = 0; index < 500; index++) {
                                    if (index % 2 == 0) {
                                        SensitiveDataConverter.publishConfiguration(
                                                List.of("token"), List.of(), "B");
                                    } else {
                                        SensitiveDataConverter.publishConfiguration(
                                                List.of("account"), List.of(), "A");
                                    }
                                }
                                return null;
                            });
            Future<?> reader =
                    executor.submit(
                            () -> {
                                start.await();
                                for (int index = 0; index < 500; index++) {
                                    observedResults.add(converter.maskSensitiveData(message));
                                }
                                return null;
                            });
            start.countDown();
            publisher.get(5, TimeUnit.SECONDS);
            reader.get(5, TimeUnit.SECONDS);

            assertFalse(observedResults.isEmpty());
            observedResults.forEach(
                    result ->
                            assertTrue(
                                    allowedResults.contains(result),
                                    "Unexpected snapshot: " + result));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void clearsProgrammaticRegexRulesWithoutLeavingStaleConfiguration() {
        SensitiveDataConverter.publishConfiguration(List.of(), List.of(), "****");
        SensitiveDataConverter.addCustomPattern("alice");
        assertEquals("other=****", converter.maskSensitiveData("other=alice"));

        SensitiveDataConverter.clearCustomPatterns();
        assertEquals("other=alice", converter.maskSensitiveData("other=alice"));
    }

    @Test
    void masksJsonAndPercentEncodedPasswordValues() {
        SensitiveDataConverter.publishConfiguration(List.of("password"), List.of(), "****");

        String json = converter.maskSensitiveData("{\"password\":\"sample=json=value\"}");
        String encoded = converter.maskSensitiveData("%70assword=sample-encoded-value");

        assertEquals("{\"password\":\"****\"}", json);
        assertEquals("%70assword=****", encoded);
    }

    @Test
    void masksPrivateSecretAndAccessKeysButLeavesPublicKeyVisible() {
        SensitiveDataConverter.publishConfiguration(List.of("secret"), List.of(), "****");

        String result =
                converter.maskSensitiveData(
                        "privateKey=sample-private-value secretKey=sample-secret-value "
                                + "accessKey=sample-access-value publicKey=public-information");

        assertFalse(result.contains("sample-private-value"));
        assertFalse(result.contains("sample-secret-value"));
        assertFalse(result.contains("sample-access-value"));
        assertTrue(result.contains("publicKey=public-information"));
    }

    @Test
    void publishesWholeSnapshotToExistingConvertersDuringConcurrentRefresh() throws Exception {
        SensitiveDataConverter first = new SensitiveDataConverter();
        first.setContext(context);
        first.start();
        SensitiveDataConverter second = new SensitiveDataConverter();
        second.setContext(context);
        second.start();
        SensitiveDataConverter.publishConfiguration(List.of("password"), List.of(), "[old]");

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> firstResult =
                    executor.submit(
                            () ->
                                    first.maskSensitiveData(
                                            "password=sample-password token=sample-token"));
            SensitiveDataConverter.publishConfiguration(List.of("token"), List.of(), "[new]");
            Future<String> secondResult =
                    executor.submit(
                            () ->
                                    second.maskSensitiveData(
                                            "password=sample-password token=sample-token"));

            assertTrue(
                    List.of(
                                    "password=[old] token=sample-token",
                                    "password=sample-password token=[new]")
                            .contains(firstResult.get(5, TimeUnit.SECONDS)));
            assertEquals(
                    "password=sample-password token=[new]", secondResult.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void masksEscapedQuotedValueAndPreservesTail() {
        SensitiveDataConverter.publishConfiguration(List.of("password"), List.of(), "****");

        String escapedQuote =
                converter.maskSensitiveData("password=\"secret\\\"still-secret\", tail=sentinel");
        String escapedBackslash =
                converter.maskSensitiveData("password=\"secret\\\\\", tail=sentinel");

        assertEquals("password=\"****\", tail=sentinel", escapedQuote);
        assertEquals("password=\"****\", tail=sentinel", escapedBackslash);
        assertFalse(escapedQuote.contains("secret"));
        assertFalse(escapedBackslash.contains("secret"));
    }

    @Test
    void emptySensitiveFieldDoesNotConsumeFollowingSensitiveKey() {
        SensitiveDataConverter.publishConfiguration(
                List.of("password", "token"), List.of(), "****");

        String colonNext = converter.maskSensitiveData("password= token: abc789");
        String spacedEqualsNext = converter.maskSensitiveData("pwd= token = abc789");
        String quotedNext = converter.maskSensitiveData("password= \"token\": \"abc789\"");
        String jsonNext = converter.maskSensitiveData("password= {\"token\": \"abc789\"}");
        String newlineNext = converter.maskSensitiveData("password=\ntoken=abc789");

        assertFalse(colonNext.contains("abc789"), colonNext);
        assertFalse(spacedEqualsNext.contains("abc789"), spacedEqualsNext);
        assertFalse(quotedNext.contains("abc789"), quotedNext);
        assertFalse(jsonNext.contains("abc789"), jsonNext);
        assertFalse(newlineNext.contains("abc789"), newlineNext);

        assertEquals("password=****", converter.maskSensitiveData("password=abc:def"));
        assertEquals("token: ****", converter.maskSensitiveData("token: dXNlcjpwYXNz=="));
        assertEquals(
                "token: **** status=ok", converter.maskSensitiveData("token: dXNlcjE= status=ok"));
    }

    @Test
    void emailAddressRuleAvoidsQuadraticBacktrackingOnLongTextWithoutAtSign() {
        SensitiveDataConverter.publishConfiguration(List.of("email_address"), List.of(), "****");
        String longPayload = "a".repeat(65_536);

        long startNanos = System.nanoTime();
        String unchanged = converter.maskSensitiveData(longPayload);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertEquals(longPayload, unchanged);
        assertTrue(elapsedMillis < 500, "超长无 @ 文本脱敏耗时过长: " + elapsedMillis + "ms");
        assertEquals(
                "contact **** now", converter.maskSensitiveData("contact alice@example.com now"));
    }
}
