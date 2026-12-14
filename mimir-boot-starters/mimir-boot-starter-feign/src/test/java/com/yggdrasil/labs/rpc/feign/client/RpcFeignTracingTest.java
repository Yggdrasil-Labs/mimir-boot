package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Client;
import feign.Feign;
import feign.Request;
import feign.RequestLine;
import feign.Response;
import feign.Retryer;

class RpcFeignTracingTest {

    private final RecordingStrategy strategy = new RecordingStrategy();
    private final FeignProperties properties = new FeignProperties();

    @Test
    void retryerCreatesOneFinishedCallPerSendAndPreservesOriginalFailure() {
        List<String> parents = new ArrayList<>();
        IOException firstFailure = new IOException("first send");
        Client transport =
                (request, options) -> {
                    parents.add(request.headers().get("traceparent").iterator().next());
                    if (parents.size() == 1) {
                        throw firstFailure;
                    }
                    return response(request, 204);
                };
        Echo client =
                Feign.builder()
                        .client(wrap(transport))
                        .retryer(new Retryer.Default(1, 1, 2))
                        .target(Echo.class, "http://example.test");

        client.ping();

        assertThat(parents).containsExactly("attempt-1", "attempt-2");
        assertThat(strategy.results).hasSize(2);
        assertThat(strategy.results.get(0).getError()).contains(firstFailure);
        assertThat(strategy.results.get(1).isSuccess()).isTrue();
        assertThat(strategy.closed).hasValue(2);
        assertThat(strategy.statuses).containsExactly(OptionalInt.empty(), OptionalInt.of(204));
    }

    @Test
    void httpErrorsPreserveResponseBodyAndRemoveStaleStandardHeaders() throws IOException {
        Request request =
                Request.create(
                        Request.HttpMethod.GET,
                        "http://example.test",
                        Map.of("TraceParent", List.of("old"), "TraceState", List.of("old=state")),
                        null,
                        StandardCharsets.UTF_8,
                        null);
        Response expected =
                response(request, 500).toBuilder().body("original", StandardCharsets.UTF_8).build();
        Client transport =
                (sent, options) -> {
                    assertThat(sent.headers().keySet())
                            .doesNotContain("TraceParent", "TraceState", "tracestate");
                    assertThat(sent.headers().get("traceparent")).containsExactly("attempt-1");
                    assertThat(sent.headers().get("x-business")).containsExactly("preserved");
                    return expected;
                };

        Response actual = wrap(transport).execute(request, new Request.Options());

        assertThat(actual).isSameAs(expected);
        assertThat(feign.Util.toString(actual.body().asReader(StandardCharsets.UTF_8)))
                .isEqualTo("original");
        assertThat(strategy.statuses).containsExactly(OptionalInt.of(500));
        assertThat(strategy.results).hasSize(1);
    }

    @Test
    void protocolSwitchSkipsTracingButRetainsExistingDelegate() throws IOException {
        properties.setContextPropagationEnabled(false);
        Request request = request();
        Client transport =
                (sent, options) -> {
                    assertThat(sent).isSameAs(request);
                    return response(sent, 200);
                };

        wrap(transport).execute(request, new Request.Options());

        assertThat(strategy.results).isEmpty();
    }

    @Test
    void tracingFinishAndScopeFailuresDoNotReplaceBusinessException() {
        strategy.failOnFinish = true;
        strategy.failOnClose = true;
        IOException original = new IOException("business");
        Client transport =
                (request, options) -> {
                    throw original;
                };

        assertThatThrownBy(() -> wrap(transport).execute(request(), new Request.Options()))
                .isSameAs(original);
        assertThat(strategy.results).hasSize(1);
        assertThat(strategy.closed).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void legacySubclassRestoresBridgeOwnershipAfterSuccessAndFailure(boolean failed)
            throws IOException {
        List<String> parents = new ArrayList<>();
        AtomicInteger overrides = new AtomicInteger();
        AtomicInteger hooks = new AtomicInteger();
        AtomicInteger bridges = new AtomicInteger();
        IOException failure = new IOException("legacy send");
        Client transport =
                (request, options) -> {
                    parents.add(request.headers().get("traceparent").iterator().next());
                    if (failed && parents.size() == 1) {
                        throw failure;
                    }
                    return response(request, 204);
                };
        RpcHook hook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        hooks.incrementAndGet();
                    }
                };
        RpcFeignClient original =
                new RpcFeignClient(
                        transport,
                        new RpcHookChain(List.of(hook)),
                        context -> {
                            bridges.incrementAndGet();
                            return Map.of("traceparent", "legacy");
                        },
                        properties) {
                    @Override
                    public Response execute(Request request, Request.Options options)
                            throws IOException {
                        overrides.incrementAndGet();
                        return super.execute(request, options);
                    }
                };
        Client traced = wrap(original);
        if (failed) {
            assertThatThrownBy(() -> traced.execute(request(), new Request.Options()))
                    .isSameAs(failure);
        } else {
            traced.execute(request(), new Request.Options());
        }

        original.execute(request(), new Request.Options());

        assertThat(parents).containsExactly("attempt-1", "legacy");
        assertThat(overrides).hasValue(2);
        assertThat(hooks).hasValue(2);
        assertThat(bridges).hasValue(2);
        assertThat(strategy.results)
                .singleElement()
                .satisfies(result -> assertThat(result.isSuccess()).isEqualTo(!failed));
        assertThat(strategy.closed).hasValue(1);
    }

    private Client wrap(Client transport) {
        return new RpcFeignCapability(
                        new RpcHookChain(List.of()),
                        context -> Map.of("traceparent", "old-bridge", "x-business", "preserved"),
                        properties,
                        strategy)
                .enrich(transport);
    }

    private static Request request() {
        return Request.create(
                Request.HttpMethod.GET,
                "http://example.test",
                Map.of(),
                null,
                StandardCharsets.UTF_8,
                null);
    }

    @Test
    void customSubclassEnrichIsIdempotentAndKeepsHookOutsideSpan() throws IOException {
        RecordingStrategy strategy = new RecordingStrategy();
        AtomicInteger sends = new AtomicInteger();
        List<String> events = new ArrayList<>();
        Client transport =
                (req, options) -> {
                    sends.incrementAndGet();
                    events.add("transport.send");
                    return response(req, 200);
                };
        FeignProperties properties = new FeignProperties();
        RpcHookChain hooks =
                new RpcHookChain(
                        List.of(
                                new com.yggdrasil.labs.rpc.core.hook.RpcHook() {
                                    @Override
                                    public void before(
                                            com.yggdrasil.labs.rpc.core.context.RpcCallContext
                                                    context) {
                                        events.add("hook.before:started=" + strategy.started);
                                    }

                                    @Override
                                    public void after(
                                            com.yggdrasil.labs.rpc.core.context.RpcCallContext
                                                    context,
                                            RpcCallResult result) {
                                        events.add(
                                                "hook.after:finished=" + strategy.results.size());
                                    }
                                }));
        RpcFeignClient subclass =
                new RpcFeignClient(
                        transport,
                        hooks,
                        new com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge(),
                        properties) {
                    @Override
                    public Response execute(Request req, Request.Options options)
                            throws IOException {
                        return super.execute(req, options);
                    }
                };
        RpcFeignCapability capability =
                new RpcFeignCapability(
                        new RpcHookChain(List.of()),
                        new com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge(),
                        properties,
                        strategy);
        Client enrichedOnce = capability.enrich(subclass);
        Client enrichedTwice = capability.enrich(enrichedOnce);
        assertThat(enrichedTwice).isSameAs(enrichedOnce);

        Response response = enrichedTwice.execute(request(), new Request.Options());
        assertThat(response.status()).isEqualTo(200);
        assertThat(sends).hasValue(1);
        assertThat(strategy.started).isEqualTo(1);
        assertThat(events)
                .containsExactly(
                        "hook.before:started=0", "transport.send", "hook.after:finished=1");
        assertThat(strategy.results)
                .singleElement()
                .satisfies(r -> assertThat(r.isSuccess()).isTrue());
        assertThat(strategy.statuses).containsExactly(OptionalInt.of(200));
    }

    @Test
    void injectContextDeduplicatesCaseInsensitivelyAndIgnoresNullValues() throws IOException {
        RecordingStrategy strategy = new RecordingStrategy();
        java.util.concurrent.atomic.AtomicReference<Map<String, java.util.Collection<String>>>
                captured = new java.util.concurrent.atomic.AtomicReference<>();
        Client transport =
                (req, options) -> {
                    captured.set(req.headers());
                    return response(req, 200);
                };
        java.util.Map<String, String> injected = new java.util.LinkedHashMap<>();
        injected.put("X-Request-Id", "new-req");
        injected.put("X-Null-Header", null);
        RpcFeignClient client =
                new RpcFeignClient(
                        transport,
                        new RpcHookChain(List.of()),
                        ctx -> injected,
                        new FeignProperties(),
                        strategy);
        Request req =
                Request.create(
                        Request.HttpMethod.GET,
                        "http://example.test",
                        Map.of("x-request-id", List.of("old-req")),
                        null,
                        StandardCharsets.UTF_8,
                        null);
        client.execute(req, new Request.Options());
        assertThat(captured.get()).containsEntry("X-Request-Id", List.of("new-req"));
        assertThat(captured.get()).doesNotContainKeys("x-request-id", "X-Null-Header");
    }

    @Test
    void capabilityRejectsUnsupportedClientDefaultEarly() {
        RpcFeignCapability capability =
                new RpcFeignCapability(
                        new RpcHookChain(List.of()),
                        new com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge(),
                        new FeignProperties(),
                        new RecordingStrategy());
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> capability.enrich(new Client.Default(null, null)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Response response(Request request, int status) {
        return Response.builder().request(request).status(status).headers(Map.of()).build();
    }

    interface Echo {
        @RequestLine("GET /ping")
        void ping();
    }

    static class RecordingStrategy implements RpcTracingStrategy {
        final List<RpcCallResult> results = new ArrayList<>();
        final List<OptionalInt> statuses = new ArrayList<>();
        final AtomicInteger closed = new AtomicInteger();
        int started;
        boolean failOnFinish;
        boolean failOnClose;

        @Override
        public RpcTraceCall startClient(RpcCallMetadata call, BiConsumer<String, String> writer) {
            writer.accept("traceparent", "attempt-" + ++started);
            writer.accept("tracestate", null);
            return new RpcTraceCall() {
                @Override
                public RpcTraceScope openScope() {
                    return () -> {
                        closed.incrementAndGet();
                        if (failOnClose) {
                            throw new IllegalStateException("close");
                        }
                    };
                }

                @Override
                public void finish(RpcCallResult result, OptionalInt status) {
                    results.add(result);
                    statuses.add(status);
                    if (failOnFinish) {
                        throw new IllegalStateException("finish");
                    }
                }
            };
        }

        @Override
        public RpcTraceCall startServer(RpcCallMetadata call, Function<String, String> reader) {
            throw new UnsupportedOperationException("客户端用例不创建服务端调用");
        }
    }
}
