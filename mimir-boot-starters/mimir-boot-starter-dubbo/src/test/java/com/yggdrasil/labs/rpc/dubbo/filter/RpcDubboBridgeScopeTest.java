package com.yggdrasil.labs.rpc.dubbo.filter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.filter.FilterChainBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.MDC;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.tracing.rpc.OtelRpcTracingStrategy;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class RpcDubboBridgeScopeTest {
    private static final String REMOTE_TRACE = "0123456789abcdef0123456789abcdef";
    private static final String EXTRA_KEY = "businessScope";
    private static final String TENANT = "tenant-one";
    private final ThreadLocal<String> extra = new ThreadLocal<>();
    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private final SdkTracerProvider provider =
            SdkTracerProvider.builder()
                    .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                    .build();
    private final MarkerBridge bridge = new MarkerBridge();
    private final AtomicInteger before = new AtomicInteger();
    private final AtomicInteger after = new AtomicInteger();
    private final AtomicInteger errors = new AtomicInteger();
    private final AtomicInteger cleanup = new AtomicInteger();
    private boolean useCustomBridge = true;
    private String expectedRequestId = "joint-request";

    @AfterEach
    void close() {
        RpcDubboSupportHolder.set(null, null, null);
        extra.remove();
        MDC.clear();
        provider.close();
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void customBridgeSurvivesAlongsideTracingAndRestoresBothThreads(boolean delayed, boolean failed)
            throws Exception {
        verifyBridgeScope(delayed, failed);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void customBridgeCanReplaceValidInboundRequestId(boolean delayed, boolean failed)
            throws Exception {
        expectedRequestId = "bridge-replaced-request";
        bridge.replacementRequestId = expectedRequestId;
        verifyBridgeScope(delayed, failed);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void defaultBridgeRetainsInboundRequestIdInBothThreads(boolean delayed, boolean failed)
            throws Exception {
        useCustomBridge = false;
        verifyBridgeScope(delayed, failed);
    }

    @SuppressWarnings("PMD.UnusedLocalVariable") // 测试作用域通过关闭恢复完成线程的原 Span。
    private void verifyBridgeScope(boolean delayed, boolean failed) throws Exception {
        install();
        seed("caller");
        Map<String, String> callerMdc = MDC.getCopyOfContextMap();
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("run");
        invocation.setAttachment("traceparent", "00-" + REMOTE_TRACE + "-0123456789abcdef-01");
        invocation.setAttachment("tracestate", "tenant=one");
        invocation.setAttachment("X-Trace-Id", "legacy-trace");
        invocation.setAttachment("X-Request-Id", "joint-request");
        invocation.setAttachment(EXTRA_KEY, TENANT);
        invocation.setAttachment("baggage", "business=value");
        CompletableFuture<AppResponse> future = new CompletableFuture<>();
        AsyncRpcResult original = new AsyncRpcResult(future, invocation);
        RuntimeException failure = new IllegalArgumentException("business result failure");
        if (!delayed) {
            future.complete(failed ? new AppResponse(failure) : new AppResponse("ok"));
        }
        Invoker<Runnable> terminal = terminal(original);

        assertThat(chain(terminal).invoke(invocation)).isSameAs(original);
        assertRestored("caller", callerMdc);
        assertThat(Span.current().getSpanContext().isValid()).isFalse();
        if (delayed) {
            assertThat(exporter.getFinishedSpanItems()).isEmpty();
            assertThat(after).hasValue(0);
            assertThat(errors).hasValue(0);
            var worker = Executors.newSingleThreadExecutor();
            try {
                worker.submit(
                                () -> {
                                    seed("worker");
                                    Map<String, String> workerMdc = MDC.getCopyOfContextMap();
                                    Span previous =
                                            provider.get("bridge-scope")
                                                    .spanBuilder("worker-prior")
                                                    .startSpan();
                                    try (var ignored = previous.makeCurrent()) {
                                        future.complete(
                                                failed
                                                        ? new AppResponse(failure)
                                                        : new AppResponse("ok"));
                                        assertThat(Span.current().getSpanContext())
                                                .isEqualTo(previous.getSpanContext());
                                        assertRestored("worker", workerMdc);
                                    } finally {
                                        previous.end();
                                        extra.remove();
                                        MDC.clear();
                                    }
                                })
                        .get(5, TimeUnit.SECONDS);
            } finally {
                worker.shutdownNow();
            }
        }

        assertThat(before).hasValue(1);
        assertThat(after).hasValue(failed ? 0 : 1);
        assertThat(errors).hasValue(failed ? 1 : 0);
        assertThat(cleanup).hasValue(1);
        assertThat(bridge.carriers)
                .hasSize(useCustomBridge ? 2 : 0)
                .allSatisfy(
                        carrier -> {
                            assertThat(carrier)
                                    .containsEntry(EXTRA_KEY, TENANT)
                                    .containsEntry("X-Request-Id", "joint-request")
                                    .containsEntry("baggage", "business=value")
                                    .doesNotContainKeys("traceparent", "tracestate");
                        });
        assertThat(bridge.closed).hasValue(useCustomBridge ? 2 : 0);
        assertThat(
                        exporter.getFinishedSpanItems().stream()
                                .filter(span -> span.getKind() == SpanKind.SERVER)
                                .toList())
                .singleElement()
                .satisfies(
                        span -> {
                            assertThat(span.getTraceId()).isEqualTo(REMOTE_TRACE);
                            assertThat(span.getParentSpanId()).isEqualTo("0123456789abcdef");
                            assertThat(span.getStatus().getStatusCode())
                                    .isEqualTo(failed ? StatusCode.ERROR : StatusCode.UNSET);
                        });
        assertRestored("caller", callerMdc);
    }

    private void install() {
        RpcHook hook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        assertCurrent();
                        before.incrementAndGet();
                    }

                    @Override
                    public void after(RpcCallContext context, RpcCallResult result) {
                        assertCurrent();
                        after.incrementAndGet();
                    }

                    @Override
                    public void onError(RpcCallContext context, RpcCallResult result) {
                        assertCurrent();
                        errors.incrementAndGet();
                    }

                    @Override
                    public void cleanup(RpcCallContext context) {
                        assertCurrent();
                        cleanup.incrementAndGet();
                    }
                };
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of(hook)),
                useCustomBridge ? bridge : new MdcRpcTracerBridge(),
                new DubboProperties(),
                new OtelRpcTracingStrategy(provider.get("bridge-scope")));
    }

    private Invoker<Runnable> terminal(Result response) {
        return new Invoker<>() {
            @Override
            public Class<Runnable> getInterface() {
                return Runnable.class;
            }

            @Override
            public URL getUrl() {
                return URL.valueOf("dubbo://localhost:20880/test?side=provider");
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public Result invoke(Invocation invocation) {
                assertCurrent();
                assertThat(invocation.getAttachment("traceparent"))
                        .startsWith("00-" + REMOTE_TRACE);
                assertThat(invocation.getAttachment("tracestate")).isEqualTo("tenant=one");
                return response;
            }

            @Override
            public void destroy() {
                /* 测试不持有网络资源。 */
            }
        };
    }

    private static Invoker<Runnable> chain(Invoker<Runnable> terminal) {
        List<Filter> filters = List.of(new RpcDubboProviderTracingFilter(), new RpcDubboFilter());
        Invoker<Runnable> last = terminal;
        for (int index = filters.size() - 1; index >= 0; index--) {
            last =
                    new FilterChainBuilder.CopyOfFilterChainNode<>(
                            terminal, last, filters.get(index));
        }
        return new FilterChainBuilder.CallbackRegistrationInvoker<>(last, filters);
    }

    private void assertCurrent() {
        if (useCustomBridge) {
            assertThat(extra.get()).isEqualTo(TENANT);
            assertThat(MDC.get(EXTRA_KEY)).isEqualTo(TENANT);
        }
        assertThat(Span.current().getSpanContext().getTraceId()).isEqualTo(REMOTE_TRACE);
        assertThat(MDC.get("traceId")).isEqualTo(REMOTE_TRACE);
        assertThat(MDC.get("spanId")).isEqualTo(Span.current().getSpanContext().getSpanId());
        assertThat(MDC.get("requestId")).isEqualTo(expectedRequestId);
    }

    private void seed(String owner) {
        extra.set(owner);
        MDC.put(EXTRA_KEY, owner);
        MDC.put("traceId", owner + "-trace");
        MDC.put("spanId", owner + "-span");
        MDC.put("requestId", owner + "-request");
        MDC.put("untouched", owner + "-other");
    }

    private void assertRestored(String owner, Map<String, String> mdc) {
        assertThat(extra.get()).isEqualTo(owner);
        assertThat(MDC.getCopyOfContextMap()).isEqualTo(mdc);
    }

    private final class MarkerBridge implements RpcTracerBridge {
        private final MdcRpcTracerBridge legacy = new MdcRpcTracerBridge();
        private final List<Map<String, String>> carriers = new ArrayList<>();
        private final AtomicInteger closed = new AtomicInteger();
        private String replacementRequestId;

        @Override
        public Map<String, String> inject(RpcCallContext context) {
            return legacy.inject(context);
        }

        @Override
        public RpcTraceScope extractScope(RpcCallContext context, Map<String, String> carrier) {
            carriers.add(Map.copyOf(carrier));
            RpcTraceScope legacyScope = legacy.extractScope(context, carrier);
            if (replacementRequestId != null) {
                MDC.put("requestId", replacementRequestId);
            }
            String previous = extra.get();
            String previousMdc = MDC.get(EXTRA_KEY);
            extra.set(carrier.get(EXTRA_KEY));
            MDC.put(EXTRA_KEY, carrier.get(EXTRA_KEY));
            return () -> {
                try {
                    legacyScope.close();
                } finally {
                    closed.incrementAndGet();
                    if (previous == null) extra.remove();
                    else extra.set(previous);
                    if (previousMdc == null) MDC.remove(EXTRA_KEY);
                    else MDC.put(EXTRA_KEY, previousMdc);
                }
            };
        }
    }
}
