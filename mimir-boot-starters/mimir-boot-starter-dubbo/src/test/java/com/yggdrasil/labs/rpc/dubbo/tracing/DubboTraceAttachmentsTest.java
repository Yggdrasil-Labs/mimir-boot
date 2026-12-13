package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DubboTraceAttachmentsTest {
    @Test
    void injectionDoesNotWaitForBusinessInvocationMonitor() {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setAttachment("business", "kept");
        var worker = Executors.newSingleThreadExecutor();
        try {
            synchronized (invocation) {
                CompletableFuture<Void> injection =
                        CompletableFuture.runAsync(
                                () ->
                                        DubboTraceAttachments.inject(
                                                invocation, Map.of("traceparent", "client")),
                                worker);
                assertThat(injection).succeedsWithin(Duration.ofSeconds(5));
            }
            assertThat(invocation.getAttachment("business")).isEqualTo("kept");
            assertThat(invocation.getAttachment("traceparent")).isEqualTo("client");
        } finally {
            worker.shutdownNow();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void concurrentFirstInjectionPreservesEveryHeaderAndBusinessAttachment(boolean nullValue)
            throws Exception {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setAttachment("business", "kept");
        invocation.setAttachment("TraceState", "stale");
        if (nullValue) {
            invocation.setObjectAttachment("nullable-business", null);
        }
        int workers = 8;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(workers);
        try {
            List<Future<?>> injections = new ArrayList<>();
            for (int index = 0; index < workers; index++) {
                String header = "X-Worker-" + index;
                injections.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                                    DubboTraceAttachments.inject(
                                            invocation,
                                            Map.of("traceparent", "client", header, header));
                                    return null;
                                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> injection : injections) {
                injection.get(5, TimeUnit.SECONDS);
            }
            assertThat(invocation.getObjectAttachments()).containsEntry("business", "kept");
            assertThat(invocation.getAttachment("traceparent")).isEqualTo("client");
            assertThat(invocation.getAttachment("TraceState")).isNull();
            for (int index = 0; index < workers; index++) {
                String header = "X-Worker-" + index;
                assertThat(invocation.getAttachment(header)).isEqualTo(header);
            }
            if (nullValue) {
                assertThat(invocation.getObjectAttachments())
                        .containsEntry("nullable-business", null);
            }
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }
}
