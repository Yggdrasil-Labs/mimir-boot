package com.yggdrasil.labs.rpc.dubbo.support;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;

/**
 * 为 Dubbo Filter 提供 Spring 管理的依赖（静态持有，Dubbo SPI 创建 Filter 时可获取）。
 *
 * <p>每个 Spring ApplicationContext 初始化时发布一个完整快照；同一进程内多个上下文会共享最后一次发布的快照。
 */
public final class RpcDubboSupportHolder {

    private static final Snapshot EMPTY = new Snapshot(null, null, null);
    private static final Object LOCK = new Object();
    private static final List<Snapshot> ACTIVE_SNAPSHOTS = new ArrayList<>();
    private static final AtomicReference<Snapshot> SNAPSHOT = new AtomicReference<>(EMPTY);
    private static final RpcDubboSupportHolder INSTANCE = new RpcDubboSupportHolder();

    private RpcDubboSupportHolder() {}

    /** 返回供 Spring 装配的兼容持有器实例。 */
    public static RpcDubboSupportHolder getInstance() {
        return INSTANCE;
    }

    /** 原子发布同一应用上下文中的完整 RPC 依赖快照。 */
    public static void set(
            RpcHookChain hookChain, RpcTracerBridge tracerBridge, DubboProperties properties) {
        set(hookChain, tracerBridge, properties, null);
    }

    /** 同时发布可选的标准追踪策略，旧调用方仍可使用三个参数的入口；全空参数时重置全局快照。 */
    public static void set(
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            DubboProperties properties,
            RpcTracingStrategy tracingStrategy) {
        synchronized (LOCK) {
            ACTIVE_SNAPSHOTS.clear();
            if (hookChain == null
                    && tracerBridge == null
                    && properties == null
                    && tracingStrategy == null) {
                SNAPSHOT.set(EMPTY);
                return;
            }
            Snapshot snapshot = new Snapshot(hookChain, tracerBridge, properties, tracingStrategy);
            ACTIVE_SNAPSHOTS.add(snapshot);
            SNAPSHOT.set(snapshot);
        }
    }

    /** 发布快照并返回该实例，供上下文关闭时按身份安全清理并回退到前一个仍活跃的上下文。 */
    public static Snapshot publish(
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            DubboProperties properties,
            RpcTracingStrategy tracingStrategy) {
        Snapshot snapshot = new Snapshot(hookChain, tracerBridge, properties, tracingStrategy);
        synchronized (LOCK) {
            ACTIVE_SNAPSHOTS.add(snapshot);
            SNAPSHOT.set(snapshot);
        }
        return snapshot;
    }

    /** 按对象身份移除关闭上下文发布的快照；若栈顶被移除，自动回退到前一个仍活跃的上下文快照。 */
    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按发布时的快照实例身份匹配，避免误伤其他活跃上下文。
    public static void clear(Snapshot expected) {
        if (expected == null) {
            return;
        }
        synchronized (LOCK) {
            for (int index = ACTIVE_SNAPSHOTS.size() - 1; index >= 0; index--) {
                if (ACTIVE_SNAPSHOTS.get(index) == expected) {
                    ACTIVE_SNAPSHOTS.remove(index);
                    break;
                }
            }
            if (SNAPSHOT.get() == expected) {
                SNAPSHOT.set(
                        ACTIVE_SNAPSHOTS.isEmpty()
                                ? EMPTY
                                : ACTIVE_SNAPSHOTS.get(ACTIVE_SNAPSHOTS.size() - 1));
            }
        }
    }

    /** 返回当前发布的依赖快照。 */
    public static Snapshot current() {
        return SNAPSHOT.get();
    }

    /** 返回当前快照中的 Hook 链。 */
    public RpcHookChain getHookChain() {
        return current().hookChain();
    }

    /** 返回当前快照中的追踪桥。 */
    public RpcTracerBridge getTracerBridge() {
        return current().tracerBridge();
    }

    /** 返回当前快照中的 Dubbo 配置。 */
    public DubboProperties getProperties() {
        return current().properties();
    }

    public record Snapshot(
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            DubboProperties properties,
            RpcTracingStrategy tracingStrategy) {
        public Snapshot(
                RpcHookChain hookChain, RpcTracerBridge tracerBridge, DubboProperties properties) {
            this(hookChain, tracerBridge, properties, null);
        }

        /** 仅在协议及传播均启用且已安装标准策略时接管角色。 */
        public boolean tracingEnabled() {
            return tracingStrategy != null
                    && properties != null
                    && properties.isEnabled()
                    && properties.isContextPropagationEnabled();
        }
    }
}
