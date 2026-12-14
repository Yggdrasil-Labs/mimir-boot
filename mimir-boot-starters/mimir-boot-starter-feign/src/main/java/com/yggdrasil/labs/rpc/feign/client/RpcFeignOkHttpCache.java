package com.yggdrasil.labs.rpc.feign.client;

import java.util.concurrent.atomic.AtomicReference;

import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;

import feign.Client;

/** 按策略实例身份缓存 OkHttp 发送适配器；单引用不可变发布且不直接依赖 okhttp3 类型。 */
final class RpcFeignOkHttpCache {
    private final AtomicReference<Entry> cached = new AtomicReference<>();

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按策略实例身份匹配缓存。
    RpcFeignSendingClient resolve(Client original, RpcTracingStrategy activeStrategy) {
        Entry current = cached.get();
        if (current != null && current.strategy() == activeStrategy) {
            return current.transport();
        }
        synchronized (this) {
            current = cached.get();
            if (current != null && current.strategy() == activeStrategy) {
                return current.transport();
            }
            RpcFeignSendingClient created = new RpcFeignOkHttpClient(original, activeStrategy);
            cached.set(new Entry(activeStrategy, created));
            return created;
        }
    }

    private record Entry(RpcTracingStrategy strategy, RpcFeignSendingClient transport) {}
}
