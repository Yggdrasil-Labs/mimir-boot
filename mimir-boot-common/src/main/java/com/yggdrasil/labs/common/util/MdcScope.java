package com.yggdrasil.labs.common.util;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.MDC;

/**
 * 受管 SLF4J MDC 作用域，配合 {@code try-with-resources} 自动恢复进入前的键值。
 *
 * <p>仅依赖可选的 {@code slf4j-api}；未引入 SLF4J 的纯模型消费方不受影响。本类只负责指定键的写入与幂等恢复，不管理跨线程快照或 Span 生命周期。
 */
public final class MdcScope implements AutoCloseable {

    private static final MdcScope NOOP = new MdcScope(null, null);

    private final String[] keys;
    private final String[] previousValues;
    private final AtomicBoolean closed = new AtomicBoolean();

    private MdcScope(String[] keys, String[] previousValues) {
        this.keys = keys;
        this.previousValues = previousValues;
    }

    /**
     * 设置单个 MDC 键并在关闭时幂等恢复原值；值为 {@code null} 时移除该键。
     *
     * @param key MDC 键名，不能为空
     * @param value 新值；为 {@code null} 时移除
     * @return 关闭时恢复原值的作用域
     * @throws IllegalArgumentException {@code key} 为 {@code null} 时抛出
     */
    public static MdcScope put(String key, String value) {
        requireKey(key);
        String previous = MDC.get(key);
        applyValue(key, value);
        return new MdcScope(new String[] {key}, new String[] {previous});
    }

    /**
     * 设置两个 MDC 键并在关闭时按逆序幂等恢复原值；任一值为 {@code null} 时移除对应键。
     *
     * <p>若写入第二个键时抛出异常，会先回滚第一个键再向上传播原异常。
     *
     * @param key1 第一个 MDC 键名，不能为空
     * @param value1 第一个键的新值；为 {@code null} 时移除
     * @param key2 第二个 MDC 键名，不能为空
     * @param value2 第二个键的新值；为 {@code null} 时移除
     * @return 关闭时恢复原值的作用域
     * @throws IllegalArgumentException 任一键为 {@code null} 时抛出
     */
    @SuppressWarnings("java:S1181") // 必须捕获 Error 以回滚首个已写入的 MDC 键并原样重抛。
    public static MdcScope put(String key1, String value1, String key2, String value2) {
        requireKey(key1);
        requireKey(key2);
        String previous1 = MDC.get(key1);
        String previous2 = MDC.get(key2);
        applyValue(key1, value1);
        try {
            applyValue(key2, value2);
        } catch (RuntimeException | Error failure) {
            applyValueSafely(key1, previous1, failure);
            throw failure;
        }
        return new MdcScope(new String[] {key1, key2}, new String[] {previous1, previous2});
    }

    /**
     * 移除单个 MDC 键并在关闭时幂等恢复原值。
     *
     * @param key MDC 键名，不能为空
     * @return 关闭时恢复原值的作用域
     * @throws IllegalArgumentException {@code key} 为 {@code null} 时抛出
     */
    public static MdcScope remove(String key) {
        return put(key, null);
    }

    /**
     * 仅捕获指定键的当前值而不修改 MDC；关闭时按逆序恢复这些键。
     *
     * @param keys 需要保护的 MDC 键名列表；为空时返回 {@link #noop()}
     * @return 关闭时恢复原值的作用域
     * @throws IllegalArgumentException {@code keys} 为 {@code null} 或包含 {@code null} 元素时抛出
     */
    public static MdcScope capture(String... keys) {
        if (keys == null) {
            throw new IllegalArgumentException("MDC keys 不能为空");
        }
        if (keys.length == 0) {
            return NOOP;
        }
        String[] copyKeys = new String[keys.length];
        String[] previousValues = new String[keys.length];
        for (int index = 0; index < keys.length; index++) {
            String key = keys[index];
            requireKey(key);
            copyKeys[index] = key;
            previousValues[index] = MDC.get(key);
        }
        return new MdcScope(copyKeys, previousValues);
    }

    /**
     * 在已由 {@link #capture(String...)} 保护的前提下，原地更新当前作用域内的两个 MDC 键。
     *
     * <p>该方法不创建新作用域，调用方须确保外层已捕获这两个键以保证异常与退出恢复。
     *
     * @param key1 第一个 MDC 键名，不能为空
     * @param value1 第一个键的新值；为 {@code null} 时移除
     * @param key2 第二个 MDC 键名，不能为空
     * @param value2 第二个键的新值；为 {@code null} 时移除
     * @throws IllegalStateException 当前作用域已关闭或为 {@link #noop()} 时抛出
     * @throws IllegalArgumentException 任一键为 {@code null} 或未被当前作用域 {@link #capture(String...)} 捕获时抛出
     */
    public void set(String key1, String value1, String key2, String value2) {
        if (keys == null || closed.get()) {
            throw new IllegalStateException("MdcScope 已关闭或为无操作作用域，不能写入 MDC 键");
        }
        requireKey(key1);
        requireKey(key2);
        if (!containsKey(key1) || !containsKey(key2)) {
            throw new IllegalArgumentException("set 仅允许更新当前 MdcScope 已捕获的键");
        }
        applyValue(key1, value1);
        applyValue(key2, value2);
    }

    private boolean containsKey(String target) {
        for (String key : keys) {
            if (key.equals(target)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 返回无操作作用域，便于按条件统一使用 {@code try-with-resources}。
     *
     * @return 无操作作用域单例
     */
    public static MdcScope noop() {
        return NOOP;
    }

    /** 幂等恢复进入作用域前捕获的 MDC 键；重复调用安全无副作用。 */
    // 恢复全部键时必须捕获 Error 并保留首个异常，按对象身份避免 addSuppressed 自引用。
    @SuppressWarnings({"java:S1181", "PMD.CompareObjectsWithEquals"})
    @Override
    public void close() {
        if (keys == null || !closed.compareAndSet(false, true)) {
            return;
        }
        Throwable primaryFailure = null;
        for (int index = keys.length - 1; index >= 0; index--) {
            try {
                applyValue(keys[index], previousValues[index]);
            } catch (RuntimeException | Error failure) {
                if (primaryFailure == null) {
                    primaryFailure = failure;
                } else if (failure != primaryFailure) {
                    primaryFailure.addSuppressed(failure);
                }
            }
        }
        if (primaryFailure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (primaryFailure instanceof Error error) {
            throw error;
        }
    }

    private static void requireKey(String key) {
        if (key == null) {
            throw new IllegalArgumentException("MDC key 不能为空");
        }
    }

    // MdcScope 为全仓受管 MDC 作用域底层实现，仅在此唯一入口执行写入与恢复。
    @SuppressWarnings("PMD.AvoidDirectMdcMutation")
    private static void applyValue(String key, String value) {
        if (value == null) {
            MDC.remove(key);
        } else {
            MDC.put(key, value);
        }
    }

    // 仅在回滚异常不是主异常同一实例时才加入 suppressed，避免自引用；回滚阶段需捕获 Error 而不覆盖主异常。
    @SuppressWarnings({"java:S1181", "PMD.CompareObjectsWithEquals"})
    private static void applyValueSafely(String key, String value, Throwable primary) {
        try {
            applyValue(key, value);
        } catch (RuntimeException | Error rollbackFailure) {
            if (rollbackFailure != primary) {
                primary.addSuppressed(rollbackFailure);
            }
        }
    }
}
