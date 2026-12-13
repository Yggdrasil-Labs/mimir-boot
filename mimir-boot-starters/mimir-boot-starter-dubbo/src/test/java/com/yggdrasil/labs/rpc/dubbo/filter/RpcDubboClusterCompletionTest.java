package com.yggdrasil.labs.rpc.dubbo.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.ProxyFactory;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.ClusterInvoker;
import org.apache.dubbo.rpc.cluster.Directory;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;
import org.apache.dubbo.rpc.cluster.filter.FilterChainBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.rpc.dubbo.tracing.RpcDubboProxyFactory;
import com.yggdrasil.labs.tracing.rpc.OtelRpcTracingStrategy;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class RpcDubboClusterCompletionTest {
    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private final SdkTracerProvider provider =
            SdkTracerProvider.builder()
                    .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                    .build();

    @AfterEach
    void close() {
        RpcDubboSupportHolder.set(null, null, null);
        provider.close();
    }

    @ParameterizedTest
    @CsvSource({
        "false,mutate",
        "true,mutate",
        "false,responseThrow",
        "true,responseThrow",
        "false,errorThrow",
        "true,errorThrow"
    })
    void unclaimedClientFinishesAfterBusinessListener(boolean delayed, String outcome) {
        install();
        RpcInvocation invocation = invocation();
        CompletableFuture<AppResponse> response = new CompletableFuture<>();
        AsyncRpcResult original = new AsyncRpcResult(response, invocation);
        RuntimeException originalFailure = new IllegalArgumentException("transport failure");
        RuntimeException businessFailure = new IllegalStateException("business listener failure");
        ClusterFilter business = new BusinessListener(businessFailure, outcome);
        ClusterInvoker<AsyncService> chain = chain(original, business);
        if (!delayed) {
            complete(response, outcome, originalFailure);
        }

        Result returned = chain.invoke(invocation);
        assertThat(returned).isSameAs(original);
        if (delayed) {
            assertThat(exporter.getFinishedSpanItems()).isEmpty();
            complete(response, outcome, originalFailure);
        }

        if (outcome.equals("mutate")) {
            assertThat(original.getAppResponse().getException()).isSameAs(businessFailure);
        } else {
            assertThat(original.getResponseFuture()).isCompletedExceptionally();
            try {
                original.getResponseFuture().join();
            } catch (CompletionException failure) {
                assertThat(failure.getCause())
                        .isSameAs(outcome.equals("errorThrow") ? originalFailure : businessFailure);
                if (outcome.equals("errorThrow")) {
                    assertThat(originalFailure.getSuppressed()).contains(businessFailure);
                }
            }
        }
        assertThat(exporter.getFinishedSpanItems())
                .singleElement()
                .satisfies(
                        span -> {
                            assertThat(span.getStatus().getStatusCode())
                                    .isEqualTo(StatusCode.ERROR);
                            assertThat(span.getEvents())
                                    .singleElement()
                                    .satisfies(
                                            event ->
                                                    assertThat(event.getAttributes().toString())
                                                            .contains("IllegalStateException"));
                        });
        assertThat(Span.current().getSpanContext().isValid()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"success", "failure", "cancel"})
    void proxyRetainsBusinessFutureAndItsTerminalOwnership(String outcome) {
        install();
        RpcInvocation invocation = invocation();
        CompletableFuture<AppResponse> response = new CompletableFuture<>();
        AsyncRpcResult original = new AsyncRpcResult(response, invocation);
        ClusterInvoker<AsyncService> chain =
                chain(
                        original,
                        new BusinessListener(
                                new IllegalStateException("late listener failure"),
                                "proxyMutation"));
        CompletableFuture<String> business = new CompletableFuture<>();
        AsyncService service =
                () -> {
                    chain.invoke(invocation);
                    return business;
                };
        AsyncService proxy = new RpcDubboProxyFactory(proxyFactory(service)).getProxy(chain);

        assertThat(proxy.call()).isSameAs(business);
        assertThat(exporter.getFinishedSpanItems()).isEmpty();
        if (!outcome.equals("cancel")) {
            response.complete(new AppResponse("wire result"));
            assertThat(exporter.getFinishedSpanItems()).isEmpty();
        }
        if (outcome.equals("success")) {
            business.complete("business result");
            assertThat(business.join()).isEqualTo("business result");
        } else if (outcome.equals("failure")) {
            business.completeExceptionally(new IllegalArgumentException("business future failure"));
            assertThat(business).isCompletedExceptionally();
        } else {
            assertThat(business.cancel(false)).isTrue();
            assertThat(response.isDone()).isFalse();
            response.complete(new AppResponse("late wire result"));
        }
        assertThat(exporter.getFinishedSpanItems())
                .singleElement()
                .satisfies(
                        span ->
                                assertThat(span.getStatus().getStatusCode())
                                        .isEqualTo(
                                                outcome.equals("success")
                                                        ? StatusCode.UNSET
                                                        : StatusCode.ERROR));
        assertThat(Span.current().getSpanContext().isValid()).isFalse();
    }

    @Test
    void synchronousInvokeErrorIncludesBusinessListenerErrorBeforeFinishing() {
        install();
        RpcInvocation invocation = invocation();
        AsyncRpcResult original = new AsyncRpcResult(new CompletableFuture<>(), invocation);
        RuntimeException transportFailure = new IllegalArgumentException("transport failure");
        RuntimeException businessFailure = new IllegalStateException("listener error");
        ClusterInvoker<AsyncService> chain =
                chain(
                        original,
                        new BusinessListener(businessFailure, "errorThrow"),
                        transportFailure);

        assertThatThrownBy(() -> chain.invoke(invocation)).isSameAs(businessFailure);

        assertThat(exporter.getFinishedSpanItems())
                .singleElement()
                .satisfies(
                        span -> {
                            assertThat(span.getStatus().getStatusCode())
                                    .isEqualTo(StatusCode.ERROR);
                            assertThat(span.getEvents())
                                    .singleElement()
                                    .satisfies(
                                            event ->
                                                    assertThat(event.getAttributes().toString())
                                                            .contains("IllegalStateException"));
                        });
        assertThat(Span.current().getSpanContext().isValid()).isFalse();
    }

    @Test
    void proxyDerivedFutureFailureUnwrapsCompletionExceptionAndWorksWhenCreatedBeforeSnapshot() {
        RpcInvocation invocation = invocation();
        CompletableFuture<AppResponse> response = new CompletableFuture<>();
        AsyncRpcResult original = new AsyncRpcResult(response, invocation);
        ClusterInvoker<AsyncService> chain =
                chain(
                        original,
                        new BusinessListener(
                                new IllegalStateException("late listener failure"),
                                "proxyMutation"));
        CompletableFuture<String> root = new CompletableFuture<>();
        CompletableFuture<String> derived = root.thenApply(value -> value);
        AsyncService service =
                () -> {
                    chain.invoke(invocation);
                    return derived;
                };
        // 模拟在 Spring 快照发布前创建的引用代理，随后启用追踪仍应生效。
        AsyncService proxy = new RpcDubboProxyFactory(proxyFactory(service)).getProxy(chain);
        install();

        assertThat(proxy.call()).isSameAs(derived);
        root.completeExceptionally(new IllegalArgumentException("derived business failure"));

        assertThat(exporter.getFinishedSpanItems())
                .singleElement()
                .satisfies(
                        span -> {
                            assertThat(span.getStatus().getStatusCode())
                                    .isEqualTo(StatusCode.ERROR);
                            assertThat(span.getEvents())
                                    .singleElement()
                                    .satisfies(
                                            event ->
                                                    assertThat(event.getAttributes().toString())
                                                            .contains("IllegalArgumentException")
                                                            .doesNotContain("CompletionException"));
                        });
    }

    private static ProxyFactory proxyFactory(AsyncService service) {
        return new ProxyFactory() {
            @Override
            public <T> T getProxy(Invoker<T> invoker) {
                return invoker.getInterface().cast(service);
            }

            @Override
            public <T> T getProxy(Invoker<T> invoker, boolean generic) {
                return getProxy(invoker);
            }

            @Override
            public <T> Invoker<T> getInvoker(T proxy, Class<T> type, URL url) {
                throw new UnsupportedOperationException("只验证消费者引用");
            }
        };
    }

    private void install() {
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of()),
                new NoopRpcTracerBridge(),
                new DubboProperties(),
                new OtelRpcTracingStrategy(provider.get("cluster-completion")));
    }

    private static RpcInvocation invocation() {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("call");
        return invocation;
    }

    private static void complete(
            CompletableFuture<AppResponse> response, String outcome, RuntimeException failure) {
        if (outcome.equals("errorThrow")) {
            response.completeExceptionally(failure);
        } else {
            response.complete(new AppResponse("wire result"));
        }
    }

    private ClusterInvoker<AsyncService> chain(AsyncRpcResult response, ClusterFilter business) {
        return chain(response, business, null);
    }

    private ClusterInvoker<AsyncService> chain(
            AsyncRpcResult response, ClusterFilter business, RuntimeException invokeFailure) {
        ClusterInvoker<AsyncService> terminal =
                new ClusterInvoker<>() {
                    @Override
                    public Class<AsyncService> getInterface() {
                        return AsyncService.class;
                    }

                    @Override
                    public URL getUrl() {
                        return URL.valueOf("dubbo://localhost:20880/test?side=consumer");
                    }

                    @Override
                    public boolean isAvailable() {
                        return true;
                    }

                    @Override
                    public Result invoke(Invocation invocation) {
                        if (invokeFailure != null) {
                            throw invokeFailure;
                        }
                        return response;
                    }

                    @Override
                    public void destroy() {
                        /* 测试不持有网络资源。 */
                    }

                    @Override
                    public URL getRegistryUrl() {
                        return getUrl();
                    }

                    @Override
                    public Directory<AsyncService> getDirectory() {
                        return null;
                    }

                    @Override
                    public boolean isDestroyed() {
                        return false;
                    }
                };
        List<ClusterFilter> filters = List.of(new RpcDubboClusterFilter(), business);
        Invoker<AsyncService> last = terminal;
        for (int index = filters.size() - 1; index >= 0; index--) {
            last =
                    new FilterChainBuilder.CopyOfClusterFilterChainNode<>(
                            terminal, last, filters.get(index));
        }
        return new FilterChainBuilder.ClusterCallbackRegistrationInvoker<>(terminal, last, filters);
    }

    private final class BusinessListener implements ClusterFilter, ClusterFilter.Listener {
        private final RuntimeException failure;
        private final String outcome;

        private BusinessListener(RuntimeException failure, String outcome) {
            this.failure = failure;
            this.outcome = outcome;
        }

        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            return invoker.invoke(invocation);
        }

        @Override
        public void onResponse(Result result, Invoker<?> invoker, Invocation invocation) {
            if (!outcome.equals("proxyMutation")) {
                assertThat(exporter.getFinishedSpanItems()).isEmpty();
            }
            if (outcome.equals("mutate") || outcome.equals("proxyMutation")) {
                result.setException(failure);
            } else {
                throw failure;
            }
        }

        @Override
        public void onError(Throwable error, Invoker<?> invoker, Invocation invocation) {
            assertThat(exporter.getFinishedSpanItems()).isEmpty();
            throw failure;
        }
    }

    public interface AsyncService {
        CompletableFuture<String> call();
    }
}
