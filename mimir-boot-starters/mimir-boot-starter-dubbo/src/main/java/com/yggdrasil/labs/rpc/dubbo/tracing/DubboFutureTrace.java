package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** 在同一引用代理调用的入口和集群 Filter 间配对；嵌套调用使用独立槽位并按目标服务、方法名与参数类型签名匹配。 */
public final class DubboFutureTrace implements AutoCloseable {
    private static final Class<?>[] EMPTY_TYPES = new Class<?>[0];
    private static final ThreadLocal<DubboFutureTrace> CURRENT = new ThreadLocal<>();
    private final DubboFutureTrace previous;
    private final String serviceName;
    private final String methodName;
    private final Class<?>[] parameterTypes;
    private final boolean claimable;
    private final AtomicReference<DubboTraceCall> call = new AtomicReference<>();

    private DubboFutureTrace(
            String serviceName, String methodName, Class<?>[] parameterTypes, boolean claimable) {
        this.serviceName = serviceName;
        this.methodName = methodName;
        this.parameterTypes = parameterTypes == null ? null : parameterTypes.clone();
        this.claimable = claimable;
        this.previous = CURRENT.get();
        CURRENT.set(this);
    }

    /** 创建绑定完整方法签名的异步调用槽位，防止同接口重载方法或前置 RPC 错认句柄。 */
    public static DubboFutureTrace enter(
            String serviceName, String methodName, Class<?>[] parameterTypes) {
        return new DubboFutureTrace(
                serviceName,
                methodName,
                parameterTypes == null ? EMPTY_TYPES : parameterTypes,
                true);
    }

    /** 为非 Future 同步代理调用压入屏蔽槽位，防止内层同步调用穿透认领外层异步槽位。 */
    public static DubboFutureTrace enterBarrier() {
        return new DubboFutureTrace(null, null, null, false);
    }

    /** 仅当当前槽位可认领、未被占用且服务名、方法名、参数类型签名全部一致时绑定句柄。 */
    @SuppressWarnings("PMD.CloseResource") // 槽位由引用代理拥有，此处只关联句柄。
    public static boolean claim(
            String serviceName, String methodName, Class<?>[] parameterTypes, DubboTraceCall call) {
        DubboFutureTrace slot = CURRENT.get();
        if (slot == null
                || !slot.claimable
                || !slot.matches(serviceName, methodName, parameterTypes)) {
            return false;
        }
        return slot.call.compareAndSet(null, call);
    }

    private boolean matches(
            String candidateService, String candidateMethod, Class<?>[] candidateTypes) {
        if (serviceName != null && !Objects.equals(serviceName, candidateService)) {
            return false;
        }
        if (methodName != null && !Objects.equals(methodName, candidateMethod)) {
            return false;
        }
        return parameterTypes == null
                || Arrays.equals(
                        parameterTypes, candidateTypes == null ? EMPTY_TYPES : candidateTypes);
    }

    /** 在业务 Future 实际完成的线程提交终态并恢复原线程作用域。 */
    // 作用域仅用于 try-with-resources 自动关闭。
    @SuppressWarnings("PMD.UnusedLocalVariable")
    public void finish(Throwable error) {
        DubboTraceCall claimed = call.get();
        if (claimed != null) {
            try (var scope = claimed.openScope(true)) {
                claimed.finish(error);
            }
        }
    }

    @Override
    public void close() {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }
}
