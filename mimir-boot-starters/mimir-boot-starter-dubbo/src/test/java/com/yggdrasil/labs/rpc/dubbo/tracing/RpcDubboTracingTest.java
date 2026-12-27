package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.ProxyFactory;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.yggdrasil.labs.rpc.core.config.RpcCoreAutoConfiguration;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.dubbo.config.DubboAutoConfiguration;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.filter.RpcDubboClusterFilter;
import com.yggdrasil.labs.rpc.dubbo.filter.RpcDubboFilter;
import com.yggdrasil.labs.rpc.dubbo.filter.RpcDubboProviderTracingFilter;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

class RpcDubboTracingTest {
    @AfterEach
    void clearHolder() {
        RpcDubboSupportHolder.set(null, null, null);
    }

    @Test
    void providerStartsAndFinishesOneServerCall() {
        RecordingStrategy strategy = new RecordingStrategy();
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                RpcCoreAutoConfiguration.class, DubboAutoConfiguration.class))
                .withPropertyValues("mimir.boot.tracing.enabled=true")
                .withBean(RpcTracingStrategy.class, () -> strategy)
                .run(
                        context -> {
                            Invoker<?> invoker = mock(Invoker.class);
                            when(invoker.getUrl())
                                    .thenReturn(
                                            URL.valueOf(
                                                    "dubbo://localhost:20880/test?side=provider"));
                            when(invoker.getInterface()).thenAnswer(ignored -> Runnable.class);
                            RpcInvocation invocation = new RpcInvocation();
                            invocation.setMethodName("run");
                            invocation.setAttachment("traceparent", "remote-parent");
                            when(invoker.invoke(invocation)).thenReturn(new AppResponse("ok"));
                            assertThat(invokeProvider(invoker, invocation).getValue())
                                    .isEqualTo("ok");
                            assertThat(strategy.servers).hasSize(1);
                            assertThat(strategy.servers.get(0).results).hasSize(1);
                            assertThat(strategy.servers.get(0).results.get(0).isSuccess()).isTrue();
                            assertThat(strategy.active.get()).isNull();
                        });
    }

    @Test
    void globalSwitchKeepsExplicitStrategyInactive() {
        RecordingStrategy strategy = new RecordingStrategy();
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                RpcCoreAutoConfiguration.class, DubboAutoConfiguration.class))
                .withBean(RpcTracingStrategy.class, () -> strategy)
                .run(
                        context ->
                                assertThat(RpcDubboSupportHolder.current().tracingEnabled())
                                        .isFalse());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"1,true", "yes,true", "0,false"})
    void tracingSwitchUsesSpringBinderBooleanSemantics(String rawValue, boolean expectedEnabled) {
        RecordingStrategy strategy = new RecordingStrategy();
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                RpcCoreAutoConfiguration.class,
                                DubboAutoConfiguration.class,
                                com.yggdrasil.labs.rpc.dubbo.config
                                        .DubboTracingRegistryConfiguration.class))
                .withPropertyValues("mimir.boot.tracing.enabled=" + rawValue)
                .withBean(RpcTracingStrategy.class, () -> strategy)
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(RpcDubboSupportHolder.current().tracingEnabled())
                                    .isEqualTo(expectedEnabled);
                            if (expectedEnabled) {
                                assertThat(context).hasBean("rpcDubboObservationRegistryBridge");
                            } else {
                                assertThat(context)
                                        .doesNotHaveBean("rpcDubboObservationRegistryBridge");
                            }
                        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "false,true,1",
        "true,false,0",
        "true,true,1",
        "false,false,0"
    })
    void protocolPropagationSwitchIsIndependentOfCoreTemplate(
            boolean corePropagation, boolean protocolPropagation, int expectedSpans) {
        RecordingStrategy strategy = new RecordingStrategy();
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                RpcCoreAutoConfiguration.class, DubboAutoConfiguration.class))
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true",
                        "mimir.boot.rpc.core.context-propagation-enabled=" + corePropagation,
                        "mimir.boot.dubbo.context-propagation-enabled=" + protocolPropagation)
                .withBean(RpcTracingStrategy.class, () -> strategy)
                .run(
                        context -> {
                            Invoker<?> provider = invoker(true);
                            RpcInvocation incoming = invocation();
                            when(provider.invoke(incoming)).thenReturn(new AppResponse("ok"));
                            invokeProvider(provider, incoming);
                            Invoker<?> cluster = invoker(false);
                            RpcInvocation outgoing = invocation();
                            when(cluster.invoke(outgoing)).thenReturn(new AppResponse("ok"));
                            invokeCluster(cluster, outgoing);
                            assertThat(strategy.servers).hasSize(expectedSpans);
                            assertThat(strategy.clients).hasSize(expectedSpans);
                            assertThat(outgoing.getAttachment("traceparent"))
                                    .isEqualTo(expectedSpans == 0 ? null : "client-1");
                        });
    }

    private <T> Result invokeProvider(Invoker<T> invoker, Invocation invocation) {
        Invoker<T> governed =
                new Invoker<>() {
                    @Override
                    public Class<T> getInterface() {
                        return invoker.getInterface();
                    }

                    @Override
                    public URL getUrl() {
                        return invoker.getUrl();
                    }

                    @Override
                    public boolean isAvailable() {
                        return invoker.isAvailable();
                    }

                    @Override
                    public Result invoke(Invocation incoming) {
                        return new RpcDubboFilter().invoke(invoker, incoming);
                    }

                    @Override
                    public void destroy() {
                        invoker.destroy();
                    }
                };
        var tracing = new RpcDubboProviderTracingFilter();
        Result result = tracing.invoke(governed, invocation);
        if (result instanceof AsyncRpcResult) {
            result.whenCompleteWithContext(
                    (completed, error) -> {
                        if (error == null) {
                            tracing.onResponse(completed, governed, invocation);
                        } else {
                            tracing.onError(error, governed, invocation);
                        }
                    });
        } else {
            tracing.onResponse(result, governed, invocation);
        }
        return result;
    }

    private Result invokeCluster(Invoker<?> invoker, Invocation invocation) {
        var tracing = new RpcDubboClusterFilter();
        Result result = tracing.invoke(invoker, invocation);
        if (result instanceof AsyncRpcResult) {
            result.whenCompleteWithContext(
                    (completed, error) -> {
                        if (error == null) {
                            tracing.onResponse(completed, invoker, invocation);
                        } else {
                            tracing.onError(error, invoker, invocation);
                        }
                    });
        } else {
            tracing.onResponse(result, invoker, invocation);
        }
        return result;
    }

    private void install(RecordingStrategy strategy) {
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of()),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                strategy);
    }

    private Invoker<?> invoker(boolean provider) {
        Invoker<?> invoker = mock(Invoker.class);
        when(invoker.getUrl())
                .thenReturn(
                        URL.valueOf(
                                "dubbo://localhost:20880/test?side="
                                        + (provider ? "provider" : "consumer")));
        when(invoker.getInterface()).thenAnswer(ignored -> Runnable.class);
        return invoker;
    }

    private RpcInvocation invocation() {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("run");
        return invocation;
    }

    @Test
    void clusterSpanCoversAllAttemptsAndOverwritesOldCarrier() {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        RpcInvocation invocation = invocation();
        invocation.setAttachment("tracestate", "old-state");
        Invoker<?> attempt = invoker(false);
        when(attempt.invoke(invocation))
                .thenAnswer(
                        ignored -> {
                            assertThat(invocation.getAttachment("traceparent"))
                                    .isEqualTo("client-1");
                            assertThat(invocation.getAttachment("tracestate")).isNull();
                            return new AppResponse("ok");
                        });
        Invoker<?> cluster = invoker(false);
        when(cluster.invoke(invocation))
                .thenAnswer(
                        ignored -> {
                            assertThat(strategy.clients).hasSize(1);
                            assertThat(strategy.clients.get(0).results).isEmpty();
                            new RpcDubboFilter().invoke(attempt, invocation);
                            invocation.setAttachment("traceparent", "stale-attempt");
                            return new RpcDubboFilter().invoke(attempt, invocation);
                        });
        assertThat(invokeCluster(cluster, invocation).getValue()).isEqualTo("ok");
        assertThat(strategy.clients).hasSize(1);
        assertThat(strategy.clients.get(0).results).hasSize(1);
        assertThat(strategy.active.get()).isNull();
    }

    @Test
    void resultExceptionAndSynchronousThrowFinishWithOriginalError() {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        RuntimeException failure = new IllegalStateException("business-error");
        RpcInvocation invocation = invocation();
        Invoker<?> provider = invoker(true);
        when(provider.invoke(invocation)).thenReturn(new AppResponse(failure));
        invokeProvider(provider, invocation);
        assertThat(strategy.servers.get(0).results.get(0).getError()).contains(failure);
        when(provider.invoke(invocation)).thenThrow(failure);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> invokeProvider(provider, invocation))
                .isSameAs(failure);
        assertThat(strategy.servers.get(1).results.get(0).getError()).contains(failure);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void asynchronousResultKeepsServerOpenAndRestoresCompletionThread(boolean failed)
            throws Exception {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        Call previous = new Call(strategy);
        strategy.active.set(previous);
        RpcInvocation invocation = invocation();
        Invoker<?> provider = invoker(true);
        CompletableFuture<AppResponse> future = new CompletableFuture<>();
        AsyncRpcResult result = new AsyncRpcResult(future, invocation);
        when(provider.invoke(invocation)).thenReturn(result);
        assertThat(invokeProvider(provider, invocation)).isSameAs(result);
        assertThat(strategy.servers.get(0).results).isEmpty();
        assertThat(strategy.active.get()).isSameAs(previous);
        RuntimeException failure = new IllegalStateException("business-error");
        var worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(
                            () -> {
                                Call workerPrevious = new Call(strategy);
                                strategy.active.set(workerPrevious);
                                if (failed) {
                                    future.completeExceptionally(failure);
                                } else {
                                    future.complete(new AppResponse("ok"));
                                }
                                assertThat(strategy.active.get()).isSameAs(workerPrevious);
                            })
                    .get(5, TimeUnit.SECONDS);
            assertThat(strategy.servers.get(0).results).hasSize(1);
            assertThat(strategy.servers.get(0).results.get(0).isSuccess()).isEqualTo(!failed);
            if (failed) {
                assertThat(strategy.servers.get(0).results.get(0).getError()).contains(failure);
            }
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void businessFutureCancellationOwnsClientTerminationAndIgnoresLateResult() {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("call");
        Invoker<AsyncService> cluster = mock(Invoker.class);
        when(cluster.getUrl())
                .thenReturn(URL.valueOf("dubbo://localhost:20880/test?side=consumer"));
        when(cluster.getInterface()).thenReturn(AsyncService.class);
        CompletableFuture<AppResponse> response = new CompletableFuture<>();
        when(cluster.invoke(invocation)).thenReturn(new AsyncRpcResult(response, invocation));

        // 模拟前置与嵌套的其他接口同步 RPC，验证槽位按接口与方法匹配，不被前置调用错认。
        Invoker<?> otherInvoker = invoker(false);
        RpcInvocation beforeInvocation = invocation();
        when(otherInvoker.invoke(beforeInvocation)).thenReturn(new AppResponse("before-sync"));
        RpcInvocation nestedInvocation = invocation();
        when(otherInvoker.invoke(nestedInvocation)).thenReturn(new AppResponse("nested-sync"));

        CompletableFuture<String> business = new CompletableFuture<>();
        AsyncService service =
                () -> {
                    invokeCluster(otherInvoker, beforeInvocation);
                    invokeCluster(cluster, invocation);
                    invokeCluster(otherInvoker, nestedInvocation);
                    return business;
                };
        ProxyFactory factory =
                new ProxyFactory() {
                    @Override
                    public <T> T getProxy(Invoker<T> invoker) {
                        return (T) service;
                    }

                    @Override
                    public <T> T getProxy(Invoker<T> invoker, boolean generic) {
                        return (T) service;
                    }

                    @Override
                    public <T> Invoker<T> getInvoker(T value, Class<T> type, URL url) {
                        throw new UnsupportedOperationException();
                    }
                };
        AsyncService proxy = new RpcDubboProxyFactory(factory).getProxy(cluster);
        assertThat(proxy.call()).isSameAs(business);
        assertThat(strategy.clients).hasSize(3);
        assertThat(strategy.clients.get(0).results).hasSize(1);
        assertThat(strategy.clients.get(1).results).isEmpty();
        assertThat(strategy.clients.get(2).results).hasSize(1);
        assertThat(business.cancel(false)).isTrue();
        assertThat(strategy.clients.get(1).results).hasSize(1);
        assertThat(strategy.clients.get(1).results.get(0).getError().orElseThrow())
                .isInstanceOf(CancellationException.class);
        assertThat(response.isDone()).isFalse();
        response.complete(new AppResponse("late"));
        assertThat(strategy.clients.get(1).results).hasSize(1);
        assertThat(strategy.active.get()).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"success", "failure", "cancel"})
    void businessFutureTerminatesOnWorkerAfterCallerScopeCloses(String outcome) throws Exception {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        Call callerPrevious = new Call(strategy);
        strategy.active.set(callerPrevious);
        Invoker<AsyncService> cluster = mock(Invoker.class);
        when(cluster.getUrl())
                .thenReturn(URL.valueOf("dubbo://localhost:20880/test?side=consumer"));
        when(cluster.getInterface()).thenReturn(AsyncService.class);
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("call");
        CompletableFuture<AppResponse> response = new CompletableFuture<>();
        when(cluster.invoke(invocation)).thenReturn(new AsyncRpcResult(response, invocation));
        CompletableFuture<String> business = new CompletableFuture<>();
        AsyncService target =
                () -> {
                    invokeCluster(cluster, invocation);
                    return business;
                };
        ProxyFactory factory = mock(ProxyFactory.class);
        when(factory.getProxy(cluster)).thenReturn(target);
        AsyncService proxy = new RpcDubboProxyFactory(factory).getProxy(cluster);
        assertThat(proxy.call()).isSameAs(business);
        assertThat(strategy.active.get()).isSameAs(callerPrevious);
        Call client = strategy.clients.get(0);
        assertThat(client.results).isEmpty();

        IllegalStateException failure = new IllegalStateException("business-error");
        var worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(
                            () -> {
                                Call workerPrevious = new Call(strategy);
                                strategy.active.set(workerPrevious);
                                switch (outcome) {
                                    case "success" -> business.complete("ok");
                                    case "failure" -> business.completeExceptionally(failure);
                                    case "cancel" -> assertThat(business.cancel(false)).isTrue();
                                    default -> throw new IllegalArgumentException(outcome);
                                }
                                assertThat(strategy.active.get()).isSameAs(workerPrevious);
                            })
                    .get(5, TimeUnit.SECONDS);
            assertThat(client.results).hasSize(1);
            assertThat(client.results.get(0).isSuccess()).isEqualTo("success".equals(outcome));
            if ("failure".equals(outcome)) {
                assertThat(client.results.get(0).getError()).contains(failure);
            } else if ("cancel".equals(outcome)) {
                assertThat(client.results.get(0).getError().orElseThrow())
                        .isInstanceOf(CancellationException.class);
            }
            assertThat(response.isDone()).isFalse();
            response.complete(new AppResponse("late"));
            assertThat(client.results).hasSize(1);
            assertThat(strategy.active.get()).isSameAs(callerPrevious);
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    void supportHolderClearRestoresPreviousActiveSnapshotAndProxyFactoryOrderIsInsideStub() {
        var wrapper =
                RpcDubboProxyFactory.class.getAnnotation(
                        org.apache.dubbo.common.extension.Wrapper.class);
        assertThat(wrapper).isNotNull();
        assertThat(wrapper.order()).isPositive();

        DubboProperties firstProps = new DubboProperties();
        DubboProperties secondProps = new DubboProperties();
        var first =
                RpcDubboSupportHolder.publish(
                        new RpcHookChain(List.of()), new MdcRpcTracerBridge(), firstProps, null);
        var second =
                RpcDubboSupportHolder.publish(
                        new RpcHookChain(List.of()), new MdcRpcTracerBridge(), secondProps, null);
        assertThat(RpcDubboSupportHolder.current()).isSameAs(second);

        RpcDubboSupportHolder.clear(second);
        assertThat(RpcDubboSupportHolder.current()).isSameAs(first);

        RpcDubboSupportHolder.clear(first);
        assertThat(RpcDubboSupportHolder.current().properties()).isNull();
    }

    @Test
    void providerAsyncCompletionClearsStaleWorkerRequestIdWhenInboundRequestIdMissing()
            throws Exception {
        RecordingStrategy strategy = new RecordingStrategy();
        java.util.concurrent.atomic.AtomicReference<String> hookRequestId =
                new java.util.concurrent.atomic.AtomicReference<>("uninitialized");
        RpcDubboSupportHolder.set(
                new RpcHookChain(
                        List.of(
                                new com.yggdrasil.labs.rpc.core.hook.RpcHook() {
                                    @Override
                                    public void after(
                                            com.yggdrasil.labs.rpc.core.context.RpcCallContext
                                                    context,
                                            RpcCallResult result) {
                                        hookRequestId.set(org.slf4j.MDC.get("requestId"));
                                    }
                                })),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                strategy);
        RpcInvocation invocation = invocation();
        Invoker<?> provider = invoker(true);
        CompletableFuture<AppResponse> future = new CompletableFuture<>();
        AsyncRpcResult result = new AsyncRpcResult(future, invocation);
        when(provider.invoke(invocation)).thenReturn(result);

        invokeProvider(provider, invocation);
        var worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(
                            () -> {
                                org.slf4j.MDC.put("requestId", "stale-worker-req");
                                try {
                                    future.complete(new AppResponse("ok"));
                                    assertThat(org.slf4j.MDC.get("requestId"))
                                            .isEqualTo("stale-worker-req");
                                } finally {
                                    org.slf4j.MDC.clear();
                                }
                            })
                    .get(5, TimeUnit.SECONDS);
            assertThat(hookRequestId.get()).isNull();
        } finally {
            worker.shutdownNow();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void directResponseFutureCancellationCompletesEachRole(boolean providerSide) {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        RpcInvocation invocation = invocation();
        Invoker<?> invoker = invoker(providerSide);
        CompletableFuture<AppResponse> future = new CompletableFuture<>();
        when(invoker.invoke(invocation)).thenReturn(new AsyncRpcResult(future, invocation));
        if (providerSide) {
            invokeProvider(invoker, invocation);
        } else {
            invokeCluster(invoker, invocation);
        }
        assertThat(future.cancel(false)).isTrue();
        Call call = providerSide ? strategy.servers.get(0) : strategy.clients.get(0);
        assertThat(call.results).hasSize(1);
        assertThat(call.results.get(0).getError().orElseThrow())
                .isInstanceOf(CancellationException.class);
        assertThat(strategy.active.get()).isNull();
    }

    @Test
    void overloadedSyncMethodDoesNotHijackAsyncSlotAndInjectClearsResidualTracestate() {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);

        Invoker<AsyncService> cluster = mock(Invoker.class);
        when(cluster.getUrl())
                .thenReturn(URL.valueOf("dubbo://localhost:20880/overload?side=consumer"));
        when(cluster.getInterface()).thenReturn(AsyncService.class);

        RpcInvocation syncOverload = new RpcInvocation();
        syncOverload.setMethodName("call");
        syncOverload.setParameterTypes(new Class<?>[] {String.class});
        syncOverload.setAttachment("TraceState", "stale-mixed-case");
        when(cluster.invoke(syncOverload)).thenReturn(new AppResponse("sync-done"));

        RpcInvocation asyncNoArg = new RpcInvocation();
        asyncNoArg.setMethodName("call");
        CompletableFuture<AppResponse> wireFuture = new CompletableFuture<>();
        when(cluster.invoke(asyncNoArg)).thenReturn(new AsyncRpcResult(wireFuture, asyncNoArg));

        CompletableFuture<String> appFuture = new CompletableFuture<>();
        ProxyFactory rawFactory = mock(ProxyFactory.class);
        AsyncService[] holder = new AsyncService[1];
        AsyncService target =
                new AsyncService() {
                    @Override
                    public CompletableFuture<String> call() {
                        holder[0].call("nested-sync");
                        invokeCluster(cluster, asyncNoArg);
                        return appFuture;
                    }

                    @Override
                    public String call(String payload) {
                        return (String) invokeCluster(cluster, syncOverload).getValue();
                    }
                };
        when(rawFactory.getProxy(cluster)).thenReturn(target);
        AsyncService proxy = new RpcDubboProxyFactory(rawFactory).getProxy(cluster);
        holder[0] = proxy;

        assertProxyEquality(proxy, proxy, true);
        assertProxyEquality(proxy, new Object(), false);
        assertThat(proxy).hasSameHashCodeAs(target);
        assertThat(proxy).hasToString(target.toString());

        assertThat(proxy.call()).isSameAs(appFuture);
        assertThat(syncOverload.getAttachment("TraceState")).isNull();
        assertThat(syncOverload.getAttachment("tracestate")).isNull();
        assertThat(strategy.clients).hasSize(2);
        assertThat(strategy.clients.get(0).results).hasSize(1);
        assertThat(strategy.clients.get(1).results).isEmpty();

        assertThat(appFuture.cancel(false)).isTrue();
        assertThat(strategy.clients.get(1).results).hasSize(1);
    }

    @Test
    void filterToleratesInvokerWithNullUrlAndInterface() {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);

        Invoker<Object> bareInvoker = mock(Invoker.class);
        RpcInvocation call = invocation();
        when(bareInvoker.invoke(call)).thenReturn(new AppResponse("ok"));

        assertThat(invokeProvider(bareInvoker, call).getValue()).isEqualTo("ok");
        assertThat(strategy.servers).hasSize(1);
        assertThat(strategy.servers.get(0).results).hasSize(1);
    }

    @Test
    void sharedForkingRpcInvocationPreservesAttachmentsUnderConcurrentEncodeAndInject()
            throws Exception {
        RecordingStrategy strategy = new RecordingStrategy();
        install(strategy);
        Invoker<?> consumer = invoker(false);
        RpcInvocation shared = invocation();
        shared.setAttachment("TraceState", "stale");
        DubboTraceCall call =
                DubboTraceCall.start(RpcDubboSupportHolder.current(), consumer, shared, false);
        shared.put(DubboTraceCall.class, call);
        when(consumer.invoke(shared))
                .thenAnswer(
                        ignored -> {
                            for (var entry : shared.getObjectAttachments().entrySet()) {
                                assertThat(entry.getKey()).isNotNull();
                            }
                            return new AppResponse("ok");
                        });

        var pool = Executors.newFixedThreadPool(4);
        try {
            List<java.util.concurrent.Future<?>> tasks = new ArrayList<>();
            for (int index = 0; index < 16; index++) {
                tasks.add(
                        pool.submit(
                                () -> {
                                    org.slf4j.MDC.put("requestId", "fork-req-1");
                                    try {
                                        new RpcDubboFilter().invoke(consumer, shared);
                                    } finally {
                                        org.slf4j.MDC.clear();
                                    }
                                }));
            }
            for (var task : tasks) {
                task.get(5, TimeUnit.SECONDS);
            }
            assertThat(shared.getAttachment("X-Request-Id")).isEqualTo("fork-req-1");
            assertThat(shared.getAttachment("traceparent")).isEqualTo("client-1");
            assertThat(shared.getAttachment("TraceState")).isNull();
        } finally {
            pool.shutdownNow();
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "valid-req,false,valid-req",
        "valid-req,true,valid-req",
        "MISSING,false,NONE",
        "MISSING,true,NONE",
        "INVALID,false,NONE",
        "INVALID,true,NONE"
    })
    void consumerAsyncCompletionIsolatesStaleCallbackThreadRequestId(
            String capturedMode, boolean failCall, String expectedMode) throws Exception {
        String capturedRequestId =
                "MISSING".equals(capturedMode)
                        ? null
                        : "INVALID".equals(capturedMode) ? "bad\nreq" : capturedMode;
        String expectedRequestId = "NONE".equals(expectedMode) ? null : expectedMode;
        java.util.List<String> hookSeen = new java.util.concurrent.CopyOnWriteArrayList<>();
        com.yggdrasil.labs.rpc.core.hook.RpcHook hook =
                new com.yggdrasil.labs.rpc.core.hook.RpcHook() {
                    @Override
                    public void after(
                            com.yggdrasil.labs.rpc.core.context.RpcCallContext context,
                            RpcCallResult result) {
                        hookSeen.add(String.valueOf(org.slf4j.MDC.get("requestId")));
                    }

                    @Override
                    public void onError(
                            com.yggdrasil.labs.rpc.core.context.RpcCallContext context,
                            RpcCallResult result) {
                        hookSeen.add(String.valueOf(org.slf4j.MDC.get("requestId")));
                    }
                };
        RecordingStrategy strategy = new RecordingStrategy();
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of(hook)),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                strategy);
        RpcInvocation invocation = invocation();
        CompletableFuture<AppResponse> future = new CompletableFuture<>();
        Invoker<?> invoker = invoker(false);
        when(invoker.invoke(invocation))
                .thenReturn(AsyncRpcResult.newDefaultAsyncResult(future, invocation));

        org.slf4j.MDC.clear();
        try {
            if (capturedRequestId != null) {
                org.slf4j.MDC.put("requestId", capturedRequestId);
            }
            DubboTraceCall call =
                    DubboTraceCall.start(
                            RpcDubboSupportHolder.current(), invoker, invocation, false);
            invocation.put(DubboTraceCall.class, call);
            new RpcDubboFilter().invoke(invoker, invocation);
        } finally {
            org.slf4j.MDC.clear();
        }

        var callbackPool = Executors.newSingleThreadExecutor();
        try {
            callbackPool
                    .submit(
                            () -> {
                                org.slf4j.MDC.put("requestId", "other-request");
                                try {
                                    if (failCall) {
                                        future.completeExceptionally(
                                                new IllegalStateException("remote boom"));
                                    } else {
                                        future.complete(new AppResponse("ok"));
                                    }
                                    assertThat(org.slf4j.MDC.get("requestId"))
                                            .isEqualTo("other-request");
                                } finally {
                                    org.slf4j.MDC.clear();
                                }
                            })
                    .get(5, TimeUnit.SECONDS);
            assertThat(hookSeen).containsExactly(String.valueOf(expectedRequestId));
        } finally {
            callbackPool.shutdownNow();
        }
    }

    public interface AsyncService {
        CompletableFuture<String> call();

        default String call(String syncOverload) {
            return syncOverload;
        }
    }

    private static void assertProxyEquality(Object proxy, Object other, boolean expected) {
        assertThat(proxy.equals(other)).isEqualTo(expected);
    }

    static final class RecordingStrategy implements RpcTracingStrategy {
        final List<Call> servers = new ArrayList<>();
        final List<Call> clients = new ArrayList<>();
        final ThreadLocal<Call> active = new ThreadLocal<>();

        @Override
        public RpcTraceCall startClient(RpcCallMetadata call, BiConsumer<String, String> writer) {
            Call created = new Call(this);
            clients.add(created);
            writer.accept("traceparent", "client-" + clients.size());
            writer.accept("tracestate", null);
            return created;
        }

        @Override
        public RpcTraceCall startServer(RpcCallMetadata call, Function<String, String> reader) {
            Call created = new Call(this);
            servers.add(created);
            return created;
        }
    }

    static final class Call implements RpcTraceCall {
        final RecordingStrategy strategy;
        final List<RpcCallResult> results = new ArrayList<>();

        Call(RecordingStrategy strategy) {
            this.strategy = strategy;
        }

        @Override
        public RpcTraceScope openScope() {
            Call previous = strategy.active.get();
            strategy.active.set(this);
            return () -> {
                if (previous == null) {
                    strategy.active.remove();
                } else {
                    strategy.active.set(previous);
                }
            };
        }

        @Override
        public void finish(RpcCallResult result, OptionalInt status) {
            results.add(result);
        }
    }
}
