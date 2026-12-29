package com.yggdrasil.labs.nacos.decrypt;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import com.yggdrasil.labs.nacos.config.NacosEncryptProperties;
import com.yggdrasil.labs.nacos.crypto.ConfigCryptoUtils;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * 配置解密处理器测试
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
class ConfigDecryptProcessorTest {

    private NacosEncryptProperties properties;
    private StandardEnvironment environment;
    private String testKey;

    @BeforeEach
    void setUp() {
        properties = new NacosEncryptProperties();
        testKey = ConfigCryptoUtils.generateKey();
        properties.setKey(testKey);
        properties.setEnabled(true);
        properties.setPrefix("ENC");

        environment = new StandardEnvironment();
    }

    @Test
    void testProcessWithEncryptedValue() {
        // 准备加密的配置值
        String plaintext = "secret-password";
        String encrypted = ConfigCryptoUtils.encrypt(plaintext, testKey);
        String encValue = "ENC(" + encrypted + ")";

        // 设置属性源
        Map<String, Object> props = new HashMap<>();
        props.put("database.password", encValue);
        props.put("database.username", "admin"); // 未加密的值

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        // 执行解密
        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        // 验证解密结果
        assertEquals(plaintext, environment.getProperty("database.password"));
        assertEquals("admin", environment.getProperty("database.username"));
    }

    @Test
    void testProcessWithMultipleEncryptedValues() {
        // 准备多个加密的配置值
        String password = ConfigCryptoUtils.encrypt("password123", testKey);
        String apiKey = ConfigCryptoUtils.encrypt("api-key-123", testKey);

        Map<String, Object> props = new HashMap<>();
        props.put("app.database.password", "ENC(" + password + ")");
        props.put("app.api.secret-key", "ENC(" + apiKey + ")");
        props.put("app.name", "MyApp");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        assertEquals("password123", environment.getProperty("app.database.password"));
        assertEquals("api-key-123", environment.getProperty("app.api.secret-key"));
        assertEquals("MyApp", environment.getProperty("app.name"));
    }

    @Test
    void shouldNotOverrideHigherPriorityPlaintextProperty() {
        String encrypted = ConfigCryptoUtils.encrypt("nacos-secret", testKey);
        environment
                .getPropertySources()
                .addLast(
                        new MapPropertySource(
                                "nacos", Map.of("app.secret", "ENC(" + encrypted + ")")));
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "override", Map.of("app.secret", "runtime-override")));

        new ConfigDecryptProcessor(properties).process(environment);

        assertEquals("runtime-override", environment.getProperty("app.secret"));
    }

    @Test
    void testProcessWithDisabled() {
        properties.setEnabled(false);

        Map<String, Object> props = new HashMap<>();
        String encrypted = ConfigCryptoUtils.encrypt("secret", testKey);
        props.put("test.key", "ENC(" + encrypted + ")");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        // 禁用时不应该解密
        String value = environment.getProperty("test.key");
        assertTrue(value.startsWith("ENC("));
    }

    @Test
    void shouldFailWhenEncryptedPropertyHasNoKey() {
        properties.setKey(null);

        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(value)");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);

        assertThrows(IllegalStateException.class, () -> processor.process(environment));
    }

    @Test
    void shouldFailWhenEncryptedPropertyHasEmptyKey() {
        properties.setKey("");

        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(value)");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);

        assertThrows(IllegalStateException.class, () -> processor.process(environment));
    }

    @Test
    void testProcessWithNonEncryptedValues() {
        Map<String, Object> props = new HashMap<>();
        props.put("app.name", "MyApp");
        props.put("app.version", "1.0.0");
        props.put("server.port", "8080");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        // 未加密的值应该保持不变
        assertEquals("MyApp", environment.getProperty("app.name"));
        assertEquals("1.0.0", environment.getProperty("app.version"));
        assertEquals("8080", environment.getProperty("server.port"));
    }

    @Test
    void testProcessWithCaseInsensitiveEnc() {
        String plaintext = "secret";
        String encrypted = ConfigCryptoUtils.encrypt(plaintext, testKey);

        Map<String, Object> props = new HashMap<>();
        props.put("test.key1", "ENC(" + encrypted + ")");
        props.put("test.key2", "enc(" + encrypted + ")"); // 小写
        props.put("test.key3", "Enc(" + encrypted + ")"); // 混合大小写

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        // 所有大小写变体都应该被解密
        assertEquals(plaintext, environment.getProperty("test.key1"));
        assertEquals(plaintext, environment.getProperty("test.key2"));
        assertEquals(plaintext, environment.getProperty("test.key3"));
    }

    @Test
    void shouldFailWhenEncryptedValueIsInvalid() {
        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(invalid-encrypted-value)");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);

        assertThrows(IllegalStateException.class, () -> processor.process(environment));
    }

    @Test
    void shouldFailWhenEncryptedWrapperIsMalformed() {
        environment
                .getPropertySources()
                .addFirst(new MapPropertySource("test", Map.of("test.key", "ENC()")));

        assertThrows(
                IllegalStateException.class,
                () -> new ConfigDecryptProcessor(properties).process(environment));
    }

    @Test
    void shouldDecryptEveryEncryptedSegmentInPropertyValue() {
        String first = ConfigCryptoUtils.encrypt("first", testKey);
        String second = ConfigCryptoUtils.encrypt("second", testKey);
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "test",
                                Map.of(
                                        "test.key",
                                        "jdbc://ENC(" + first + ")/ENC(" + second + ")")));

        new ConfigDecryptProcessor(properties).process(environment);

        assertEquals("jdbc://first/second", environment.getProperty("test.key"));
    }

    @Test
    void testProcessWithInvalidEncryptedValueDoesNotLogCiphertext() {
        String secret = "super-secret";
        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(" + secret + ")");
        environment.getPropertySources().addFirst(new MapPropertySource("test", props));

        Logger logger = (Logger) LoggerFactory.getLogger(ConfigDecryptProcessor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> new ConfigDecryptProcessor(properties).process(environment));

            assertTrue(
                    appender.list.stream()
                            .map(ILoggingEvent::getFormattedMessage)
                            .anyMatch(message -> message.contains("test.key")));
            assertTrue(
                    appender.list.stream()
                            .map(ILoggingEvent::getFormattedMessage)
                            .noneMatch(
                                    message ->
                                            message.contains(secret) || message.contains("ENC(")));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void testProcessWithEncryptedValueDoesNotLogPlaintextOrCiphertextAtDebugLevel() {
        String plaintext = "super-secret";
        String ciphertext = ConfigCryptoUtils.encrypt(plaintext, testKey);
        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(" + ciphertext + ")");
        environment.getPropertySources().addFirst(new MapPropertySource("test", props));

        Logger logger = (Logger) LoggerFactory.getLogger(ConfigDecryptProcessor.class);
        Level previousLevel = logger.getLevel();
        logger.setLevel(Level.DEBUG);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            new ConfigDecryptProcessor(properties).process(environment);

            assertTrue(
                    appender.list.stream()
                            .map(ILoggingEvent::getFormattedMessage)
                            .anyMatch(message -> message.equals("配置项解密成功: test.key")));
            assertTrue(
                    appender.list.stream()
                            .map(ILoggingEvent::getFormattedMessage)
                            .noneMatch(
                                    message ->
                                            message.contains(plaintext)
                                                    || message.contains(ciphertext)));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previousLevel);
            appender.stop();
        }
    }

    @Test
    void testProcessWithCustomPrefix() {
        properties.setPrefix("SECRET");

        String plaintext = "secret-value";
        String encrypted = ConfigCryptoUtils.encrypt(plaintext, testKey);

        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "SECRET(" + encrypted + ")");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        assertEquals(plaintext, environment.getProperty("test.key"));
    }

    @Test
    void shouldRejectLegacyCiphertextDuringConfigurationProcessing() {
        properties.setAlgorithm("AES");

        String plaintext = "test-value";
        String encrypted = ConfigCryptoUtils.encrypt(plaintext, testKey, "AES");

        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(" + encrypted + ")");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);

        assertThrows(IllegalStateException.class, () -> processor.process(environment));
    }

    @Test
    void shouldRejectUnsupportedConfiguredAlgorithm() {
        properties.setAlgorithm("DES");
        String encrypted = ConfigCryptoUtils.encrypt("secret", testKey);
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "test", Map.of("test.key", "ENC(" + encrypted + ")")));

        assertThrows(
                IllegalStateException.class,
                () -> new ConfigDecryptProcessor(properties).process(environment));
    }

    @Test
    void shouldRejectMalformedKeyBeforeDecrypting() {
        String encrypted = ConfigCryptoUtils.encrypt("secret", testKey);
        properties.setKey("not-base64");
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "test", Map.of("test.key", "ENC(" + encrypted + ")")));

        assertThrows(
                IllegalStateException.class,
                () -> new ConfigDecryptProcessor(properties).process(environment));
    }

    @Test
    void testProcessAvoidDuplicateProcessing() {
        String plaintext = "secret";
        String encrypted = ConfigCryptoUtils.encrypt(plaintext, testKey);

        Map<String, Object> props = new HashMap<>();
        props.put("test.key", "ENC(" + encrypted + ")");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);

        // 第一次处理
        processor.process(environment);
        assertEquals(plaintext, environment.getProperty("test.key"));

        // 第二次处理应该被跳过
        processor.process(environment);
        assertEquals(plaintext, environment.getProperty("test.key"));
    }

    @Test
    void testProcessWithMixedContent() {
        // 包含加密和非加密值的混合内容
        String encrypted1 = ConfigCryptoUtils.encrypt("password1", testKey);
        String encrypted2 = ConfigCryptoUtils.encrypt("password2", testKey);

        Map<String, Object> props = new HashMap<>();
        props.put("db1.password", "ENC(" + encrypted1 + ")");
        props.put("db2.password", "ENC(" + encrypted2 + ")");
        props.put("db1.host", "localhost");
        props.put("db2.host", "remote-host");

        MapPropertySource propertySource = new MapPropertySource("test", props);
        environment.getPropertySources().addFirst(propertySource);

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        assertEquals("password1", environment.getProperty("db1.password"));
        assertEquals("password2", environment.getProperty("db2.password"));
        assertEquals("localhost", environment.getProperty("db1.host"));
        assertEquals("remote-host", environment.getProperty("db2.host"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(
            strings = {
                "ENC({VALID})ENC()",
                "ENC()ENC({VALID})",
                "ENC({VALID})ENC(",
                "ENC(unclosed",
                "enc({VALID})Enc()",
                "prefix-ENC({VALID})-ENC(mid"
            })
    void shouldRejectMixedMalformedMarkersWithoutLeakingCiphertext(String template) {
        String valid = ConfigCryptoUtils.encrypt("ok", testKey);
        String value = template.replace("{VALID}", valid);
        environment
                .getPropertySources()
                .addFirst(new MapPropertySource("test", Map.of("test.mixed", value)));

        Logger logger = (Logger) LoggerFactory.getLogger(ConfigDecryptProcessor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
            assertThrows(IllegalStateException.class, () -> processor.process(environment));
            assertTrue(
                    appender.list.stream()
                            .map(ILoggingEvent::getFormattedMessage)
                            .noneMatch(message -> message.contains(valid)));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void shouldRejectMalformedCustomPrefixMarker() {
        properties.setPrefix("SECRET");
        String valid = ConfigCryptoUtils.encrypt("ok", testKey);
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "test", Map.of("test.key", "SECRET(" + valid + ")SECRET(")));

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        assertThrows(IllegalStateException.class, () -> processor.process(environment));
    }

    @Test
    void shouldAllowPlaintextContainingMarkerWithoutRescanning() {
        String encryptedWithMarkerText = ConfigCryptoUtils.encrypt("literal-ENC(abc)", testKey);
        String second = ConfigCryptoUtils.encrypt("tail", testKey);
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "test",
                                Map.of(
                                        "test.key",
                                        "enc("
                                                + encryptedWithMarkerText
                                                + ")/Enc("
                                                + second
                                                + ")")));

        new ConfigDecryptProcessor(properties).process(environment);

        assertEquals("literal-ENC(abc)/tail", environment.getProperty("test.key"));
    }

    @Test
    void shouldPreservePreviousDecryptedOverlayWhenRefreshContainsMalformedMarkerAndRecover() {
        Map<String, Object> raw = new HashMap<>();
        String initial = ConfigCryptoUtils.encrypt("v1-secret", testKey);
        raw.put("app.secret", "ENC(" + initial + ")");
        environment.getPropertySources().addFirst(new MapPropertySource("nacos", raw));

        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);
        assertEquals("v1-secret", environment.getProperty("app.secret"));

        String badMix = "ENC(" + ConfigCryptoUtils.encrypt("v2-partial", testKey) + ")ENC()";
        raw.put("app.secret", badMix);
        assertThrows(IllegalStateException.class, () -> processor.process(environment));
        assertEquals("v1-secret", environment.getProperty("app.secret"));

        String fixed = ConfigCryptoUtils.encrypt("v2-secret", testKey);
        raw.put("app.secret", "ENC(" + fixed + ")");
        processor.process(environment);
        assertEquals("v2-secret", environment.getProperty("app.secret"));
    }

    @Test
    void concurrentReadsNeverObserveRawCiphertextDuringInPlaceOverlayRefresh() throws Exception {
        Map<String, Object> raw = new java.util.concurrent.ConcurrentHashMap<>();
        String first = ConfigCryptoUtils.encrypt("plain-v1", testKey);
        String second = ConfigCryptoUtils.encrypt("plain-v2", testKey);
        raw.put("app.secret", "ENC(" + first + ")");
        environment.getPropertySources().addFirst(new MapPropertySource("nacos-live", raw));
        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);

        java.util.concurrent.atomic.AtomicBoolean running =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicReference<String> leaked =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.ExecutorService executor =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<?> reader =
                    executor.submit(
                            () -> {
                                while (running.get()) {
                                    String value = environment.getProperty("app.secret");
                                    if (value == null || value.startsWith("ENC(")) {
                                        leaked.set(String.valueOf(value));
                                        break;
                                    }
                                }
                            });
            for (int round = 0; round < 50 && leaked.get() == null; round++) {
                raw.put("app.secret", "ENC(" + (round % 2 == 0 ? second : first) + ")");
                processor.process(environment);
            }
            running.set(false);
            reader.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertNull(leaked.get(), "并发读取期间不应观察到未解密密文或 null");
        } finally {
            running.set(false);
            executor.shutdownNow();
        }
    }

    @Test
    void relocatesOverlayBeforeTargetWhenTargetSourceMovesAheadOfExistingOverlay() {
        String first = ConfigCryptoUtils.encrypt("secret-v1", testKey);
        String second = ConfigCryptoUtils.encrypt("secret-v2", testKey);
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "nacos-reordered", Map.of("app.secret", "ENC(" + first + ")")));
        ConfigDecryptProcessor processor = new ConfigDecryptProcessor(properties);
        processor.process(environment);
        assertEquals("secret-v1", environment.getProperty("app.secret"));

        // 模拟外部刷新将目标属性源移除并重新插到既有解密覆盖层之前（优先级反超覆盖层）。
        environment.getPropertySources().remove("nacos-reordered");
        environment
                .getPropertySources()
                .addFirst(
                        new MapPropertySource(
                                "nacos-reordered", Map.of("app.secret", "ENC(" + second + ")")));
        assertTrue(environment.getProperty("app.secret").startsWith("ENC("));

        processor.process(environment);
        assertEquals("secret-v2", environment.getProperty("app.secret"));
    }
}
