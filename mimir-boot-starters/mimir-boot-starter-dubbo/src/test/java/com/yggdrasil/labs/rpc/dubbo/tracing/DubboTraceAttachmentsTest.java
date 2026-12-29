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

import com.yggdrasil.labs.rpc.dubbo.support.DubboAttachmentSupport;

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

    @Test
    void allowsNullAttachmentWritesAfterTraceHeaderInjection() {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setAttachment("business", "kept");

        DubboTraceAttachments.inject(invocation, Map.of("traceparent", "client"));
        invocation.setAttachment("nullable", null);
        invocation.setObjectAttachment("nullableObj", null);

        assertThat(invocation.getAttachment("traceparent")).isEqualTo("client");
        assertThat(invocation.getObjectAttachments()).containsEntry("nullable", null);
        assertThat(invocation.getObjectAttachments()).containsEntry("nullableObj", null);
    }

    @Test
    void concurrentLocklessIterationRemainsSafeDuringTraceAndContextHeaderUpdates()
            throws Exception {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setAttachment("business", "kept");
        invocation.setAttachment("TraceState", "stale");
        invocation.setAttachment("x-request-id", "initial");

        int workers = 6;
        CountDownLatch ready = new CountDownLatch(workers);
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(workers);
        try {
            List<Future<?>> tasks = new ArrayList<>();
            for (int index = 0; index < workers; index++) {
                int workerId = index;
                tasks.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    assertThat(start.await(5, TimeUnit.SECONDS)).isTrue();
                                    for (int round = 0; round < 50; round++) {
                                        if (workerId % 3 == 0) {
                                            DubboTraceAttachments.inject(
                                                    invocation,
                                                    Map.of("traceparent", "client-" + round));
                                        } else if (workerId % 3 == 1) {
                                            DubboAttachmentSupport.putOrRemoveIgnoreCase(
                                                    invocation, "X-Request-Id", "req-" + round);
                                        } else {
                                            for (Map.Entry<String, Object> entry :
                                                    invocation.getObjectAttachments().entrySet()) {
                                                assertThat(entry.getKey()).isNotNull();
                                            }
                                        }
                                    }
                                    return null;
                                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> task : tasks) {
                task.get(5, TimeUnit.SECONDS);
            }
            invocation.setAttachment("nullable", null);
            assertThat(invocation.getObjectAttachments())
                    .containsEntry("business", "kept")
                    .containsEntry("nullable", null);
            assertThat(invocation.getAttachment("TraceState")).isNull();
            assertThat(invocation.getAttachment("X-Request-Id")).startsWith("req-");
            assertThat(invocation.getAttachment("traceparent")).startsWith("client-");
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentInjectionsAcrossDistinctInvocationsIsolateAttachments() throws Exception {
        int invocationCount = 32;
        List<RpcInvocation> invocations = new ArrayList<>(invocationCount);
        for (int index = 0; index < invocationCount; index++) {
            RpcInvocation invocation = new RpcInvocation();
            invocation.setAttachment("business", "biz-" + index);
            invocation.setAttachment("TraceState", "stale-" + index);
            invocations.add(invocation);
        }

        var executor = Executors.newFixedThreadPool(8);
        try {
            List<CompletableFuture<Void>> futures = new ArrayList<>(invocationCount);
            for (int index = 0; index < invocationCount; index++) {
                int targetIndex = index;
                RpcInvocation invocation = invocations.get(targetIndex);
                futures.add(
                        CompletableFuture.runAsync(
                                () -> {
                                    DubboTraceAttachments.inject(
                                            invocation,
                                            Map.of("traceparent", "trace-" + targetIndex));
                                    DubboAttachmentSupport.putOrRemoveIgnoreCase(
                                            invocation, "X-Request-Id", "req-" + targetIndex);
                                },
                                executor));
            }
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new))
                    .get(5, TimeUnit.SECONDS);

            for (int index = 0; index < invocationCount; index++) {
                RpcInvocation invocation = invocations.get(index);
                assertThat(invocation.getAttachment("business")).isEqualTo("biz-" + index);
                assertThat(invocation.getAttachment("traceparent")).isEqualTo("trace-" + index);
                assertThat(invocation.getAttachment("X-Request-Id")).isEqualTo("req-" + index);
                assertThat(invocation.getAttachment("TraceState")).isNull();
            }
        } finally {
            executor.shutdownNow();
        }
    }
}
