package com.yggdrasil.labs.test.util;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.read.ListAppender;

/**
 * LogTestUtils 测试
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
class LogTestUtilsTest {

    private static final String TEST_LOGGER_NAME = "test.logger";
    private ListAppender<ILoggingEvent> appender;
    private Logger logger;

    @BeforeEach
    void setUp() {
        appender = LogTestUtils.setupLogger(TEST_LOGGER_NAME);
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        logger = context.getLogger(TEST_LOGGER_NAME);
    }

    @AfterEach
    void tearDown() {
        LogTestUtils.cleanupLogger(logger, appender);
    }

    @Test
    void testSetupLogger() {
        assertNotNull(appender, "ListAppender 不应为 null");
        assertNotNull(logger, "Logger 不应为 null");
        assertEquals(Level.TRACE, logger.getLevel(), "日志级别应为 TRACE");
        assertFalse(logger.isAdditive(), "Logger 不应是 additive");
    }

    @Test
    void testCleanupLogger_WithLoggerName() {
        ListAppender<ILoggingEvent> testAppender = LogTestUtils.setupLogger("test.cleanup");
        assertNotNull(testAppender);

        LogTestUtils.cleanupLogger("test.cleanup", testAppender);

        // 验证清理后可以重新设置
        ListAppender<ILoggingEvent> newAppender = LogTestUtils.setupLogger("test.cleanup");
        assertNotNull(newAppender);
        LogTestUtils.cleanupLogger("test.cleanup", newAppender);
    }

    @Test
    void cleanupLogger_restoresLoggerLevelAndAdditivity() {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger restoreLogger = context.getLogger("test.restore");
        Level originalLevel = restoreLogger.getLevel();
        boolean originalAdditivity = restoreLogger.isAdditive();
        try {
            restoreLogger.setLevel(Level.WARN);
            restoreLogger.setAdditive(true);

            ListAppender<ILoggingEvent> restoreAppender = LogTestUtils.setupLogger("test.restore");

            LogTestUtils.cleanupLogger(restoreLogger, restoreAppender);

            assertEquals(Level.WARN, restoreLogger.getLevel());
            assertTrue(restoreLogger.isAdditive());
        } finally {
            restoreLogger.setLevel(originalLevel);
            restoreLogger.setAdditive(originalAdditivity);
        }
    }

    @Test
    void testCleanupLogger_WithNullAppender() {
        // 不应抛出异常
        assertDoesNotThrow(
                () -> {
                    LogTestUtils.cleanupLogger(logger, null);
                    LogTestUtils.cleanupLogger("test.logger", null);
                });
    }

    @Test
    void testCleanupLogger_WithNullLogger() {
        ListAppender<ILoggingEvent> testAppender = LogTestUtils.setupLogger("test.null.logger");
        assertDoesNotThrow(
                () -> {
                    LogTestUtils.cleanupLogger((Logger) null, testAppender);
                });
        LogTestUtils.cleanupLogger("test.null.logger", testAppender);
    }

    @Test
    void testAssertLogLevel_Success() {
        logger.info("Test message");

        assertDoesNotThrow(
                () -> {
                    LogTestUtils.assertLogLevel(appender, 0, Level.INFO);
                });
    }

    @Test
    void testAssertLogLevel_Failure() {
        logger.info("Test message");

        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogLevel(appender, 0, Level.ERROR);
                },
                "日志级别不匹配应抛出异常");
    }

    @Test
    void testAssertLogLevel_WithDifferentLevels() {
        logger.trace("Trace message");
        logger.debug("Debug message");
        logger.info("Info message");
        logger.warn("Warn message");
        logger.error("Error message");

        LogTestUtils.assertLogLevel(appender, 0, Level.TRACE);
        LogTestUtils.assertLogLevel(appender, 1, Level.DEBUG);
        LogTestUtils.assertLogLevel(appender, 2, Level.INFO);
        LogTestUtils.assertLogLevel(appender, 3, Level.WARN);
        LogTestUtils.assertLogLevel(appender, 4, Level.ERROR);
    }

    @Test
    void testAssertLogLevel_NullAppender() {
        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogLevel(null, 0, Level.INFO);
                },
                "null appender 应抛出异常");
    }

    @Test
    void testAssertLogLevel_IndexOutOfRange() {
        logger.info("Test message");

        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogLevel(appender, 1, Level.INFO);
                },
                "索引超出范围应抛出异常");
    }

    @Test
    void testAssertLogContains_Success() {
        logger.info("Test message with Status=[200]");

        assertDoesNotThrow(
                () -> {
                    LogTestUtils.assertLogContains(appender, 0, "Status=[200]");
                    LogTestUtils.assertLogContains(appender, 0, "Test message");
                });
    }

    @Test
    void testAssertLogContains_Failure() {
        logger.info("Test message");

        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogContains(appender, 0, "Not found");
                },
                "日志不包含指定文本应抛出异常");
    }

    @Test
    void testAssertLogContains_NullAppender() {
        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogContains(null, 0, "test");
                },
                "null appender 应抛出异常");
    }

    @Test
    void testAssertLogContains_IndexOutOfRange() {
        logger.info("Test message");

        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogContains(appender, 1, "test");
                },
                "索引超出范围应抛出异常");
    }

    @Test
    void testAssertLogStatus_Success() {
        logger.info("Request completed with Status=[200]");

        assertDoesNotThrow(
                () -> {
                    LogTestUtils.assertLogStatus(appender, 0, 200);
                });
    }

    @Test
    void testAssertLogStatus_Failure() {
        logger.info("Request completed with Status=[200]");

        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.assertLogStatus(appender, 0, 404);
                },
                "状态码不匹配应抛出异常");
    }

    @Test
    void testAssertLogStatus_WithDifferentStatusCodes() {
        logger.info("Status=[200]");
        logger.warn("Status=[404]");
        logger.error("Status=[500]");

        LogTestUtils.assertLogStatus(appender, 0, 200);
        LogTestUtils.assertLogStatus(appender, 1, 404);
        LogTestUtils.assertLogStatus(appender, 2, 500);
    }

    @Test
    void testGetLogEvent_Success() {
        logger.info("Test message");

        ILoggingEvent event = LogTestUtils.getLogEvent(appender, 0);

        assertNotNull(event, "日志事件不应为 null");
        assertEquals(Level.INFO, event.getLevel());
        assertTrue(event.getFormattedMessage().contains("Test message"));
    }

    @Test
    void testGetLogEvent_NullAppender() {
        assertThrows(
                AssertionError.class,
                () -> {
                    LogTestUtils.getLogEvent(null, 0);
                },
                "null appender 应抛出异常");
    }

    @Test
    void testGetLogEvent_IndexOutOfRange() {
        logger.info("Test message");

        AssertionError error =
                assertThrows(
                        AssertionError.class,
                        () -> {
                            LogTestUtils.getLogEvent(appender, 1);
                        },
                        "索引超出范围应抛出异常");

        assertEquals("日志索引超出范围: 1 >= 1", error.getMessage());
    }

    @Test
    void testGetLogEvent_NegativeIndex() {
        logger.info("Test message");
        logger.info("Second message");
        logger.info("Third message");

        AssertionError error =
                assertThrows(
                        AssertionError.class,
                        () -> LogTestUtils.getLogEvent(appender, -1),
                        "负索引应抛出 AssertionError");

        assertTrue(error.getMessage().contains("-1"), "诊断信息应包含实际索引");
        assertTrue(error.getMessage().contains("3"), "诊断信息应包含日志数量");
    }

    @Test
    void testGetLogEvent_EmptyAppender() {
        AssertionError error =
                assertThrows(
                        AssertionError.class,
                        () -> LogTestUtils.getLogEvent(appender, 0),
                        "空日志列表访问应抛出 AssertionError");

        assertEquals("日志索引超出范围: 0 >= 0", error.getMessage());
    }

    @Test
    void testMultipleLogs() {
        logger.info("First message");
        logger.warn("Second message");
        logger.error("Third message");

        assertEquals(3, appender.list.size(), "应有 3 条日志");

        LogTestUtils.assertLogLevel(appender, 0, Level.INFO);
        LogTestUtils.assertLogContains(appender, 0, "First");

        LogTestUtils.assertLogLevel(appender, 1, Level.WARN);
        LogTestUtils.assertLogContains(appender, 1, "Second");

        LogTestUtils.assertLogLevel(appender, 2, Level.ERROR);
        LogTestUtils.assertLogContains(appender, 2, "Third");
    }

    @Test
    void nestedCaptureRestoresStateOnLifoCleanup() {
        Logger target = prepareLogger("test.nested.lifo", Level.WARN, true);
        try {
            ListAppender<ILoggingEvent> outer = LogTestUtils.setupLogger(target.getName());
            ListAppender<ILoggingEvent> inner = LogTestUtils.setupLogger(target.getName());

            LogTestUtils.cleanupLogger(target, inner);
            assertEquals(Level.TRACE, target.getLevel());
            assertFalse(target.isAdditive());
            target.trace("outer-only-trace");
            assertEquals(1, LogTestUtils.getLogSize(outer));
            LogTestUtils.assertLogContains(outer, 0, "outer-only-trace");

            LogTestUtils.cleanupLogger(target, outer);
            assertLoggerRestored(target, Level.WARN, true);
        } finally {
            resetLogger(target, null, true);
        }
    }

    @Test
    void nestedCaptureRestoresStateOnFifoCleanup() {
        Logger target = prepareLogger("test.nested.fifo", Level.WARN, true);
        try {
            ListAppender<ILoggingEvent> first = LogTestUtils.setupLogger(target.getName());
            ListAppender<ILoggingEvent> second = LogTestUtils.setupLogger(target.getName());

            LogTestUtils.cleanupLogger(target, first);
            assertEquals(Level.TRACE, target.getLevel());
            assertFalse(target.isAdditive());
            target.trace("second-only-trace");
            assertEquals(1, LogTestUtils.getLogSize(second));
            LogTestUtils.assertLogContains(second, 0, "second-only-trace");

            LogTestUtils.cleanupLogger(target, second);
            assertLoggerRestored(target, Level.WARN, true);
        } finally {
            resetLogger(target, null, true);
        }
    }

    @Test
    void duplicateCleanupIsIdempotentAndRestoresNullLevel() {
        Logger target = prepareLogger("test.nested.idempotent", null, true);
        try {
            ListAppender<ILoggingEvent> first = LogTestUtils.setupLogger(target.getName());
            LogTestUtils.cleanupLogger(target, first);
            assertLoggerRestored(target, null, true);

            ListAppender<ILoggingEvent> second = LogTestUtils.setupLogger(target.getName());
            LogTestUtils.cleanupLogger(target, first);
            assertEquals(Level.TRACE, target.getLevel());
            assertFalse(target.isAdditive());
            target.trace("still-active");
            assertEquals(1, LogTestUtils.getLogSize(second));

            LogTestUtils.cleanupLogger(target, second);
            assertLoggerRestored(target, null, true);
        } finally {
            resetLogger(target, null, true);
        }
    }

    @Test
    void exceptionDuringInnerCaptureDoesNotCorruptOuterOrOriginalState() {
        Logger target = prepareLogger("test.nested.exception", Level.INFO, true);
        ListAppender<ILoggingEvent> outer = LogTestUtils.setupLogger(target.getName());
        try {
            RuntimeException thrown =
                    assertThrows(RuntimeException.class, () -> runFailingInnerCapture(target));
            assertEquals("boom", thrown.getMessage());
            assertEquals(Level.TRACE, target.getLevel());
            target.trace("after-exception");
            assertEquals(1, LogTestUtils.getLogSize(outer));
        } finally {
            LogTestUtils.cleanupLogger(target, outer);
        }
        assertLoggerRestored(target, Level.INFO, true);
        resetLogger(target, null, true);
    }

    private static void runFailingInnerCapture(Logger target) {
        ListAppender<ILoggingEvent> inner = LogTestUtils.setupLogger(target.getName());
        try {
            throw new IllegalStateException("boom");
        } finally {
            LogTestUtils.cleanupLogger(target, inner);
        }
    }

    @Test
    void concurrentCaptureAndCleanupRestoresOriginalStateWithoutLeaks() throws Exception {
        Logger target = prepareLogger("test.nested.concurrent", Level.ERROR, true);
        int threads = 6;
        int rounds = 20;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < threads; i++) {
                int id = i;
                futures.add(
                        executor.submit(
                                () -> {
                                    ready.countDown();
                                    start.await();
                                    for (int round = 0; round < rounds; round++) {
                                        ListAppender<ILoggingEvent> local =
                                                LogTestUtils.setupLogger(target.getName());
                                        try {
                                            target.trace("worker-" + id + "-round-" + round);
                                        } finally {
                                            LogTestUtils.cleanupLogger(target, local);
                                        }
                                    }
                                    return null;
                                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (Future<?> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
            assertLoggerRestored(target, Level.ERROR, true);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
            resetLogger(target, null, true);
        }
    }

    private static Logger prepareLogger(String name, Level level, boolean additive) {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger target = context.getLogger(name);
        target.setLevel(level);
        target.setAdditive(additive);
        return target;
    }

    private static void resetLogger(Logger target, Level level, boolean additive) {
        target.detachAndStopAllAppenders();
        target.setLevel(level);
        target.setAdditive(additive);
    }

    private static void assertLoggerRestored(
            Logger target, Level expectedLevel, boolean expectedAdditive) {
        assertEquals(expectedLevel, target.getLevel());
        assertEquals(expectedAdditive, target.isAdditive());
        Iterator<Appender<ILoggingEvent>> iterator = target.iteratorForAppenders();
        assertFalse(iterator.hasNext(), "清理完成后不应残留任何 appender");
    }

    @Test
    void cleanupLoggerSingleArgAndNullNameAndCleanupAllRestoreState() {
        Logger singleTarget = prepareLogger("test.cleanup.single", Level.WARN, true);
        Logger nullNameTarget = prepareLogger("test.cleanup.nullname", Level.ERROR, true);
        Logger leakTarget = prepareLogger("test.cleanup.all", Level.INFO, true);
        try {
            ListAppender<ILoggingEvent> singleAppender =
                    LogTestUtils.setupLogger("test.cleanup.single");
            LogTestUtils.cleanupLogger(singleAppender);
            assertLoggerRestored(singleTarget, Level.WARN, true);

            ListAppender<ILoggingEvent> nullNameAppender =
                    LogTestUtils.setupLogger("test.cleanup.nullname");
            LogTestUtils.cleanupLogger((String) null, nullNameAppender);
            assertLoggerRestored(nullNameTarget, Level.ERROR, true);

            LogTestUtils.setupLogger("test.cleanup.all");
            TestUtils.cleanupTestEnvironment();
            assertLoggerRestored(leakTarget, Level.INFO, true);
        } finally {
            resetLogger(singleTarget, null, true);
            resetLogger(nullNameTarget, null, true);
            resetLogger(leakTarget, null, true);
        }
    }
}
