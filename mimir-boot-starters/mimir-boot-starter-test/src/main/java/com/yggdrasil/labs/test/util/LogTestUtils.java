package com.yggdrasil.labs.test.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * 日志测试工具类
 *
 * <p>提供日志测试的常用工具方法，简化 Logback 日志测试的设置和验证。
 *
 * <p>使用示例：
 *
 * <pre>{@code
 * // 设置日志记录器
 * ListAppender<ILoggingEvent> appender = LogTestUtils.setupLogger("access.log");
 *
 * // 验证日志
 * LogTestUtils.assertLogLevel(appender, 0, Level.INFO);
 * LogTestUtils.assertLogContains(appender, 0, "Status=[200]");
 *
 * // 清理
 * LogTestUtils.cleanupLogger(appender);
 * }</pre>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
public final class LogTestUtils {

    private static final String NULL_APPENDER_MESSAGE = "ListAppender 或日志列表为 null";
    private static final Object STATE_LOCK = new Object();
    private static final Map<Logger, LoggerCaptureState> LOGGER_STATES = new IdentityHashMap<>();
    private static final Map<ListAppender<ILoggingEvent>, Logger> APPENDER_LOGGERS =
            new IdentityHashMap<>();

    private LogTestUtils() {
        // 工具类，禁止实例化
    }

    /**
     * 设置日志记录器并返回 ListAppender
     *
     * @param loggerName 日志记录器名称
     * @return ListAppender 实例
     */
    public static ListAppender<ILoggingEvent> setupLogger(String loggerName) {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger logger = context.getLogger(loggerName);

        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.setContext(context);
        appender.start();
        synchronized (STATE_LOCK) {
            LoggerCaptureState state =
                    LOGGER_STATES.computeIfAbsent(
                            logger,
                            target ->
                                    new LoggerCaptureState(target.getLevel(), target.isAdditive()));
            state.add(appender);
            APPENDER_LOGGERS.put(appender, logger);
            logger.addAppender(appender);
            logger.setLevel(Level.TRACE);
            logger.setAdditive(false);
        }

        return appender;
    }

    /**
     * 清理日志记录器（根据已追踪的 ListAppender 自动定位对应 Logger）。
     *
     * @param appender ListAppender 实例
     */
    public static void cleanupLogger(ListAppender<ILoggingEvent> appender) {
        cleanupLogger((Logger) null, appender);
    }

    /**
     * 清理日志记录器
     *
     * @param loggerName 日志记录器名称
     * @param appender ListAppender 实例
     */
    public static void cleanupLogger(String loggerName, ListAppender<ILoggingEvent> appender) {
        if (appender == null) {
            return;
        }
        if (loggerName == null) {
            cleanupLogger((Logger) null, appender);
            return;
        }
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        Logger logger = context.getLogger(loggerName);
        cleanupLogger(logger, appender);
    }

    /**
     * 清理日志记录器（使用 Logger 实例）
     *
     * @param logger Logger 实例
     * @param appender ListAppender 实例
     */
    public static void cleanupLogger(Logger logger, ListAppender<ILoggingEvent> appender) {
        if (appender == null) {
            return;
        }
        synchronized (STATE_LOCK) {
            Logger trackedLogger = APPENDER_LOGGERS.remove(appender);
            if (logger != null) {
                logger.detachAppender(appender);
            }
            if (trackedLogger != null) {
                trackedLogger.detachAppender(appender);
                LoggerCaptureState state = LOGGER_STATES.get(trackedLogger);
                if (state != null) {
                    state.remove(appender);
                    if (state.isEmpty()) {
                        LOGGER_STATES.remove(trackedLogger);
                        state.restore(trackedLogger);
                    }
                }
            }
        }
        withAppenderLock(
                appender,
                () -> {
                    appender.stop();
                    if (appender.list != null) {
                        appender.list.clear();
                    }
                    return null;
                });
    }

    /** 清理当前 JVM 中所有尚未卸载的日志捕获器并恢复对应 Logger 的原始状态。 */
    public static void cleanupAll() {
        List<ListAppender<ILoggingEvent>> active;
        synchronized (STATE_LOCK) {
            if (APPENDER_LOGGERS.isEmpty()) {
                return;
            }
            active = new ArrayList<>(APPENDER_LOGGERS.keySet());
        }
        for (ListAppender<ILoggingEvent> appender : active) {
            cleanupLogger(appender);
        }
    }

    /**
     * 验证 appender 和索引的有效性
     *
     * @param appender ListAppender 实例
     * @param index 日志索引
     * @return 日志事件
     * @throws AssertionError 如果 appender 或索引无效
     */
    private static ILoggingEvent validateAndGetEvent(
            ListAppender<ILoggingEvent> appender, int index) {
        if (appender == null) {
            throw new AssertionError(NULL_APPENDER_MESSAGE);
        }
        return withAppenderLock(
                appender,
                () -> {
                    if (appender.list == null) {
                        throw new AssertionError(NULL_APPENDER_MESSAGE);
                    }
                    int logCount = appender.list.size();
                    if (index < 0) {
                        throw new AssertionError("日志索引超出范围: index=" + index + ", 日志数量=" + logCount);
                    }
                    if (index >= logCount) {
                        throw new AssertionError("日志索引超出范围: " + index + " >= " + logCount);
                    }
                    return appender.list.get(index);
                });
    }

    /**
     * 断言日志级别
     *
     * @param appender ListAppender 实例
     * @param index 日志索引
     * @param expectedLevel 期望的日志级别
     * @throws AssertionError 如果日志级别不匹配
     */
    public static void assertLogLevel(
            ListAppender<ILoggingEvent> appender, int index, Level expectedLevel) {
        AssertUtils.assertLogLevel(validateAndGetEvent(appender, index), expectedLevel);
    }

    /**
     * 断言日志包含指定文本
     *
     * @param appender ListAppender 实例
     * @param index 日志索引
     * @param expectedText 期望包含的文本
     * @throws AssertionError 如果日志不包含指定文本
     */
    public static void assertLogContains(
            ListAppender<ILoggingEvent> appender, int index, String expectedText) {
        AssertUtils.assertLogContains(validateAndGetEvent(appender, index), expectedText);
    }

    /**
     * 断言日志状态码
     *
     * @param appender ListAppender 实例
     * @param index 日志索引
     * @param expectedStatus 期望的 HTTP 状态码
     * @throws AssertionError 如果日志不包含指定状态码
     */
    public static void assertLogStatus(
            ListAppender<ILoggingEvent> appender, int index, int expectedStatus) {
        assertLogContains(appender, index, "Status=[" + expectedStatus + "]");
    }

    /**
     * 获取日志事件
     *
     * @param appender ListAppender 实例
     * @param index 日志索引
     * @return 日志事件
     * @throws AssertionError 如果索引超出范围
     */
    public static ILoggingEvent getLogEvent(ListAppender<ILoggingEvent> appender, int index) {
        return validateAndGetEvent(appender, index);
    }

    /**
     * 获取已捕获的日志数量。
     *
     * <p>ListAppender 的事件列表访问集中在此 Logback 适配边界，通用断言工具不依赖其内部字段。
     *
     * @param appender ListAppender 实例
     * @return 已捕获的日志数量
     */
    public static int getLogSize(ListAppender<ILoggingEvent> appender) {
        if (appender == null) {
            throw new AssertionError(NULL_APPENDER_MESSAGE);
        }
        return withAppenderLock(
                appender,
                () -> {
                    if (appender.list == null) {
                        throw new AssertionError(NULL_APPENDER_MESSAGE);
                    }
                    return appender.list.size();
                });
    }

    // Logback AppenderBase.doAppend 在 ListAppender 实例本身加锁，读写或清空其内部 list 必须复用同一监视器。
    @SuppressWarnings({"PMD.AvoidParameterMonitor", "java:S2445"})
    private static <T> T withAppenderLock(
            ListAppender<ILoggingEvent> appender, Supplier<T> action) {
        synchronized (appender) {
            return action.get();
        }
    }

    private static final class LoggerCaptureState {
        private final Level originalLevel;
        private final boolean originalAdditive;
        private final Set<ListAppender<ILoggingEvent>> activeAppenders =
                Collections.newSetFromMap(new IdentityHashMap<>());

        private LoggerCaptureState(Level originalLevel, boolean originalAdditive) {
            this.originalLevel = originalLevel;
            this.originalAdditive = originalAdditive;
        }

        private void add(ListAppender<ILoggingEvent> appender) {
            activeAppenders.add(appender);
        }

        private void remove(ListAppender<ILoggingEvent> appender) {
            activeAppenders.remove(appender);
        }

        private boolean isEmpty() {
            return activeAppenders.isEmpty();
        }

        private void restore(Logger logger) {
            logger.setLevel(originalLevel);
            logger.setAdditive(originalAdditive);
        }
    }
}
