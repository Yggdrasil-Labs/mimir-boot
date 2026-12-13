package com.yggdrasil.labs.rpc.feign.client;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.core.Ordered;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Capability;
import feign.Client;

/** 为 Feign 最终选定的 HTTP 客户端附加 RPC 调用能力。 */
public class RpcFeignCapability implements Capability, Ordered {

    private final RpcHookChain hookChain;
    private final RpcTracerBridge tracerBridge;
    private final FeignProperties properties;
    private final AtomicReference<RpcTracingStrategy> tracingStrategy;

    public RpcFeignCapability(
            RpcHookChain hookChain, RpcTracerBridge tracerBridge, FeignProperties properties) {
        this(hookChain, tracerBridge, properties, null);
    }

    public RpcFeignCapability(
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            FeignProperties properties,
            RpcTracingStrategy tracingStrategy) {
        this.hookChain = hookChain;
        this.tracerBridge = tracerBridge;
        this.properties = properties;
        this.tracingStrategy = new AtomicReference<>(tracingStrategy);
    }

    @Override
    public int getOrder() {
        // 仅真实追踪需要在其他 Capability 包装前定位发送边界；关闭时保留原治理顺序。
        return isTracingEnabled() ? Ordered.HIGHEST_PRECEDENCE : Ordered.LOWEST_PRECEDENCE;
    }

    /** 在 Spring Bean 初始化时补齐旧构造入口的策略，保留应用已显式提供的策略。 */
    public void initializeTracingStrategy(RpcTracingStrategy strategy) {
        tracingStrategy.compareAndSet(null, strategy);
    }

    @Override
    public Client enrich(Client client) {
        if (RpcFeignClient.isTracedSubclass(client)) {
            return client;
        }
        if (client instanceof RpcFeignClient rpcClient) {
            return isTracingEnabled()
                    ? rpcClient.withTracingStrategy(tracingStrategy.get())
                    : rpcClient;
        }
        if (isTracingEnabled()) {
            if (!RpcFeignTransportClients.allowsTracing(client)) {
                return client;
            }
            Client traced = traceTransport(client);
            // 治理与旧桥仍包住原调用一次；只有角色追踪进入负载均衡重试循环。
            return new RpcFeignClient(
                    (RpcFeignSendingClient) traced::execute,
                    hookChain,
                    tracerBridge,
                    properties,
                    tracingStrategy.get());
        }
        return new RpcFeignClient(client, hookChain, tracerBridge, properties);
    }

    /** 只装饰发送委托，调用方负责保留当前层的 Hook、Bridge 与实例开关。 */
    Client traceTransport(Client client) {
        return RpcFeignTransportClients.decorate(
                client,
                transport -> {
                    if (transport instanceof RpcFeignClient rpcTransport) {
                        return rpcTransport.withTracingStrategy(tracingStrategy.get());
                    }
                    if (transport instanceof RpcFeignSendingClient) {
                        return transport;
                    }
                    if (RpcFeignOptionalTypes.isOkHttpClient(transport)) {
                        return new RpcFeignOkHttpClient(transport, tracingStrategy.get());
                    }
                    RpcFeignTransportClients.checkTransport(transport);
                    return new RpcFeignClient(
                            transport,
                            new RpcHookChain(List.of()),
                            new NoopRpcTracerBridge(),
                            properties,
                            tracingStrategy.get());
                });
    }

    /** 判断该能力是否实际拥有已启用的协议追踪，供观察接管核对所有权。 */
    public boolean isTracingEnabled() {
        return tracingStrategy.get() != null
                && properties.isEnabled()
                && properties.isContextPropagationEnabled();
    }
}
