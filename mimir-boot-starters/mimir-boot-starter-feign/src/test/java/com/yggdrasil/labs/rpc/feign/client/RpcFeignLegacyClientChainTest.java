package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Client;
import feign.Request;
import feign.Response;
import feign.micrometer.FeignObservationConvention;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;

class RpcFeignLegacyClientChainTest {

    @ParameterizedTest
    @CsvSource({
        "false,false,false", "true,false,false", "false,true,false", "true,true,false",
        "false,false,true", "true,false,true", "false,true,true", "true,true,true"
    })
    void keepsEveryLegacyLayerAndOneSpanWithoutMutatingOriginal(
            boolean outerSubclass, boolean innerSubclass, boolean failed) throws IOException {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        List<String> events = new ArrayList<>();
        List<Request> sent = new ArrayList<>();
        IOException failure = new IOException("transport failure");
        Client transport =
                (request, options) -> {
                    sent.add(request);
                    if (failed && sent.size() == 1) {
                        throw failure;
                    }
                    return response(request);
                };
        LegacyLayer outer = new LegacyLayer("outer", events);
        LegacyLayer inner = new LegacyLayer("inner", events);
        Client original = outer.wrap(inner.wrap(transport, innerSubclass), outerSubclass);
        Client traced = capability(strategy).enrich(original);

        if (failed) {
            assertThatThrownBy(() -> traced.execute(request(), new Request.Options()))
                    .isSameAs(failure);
        } else {
            traced.execute(request(), new Request.Options());
        }

        assertThat(events)
                .containsExactly(
                        "outer.before",
                        "outer.bridge",
                        "inner.before",
                        "inner.bridge",
                        "inner." + (failed ? "error" : "after"),
                        "inner.cleanup",
                        "outer." + (failed ? "error" : "after"),
                        "outer.cleanup");
        assertThat(sent)
                .singleElement()
                .satisfies(
                        request ->
                                assertThat(request.headers())
                                        .containsEntry("traceparent", List.of("attempt-1"))
                                        .containsEntry("x-outer", List.of("outer"))
                                        .containsEntry("x-inner", List.of("inner"))
                                        .doesNotContainKey("tracestate"));
        assertThat(strategy.started).isEqualTo(1);
        assertThat(strategy.results)
                .singleElement()
                .satisfies(result -> assertThat(result.isSuccess()).isEqualTo(!failed));
        assertThat(strategy.closed).hasValue(1);
        assertThat(outer.overrides).hasValue(outerSubclass ? 1 : 0);
        assertThat(inner.overrides).hasValue(innerSubclass ? 1 : 0);

        original.execute(request(), new Request.Options());
        assertThat(sent.get(1).headers()).containsEntry("traceparent", List.of("inner"));
        assertThat(strategy.started).isEqualTo(1);
        assertThat(outer.overrides).hasValue(outerSubclass ? 2 : 0);
        assertThat(inner.overrides).hasValue(innerSubclass ? 2 : 0);
    }

    @ParameterizedTest
    @CsvSource({
        "outer,enabled,direct", "inner,enabled,direct", "outer,propagation,direct",
                "inner,propagation,direct",
        "outer,enabled,blocking", "inner,enabled,blocking", "outer,propagation,blocking",
                "inner,propagation,blocking",
        "outer,enabled,retryable", "inner,enabled,retryable", "outer,propagation,retryable",
                "inner,propagation,retryable"
    })
    void disabledLayerKeepsWholeLegacyChainAndNativeObservation(
            String layer, String disabledSwitch, String balancing) throws IOException {
        List<String> events = new ArrayList<>();
        LegacyLayer outer = new LegacyLayer("outer", events);
        LegacyLayer inner = new LegacyLayer("inner", events);
        FeignProperties disabled = layer.equals("outer") ? outer.properties : inner.properties;
        if (disabledSwitch.equals("enabled")) {
            disabled.setEnabled(false);
        } else {
            disabled.setContextPropagationEnabled(false);
        }
        Client innerClient = inner.wrap((request, options) -> response(request), false);
        if (!balancing.equals("direct")) {
            innerClient =
                    RpcFeignLoadBalancerTest.loadBalancer(
                            innerClient, balancing.equals("retryable"));
        }
        Client original = outer.wrap(innerClient, false);
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        Client traced = capability(strategy).enrich(original);
        AtomicInteger nativeStarts = new AtomicInteger();
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig()
                .observationHandler(
                        new DefaultTracingObservationHandler(Tracer.NOOP) {
                            @Override
                            public void onStart(Observation.Context context) {
                                nativeStarts.incrementAndGet();
                                super.onStart(context);
                            }
                        });
        Client observed =
                new RpcFeignObservationCapability(
                                registry,
                                new FeignObservationConvention() {
                                    @Override
                                    public String getName() {
                                        return "legacy.feign";
                                    }
                                })
                        .enrich(traced);

        Response response = observed.execute(request(), new Request.Options());

        assertThat(response.status()).isEqualTo(204);
        assertThat(traced).isSameAs(original);
        assertThat(strategy.started).isZero();
        assertThat(nativeStarts).hasValue(1);
        String activeLayer = layer.equals("outer") ? "inner" : "outer";
        assertThat(events)
                .contains(
                        activeLayer + ".before",
                        activeLayer + ".bridge",
                        activeLayer + ".after",
                        activeLayer + ".cleanup");
        if (disabledSwitch.equals("enabled")) {
            assertThat(events)
                    .doesNotContain(layer + ".before", layer + ".bridge", layer + ".cleanup");
        } else {
            assertThat(events)
                    .contains(layer + ".before", layer + ".after", layer + ".cleanup")
                    .doesNotContain(layer + ".bridge");
        }
    }

    private static RpcFeignCapability capability(RpcFeignTracingTest.RecordingStrategy strategy) {
        return new RpcFeignCapability(
                new RpcHookChain(List.of()), context -> Map.of(), new FeignProperties(), strategy);
    }

    private static Request request() {
        return Request.create(
                Request.HttpMethod.GET, "http://example.test", Map.of(), null, null, null);
    }

    private static Response response(Request request) {
        return Response.builder().request(request).status(204).headers(Map.of()).build();
    }

    private static final class LegacyLayer implements RpcHook {
        private final String name;
        private final List<String> events;
        private final FeignProperties properties = new FeignProperties();
        private final AtomicInteger overrides = new AtomicInteger();

        private LegacyLayer(String name, List<String> events) {
            this.name = name;
            this.events = events;
        }

        private Client wrap(Client delegate, boolean subclass) {
            RpcTracerBridge bridge =
                    context -> {
                        events.add(name + ".bridge");
                        return Map.of(
                                "traceparent",
                                name,
                                "tracestate",
                                name + "=stale",
                                "x-" + name,
                                name);
                    };
            if (subclass) {
                return new RpcFeignClient(
                        delegate, new RpcHookChain(List.of(this)), bridge, properties) {
                    @Override
                    public Response execute(Request request, Request.Options options)
                            throws IOException {
                        overrides.incrementAndGet();
                        return super.execute(request, options);
                    }
                };
            }
            return new RpcFeignClient(
                    delegate, new RpcHookChain(List.of(this)), bridge, properties);
        }

        @Override
        public void before(RpcCallContext context) {
            events.add(name + ".before");
        }

        @Override
        public void after(RpcCallContext context, RpcCallResult result) {
            events.add(name + ".after");
        }

        @Override
        public void onError(RpcCallContext context, RpcCallResult result) {
            events.add(name + ".error");
        }

        @Override
        public void cleanup(RpcCallContext context) {
            events.add(name + ".cleanup");
        }
    }
}
