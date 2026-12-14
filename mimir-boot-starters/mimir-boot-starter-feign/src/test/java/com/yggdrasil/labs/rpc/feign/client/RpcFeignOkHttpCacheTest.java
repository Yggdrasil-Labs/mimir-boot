package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import feign.Client;

class RpcFeignOkHttpCacheTest {

    @Test
    void concurrentLookupsShareTransportAndStrategyChangeReplacesSingleEntry() throws Exception {
        okhttp3.OkHttpClient http =
                new okhttp3.OkHttpClient.Builder()
                        .retryOnConnectionFailure(false)
                        .followRedirects(false)
                        .followSslRedirects(false)
                        .build();
        Client original = new feign.okhttp.OkHttpClient(http);
        RpcFeignOkHttpCache cache = new RpcFeignOkHttpCache();
        RpcFeignTracingTest.RecordingStrategy first = new RpcFeignTracingTest.RecordingStrategy();
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            CyclicBarrier ready = new CyclicBarrier(4);
            List<Future<RpcFeignSendingClient>> results = new ArrayList<>();
            for (int index = 0; index < 4; index++) {
                results.add(
                        executor.submit(
                                () -> {
                                    ready.await(10, TimeUnit.SECONDS);
                                    return cache.resolve(original, first);
                                }));
            }
            RpcFeignSendingClient cached = results.get(0).get(10, TimeUnit.SECONDS);
            for (Future<RpcFeignSendingClient> result : results) {
                assertThat(result.get(10, TimeUnit.SECONDS)).isSameAs(cached);
            }
            assertThat(cache.resolve(original, first)).isSameAs(cached);

            RpcFeignTracingTest.RecordingStrategy second =
                    new RpcFeignTracingTest.RecordingStrategy();
            RpcFeignSendingClient replaced = cache.resolve(original, second);
            assertThat(replaced).isNotSameAs(cached);
            assertThat(cache.resolve(original, second)).isSameAs(replaced);
            assertThat(cache.resolve(original, first)).isNotSameAs(cached).isNotSameAs(replaced);
        } finally {
            executor.shutdownNow();
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }
}
