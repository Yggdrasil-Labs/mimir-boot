package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.cloud.client.loadbalancer.LoadBalancedRetryFactory;
import org.springframework.cloud.client.loadbalancer.LoadBalancedRetryPolicy;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.cloud.client.loadbalancer.LoadBalancerProperties;
import org.springframework.cloud.client.loadbalancer.ServiceInstanceChooser;
import org.springframework.cloud.loadbalancer.blocking.retry.BlockingLoadBalancedRetryPolicy;
import org.springframework.cloud.loadbalancer.support.LoadBalancerClientFactory;
import org.springframework.cloud.openfeign.loadbalancer.FeignBlockingLoadBalancerClient;
import org.springframework.cloud.openfeign.loadbalancer.RetryableFeignBlockingLoadBalancerClient;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Client;
import feign.Request;
import feign.Response;

class RpcFeignLoadBalancerTest {
    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void absentStrategyPreservesOuterBridgeWhenLegacyDelegateDisablesPropagation(boolean retryable)
            throws IOException {
        var disabled = new FeignProperties();
        disabled.setContextPropagationEnabled(false);
        var hooks = new RpcHookChain(List.of());
        Client legacy =
                new RpcFeignClient(
                        (request, options) ->
                                Response.builder().request(request).status(204).build(),
                        hooks,
                        new NoopRpcTracerBridge(),
                        disabled);
        var capability =
                new RpcFeignCapability(
                        hooks, context -> Map.of("X-Outer", "retained"), new FeignProperties());
        var request =
                Request.create(
                        Request.HttpMethod.GET, "http://service/ping", Map.of(), null, null, null);
        try (Response response =
                capability
                        .enrich(loadBalancer(legacy, retryable))
                        .execute(request, new Request.Options())) {
            assertThat(response.request().headers()).containsEntry("X-Outer", List.of("retained"));
        }
    }

    @ParameterizedTest
    @CsvSource({"0,false", "1,false", "2,false", "3,false", "3,true"})
    void retryLoopCreatesSeparateFinishedCallsAtActualDelegateWithoutMutatingSharedClient(
            int wrapperLocation, boolean subclass) throws IOException {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        List<String> parents = new ArrayList<>();
        Client transport =
                (request, options) -> {
                    parents.add(request.headers().get("traceparent").iterator().next());
                    assertThat(request.headers()).doesNotContainKey("tracestate");
                    if (parents.size() == 1) {
                        throw new IOException("first transport");
                    }
                    return Response.builder()
                            .request(request)
                            .status(204)
                            .headers(Map.of())
                            .build();
                };
        AtomicInteger innerHooks = new AtomicInteger();
        AtomicInteger innerBridges = new AtomicInteger();
        AtomicInteger overrides = new AtomicInteger();
        Client selectedTransport =
                wrapperLocation >= 2
                        ? legacyClient(transport, innerHooks, innerBridges, overrides, subclass)
                        : transport;
        RetryableFeignBlockingLoadBalancerClient original =
                (RetryableFeignBlockingLoadBalancerClient) loadBalancer(selectedTransport, true);
        AtomicInteger hookCalls = new AtomicInteger();
        AtomicInteger bridgeCalls = new AtomicInteger();
        RpcHook hook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        hookCalls.incrementAndGet();
                    }
                };
        RpcHookChain hooks = new RpcHookChain(List.of(hook));
        RpcTracerBridge bridge =
                context -> {
                    bridgeCalls.incrementAndGet();
                    return Map.of();
                };
        FeignProperties feignProperties = new FeignProperties();
        Client selected =
                switch (wrapperLocation) {
                    case 1 -> new RpcFeignClient(original, hooks, bridge, feignProperties);
                    case 3 -> legacyClient(original, hookCalls, bridgeCalls, overrides, subclass);
                    default -> original;
                };
        Client instrumented =
                new RpcFeignCapability(hooks, bridge, feignProperties, strategy).enrich(selected);
        Request request =
                Request.create(
                        Request.HttpMethod.GET, "http://service/ping", Map.of(), null, null, null);

        Response response = instrumented.execute(request, new Request.Options());

        assertThat(response.status()).isEqualTo(204);
        assertThat(parents).containsExactly("attempt-1", "attempt-2");
        assertThat(strategy.results).hasSize(2);
        assertThat(strategy.results.get(0).isSuccess()).isFalse();
        assertThat(strategy.results.get(1).isSuccess()).isTrue();
        assertThat(original.getDelegate()).isSameAs(selectedTransport);
        assertThat(instrumented).isNotSameAs(original);
        assertThat(hookCalls).hasValue(1);
        assertThat(bridgeCalls).hasValue(1);
        assertThat(innerHooks).hasValue(wrapperLocation >= 2 ? 2 : 0);
        assertThat(innerBridges).hasValue(wrapperLocation >= 2 ? 2 : 0);
        assertThat(overrides).hasValue(subclass ? 3 : 0);
    }

    static Client loadBalancer(Client delegate, boolean retryable) {
        LoadBalancerClient loadBalancer = mock(LoadBalancerClient.class);
        LoadBalancerClientFactory factory = mock(LoadBalancerClientFactory.class);
        LoadBalancerProperties properties = new LoadBalancerProperties();
        properties.getRetry().setMaxRetriesOnSameServiceInstance(1);
        properties.getRetry().setMaxRetriesOnNextServiceInstance(0);
        when(factory.getProperties(anyString())).thenReturn(properties);
        when(factory.getInstances(anyString(), any())).thenReturn(Map.of());
        when(loadBalancer.choose(anyString(), any()))
                .thenReturn(
                        new DefaultServiceInstance(
                                "instance", "service", "127.0.0.1", 8080, false));
        when(loadBalancer.reconstructURI(any(), any()))
                .thenReturn(URI.create("http://127.0.0.1:8080/ping"));
        if (!retryable) {
            return new FeignBlockingLoadBalancerClient(delegate, loadBalancer, factory, List.of());
        }
        LoadBalancedRetryFactory retryFactory =
                new LoadBalancedRetryFactory() {
                    @Override
                    public LoadBalancedRetryPolicy createRetryPolicy(
                            String serviceId, ServiceInstanceChooser chooser) {
                        return new BlockingLoadBalancedRetryPolicy(properties);
                    }
                };
        return new RetryableFeignBlockingLoadBalancerClient(
                delegate, loadBalancer, retryFactory, factory, List.of());
    }

    private static Client legacyClient(
            Client delegate,
            AtomicInteger hookCalls,
            AtomicInteger bridgeCalls,
            AtomicInteger overrides,
            boolean subclass) {
        RpcHook hook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        hookCalls.incrementAndGet();
                    }
                };
        RpcHookChain hooks = new RpcHookChain(List.of(hook));
        RpcTracerBridge bridge =
                context -> {
                    bridgeCalls.incrementAndGet();
                    return Map.of("traceparent", "legacy", "tracestate", "legacy=stale");
                };
        if (subclass) {
            return new RpcFeignClient(delegate, hooks, bridge, new FeignProperties()) {
                @Override
                public Response execute(Request request, Request.Options options)
                        throws IOException {
                    overrides.incrementAndGet();
                    return super.execute(request, options);
                }
            };
        }
        return new RpcFeignClient(delegate, hooks, bridge, new FeignProperties());
    }

    @Test
    void copyLoadBalancerPreservesInnerTransportDiagnosticsAndCheckTransportRejectsLoadBalancer() {
        var blocking =
                new org.springframework.cloud.openfeign.loadbalancer
                        .FeignBlockingLoadBalancerClient(
                        new Client.Default(null, null), null, null, List.of());
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () ->
                                RpcFeignTransportClients.decorate(
                                        blocking,
                                        transport -> {
                                            RpcFeignTransportClients.checkTransport(transport);
                                            return transport;
                                        }))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HttpURLConnection");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> RpcFeignTransportClients.checkTransport(blocking))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LoadBalancer");

        FeignProperties disabled = new FeignProperties();
        disabled.setEnabled(false);
        RpcFeignClient disabledLegacy =
                new RpcFeignClient(
                        (req, opts) -> Response.builder().request(req).status(200).build(),
                        new RpcHookChain(List.of()),
                        new NoopRpcTracerBridge(),
                        disabled);
        var loadBalancedDisabled =
                new org.springframework.cloud.openfeign.loadbalancer
                        .FeignBlockingLoadBalancerClient(disabledLegacy, null, null, List.of());
        Client enriched =
                new RpcFeignCapability(
                                new RpcHookChain(List.of()),
                                new NoopRpcTracerBridge(),
                                new FeignProperties(),
                                new RpcFeignTracingTest.RecordingStrategy())
                        .enrich(loadBalancedDisabled);
        assertThat(enriched).isSameAs(loadBalancedDisabled);
        assertThat(RpcFeignTransportClients.allowsTracing(enriched)).isFalse();
    }
}
