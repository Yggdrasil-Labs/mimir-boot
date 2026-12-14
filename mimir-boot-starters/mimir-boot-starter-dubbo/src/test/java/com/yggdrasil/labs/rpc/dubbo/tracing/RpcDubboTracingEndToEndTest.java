package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.PenetrateAttachmentSelector;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.tracing.rpc.OtelRpcTracingStrategy;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class RpcDubboTracingEndToEndTest {
    private DubboBootstrap bootstrap;
    private SdkTracerProvider provider;
    private InMemorySpanExporter exporter;
    private final AtomicInteger nativeObservations = new AtomicInteger();

    @BeforeEach
    void setUp() {
        bootstrap = DubboBootstrap.newInstance();
        bootstrap
                .getApplicationModel()
                .modelEnvironment()
                .updateAppConfigMap(Map.of("dubbo.service.shutdown.wait", "100"));
        exporter = InMemorySpanExporter.create();
        provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                        .build();
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of()),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                new OtelRpcTracingStrategy(provider.get("dubbo-test")));
    }

    @AfterEach
    @SuppressWarnings("PMD.UnusedLocalVariable") // 通过 try-with-resources 确保 provider 在清理链中释放。
    void tearDown() {
        try (SdkTracerProvider ignored = provider) {
            if (bootstrap != null) {
                bootstrap.stop();
            }
        } finally {
            RpcDubboSupportHolder.set(null, null, null);
            RpcContext.removeClientAttachment();
            RpcContext.removeServerAttachment();
            RpcContext.removeServerContext();
            RpcContext.removeServiceContext();
            org.slf4j.MDC.clear();
        }
    }

    private void registerNativeRegistry(boolean nativeRegistry) {
        if (nativeRegistry) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(
                            new ObservationHandler<Observation.Context>() {
                                @Override
                                public boolean supportsContext(Observation.Context context) {
                                    return true;
                                }

                                @Override
                                public void onStart(Observation.Context context) {
                                    nativeObservations.incrementAndGet();
                                }
                            });
            bootstrap.getApplicationModel().getBeanFactory().registerBean(registry);
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "false,false",
        "false,true",
        "true,false",
        "true,true"
    })
    void cachedProviderResponseKeepsServerSpanAndBusinessFilterCallbacks(
            boolean nativeRegistry, boolean rejectCachedResponse) {
        registerNativeRegistry(nativeRegistry);
        AtomicInteger businessCalls = new AtomicInteger();
        ProtocolConfig protocol = new ProtocolConfig("injvm");
        ServiceConfig<Downstream> service = new ServiceConfig<>();
        service.setInterface(Downstream.class);
        service.setRef(
                () -> {
                    businessCalls.incrementAndGet();
                    return "business";
                });
        service.setParameters(
                Map.of(
                        "business.cached-response",
                        "true",
                        "business.reject-cached-response",
                        Boolean.toString(rejectCachedResponse)));
        service.setProtocol(protocol);
        ReferenceConfig<Downstream> reference = new ReferenceConfig<>();
        reference.setInterface(Downstream.class);
        reference.setInjvm(true);
        bootstrap
                .application(new ApplicationConfig("dubbo-tracing-cached-response-test"))
                .protocol(protocol)
                .service(service)
                .reference(reference)
                .start();

        if (rejectCachedResponse) {
            assertThatThrownBy(() -> reference.get().call()).hasMessageContaining("缓存记录已失效");
        } else {
            assertThat(reference.get().call()).isEqualTo("cached");
        }
        assertThat(businessCalls).hasValue(0);
        CachedResponseFilter filter =
                (CachedResponseFilter)
                        bootstrap
                                .getApplicationModel()
                                .getDefaultModule()
                                .getExtensionLoader(Filter.class)
                                .getExtension("businessCachedResponse");
        assertThat(filter.responses).hasValue(1);
        assertThat(filter.activeSpan).isNotNull();
        assertThat(exporter.getFinishedSpanItems()).hasSize(2);
        var server =
                exporter.getFinishedSpanItems().stream()
                        .filter(span -> span.getKind() == SpanKind.SERVER)
                        .findFirst()
                        .orElseThrow();
        var client =
                exporter.getFinishedSpanItems().stream()
                        .filter(span -> span.getKind() == SpanKind.CLIENT)
                        .findFirst()
                        .orElseThrow();
        assertThat(server.getSpanContext()).isEqualTo(filter.activeSpan);
        assertThat(server.getParentSpanId()).isEqualTo(client.getSpanId());
        assertThat(server.getStatus().getStatusCode())
                .isEqualTo(rejectCachedResponse ? StatusCode.ERROR : StatusCode.UNSET);
        assertThat(nativeObservations).hasValue(0);
        assertThat(Span.current().getSpanContext().isValid()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void originalBusinessFutureCancellationEndsOnlyClientUntilProviderCompletes(
            boolean nativeRegistry) {
        registerNativeRegistry(nativeRegistry);
        AtomicReference<CompletableFuture<String>> serverFuture = new AtomicReference<>();
        ProtocolConfig protocol = new ProtocolConfig("injvm");
        ServiceConfig<AsyncService> service = new ServiceConfig<>();
        service.setInterface(AsyncService.class);
        service.setRef(
                () -> {
                    CompletableFuture<String> pending = new CompletableFuture<>();
                    serverFuture.set(pending);
                    return pending;
                });
        service.setProtocol(protocol);
        ReferenceConfig<AsyncService> reference = new ReferenceConfig<>();
        reference.setInterface(AsyncService.class);
        reference.setInjvm(true);
        bootstrap
                .application(new ApplicationConfig("dubbo-tracing-future-test"))
                .protocol(protocol)
                .service(service)
                .reference(reference)
                .start();

        CompletableFuture<String> businessFuture = reference.get().call();
        assertThat(serverFuture.get()).isNotNull().isNotDone();
        assertThat(exporter.getFinishedSpanItems()).isEmpty();
        assertThat(businessFuture.cancel(false)).isTrue();
        assertThat(exporter.getFinishedSpanItems()).hasSize(1);
        var client = exporter.getFinishedSpanItems().get(0);
        assertThat(client.getKind()).isEqualTo(SpanKind.CLIENT);
        assertThat(client.getStatus().getStatusCode()).isEqualTo(StatusCode.ERROR);
        assertThat(serverFuture.get()).isNotDone();
        serverFuture.get().complete("late-success");
        assertThat(exporter.getFinishedSpanItems()).hasSize(2);
        var server =
                exporter.getFinishedSpanItems().stream()
                        .filter(span -> span.getKind() == SpanKind.SERVER)
                        .findFirst()
                        .orElseThrow();
        assertThat(server.getParentSpanId()).isEqualTo(client.getSpanId());
        assertThat(server.getTraceId()).isEqualTo(client.getTraceId());
        assertThat(server.getStatus().getStatusCode()).isEqualTo(StatusCode.UNSET);
        assertThat(nativeObservations.get()).isZero();
    }

    @ParameterizedTest
    @CsvSource({
        "true,false,false",
        "true,false,true",
        "true,true,false",
        "true,true,true",
        "false,false,false",
        "false,true,false"
    })
    @SuppressWarnings("PMD.UnusedLocalVariable") // scope 界定测试的上游追踪上下文。
    void nestedCallsKeepAttachmentAndReverseSelectionSemantics(
            boolean tracing, boolean applicationSelector, boolean nativeRegistry) {
        registerNativeRegistry(nativeRegistry);
        RpcDubboSupportHolder.current().properties().setContextPropagationEnabled(tracing);
        if (applicationSelector) {
            bootstrap
                    .getApplicationModel()
                    .getExtensionLoader(PenetrateAttachmentSelector.class)
                    .addExtension(
                            "application",
                            DubboTracingAttachmentSelectorTest.ApplicationSelector.class);
        }
        List<Map<String, Object>> received = new ArrayList<>();
        AtomicReference<Map<String, Object>> middleInput = new AtomicReference<>();
        ProtocolConfig protocol = new ProtocolConfig("injvm");
        ServiceConfig<Downstream> downstreamService = new ServiceConfig<>();
        downstreamService.setInterface(Downstream.class);
        downstreamService.setProtocol(protocol);
        downstreamService.setRef(
                () -> {
                    received.add(
                            new LinkedHashMap<>(
                                    RpcContext.getServerAttachment().getObjectAttachments()));
                    RpcContext.getServerResponseContext().setAttachment("reply-marker", "c1");
                    RpcContext.getServerResponseContext().setAttachment("extra", "c-extra");
                    return "ok";
                });
        ReferenceConfig<Downstream> downstream = new ReferenceConfig<>();
        downstream.setInterface(Downstream.class);
        downstream.setInjvm(true);
        ServiceConfig<Middle> middleService = new ServiceConfig<>();
        middleService.setInterface(Middle.class);
        middleService.setProtocol(protocol);
        middleService.setRef(
                () -> {
                    middleInput.set(
                            new LinkedHashMap<>(
                                    RpcContext.getServerAttachment().getObjectAttachments()));
                    downstream.get().call();
                    RpcContext.getClientAttachment().setAttachment("baggage", "explicit-b");
                    downstream.get().call();
                    RpcContext.getServerResponseContext().setAttachment("b-marker", "b1");
                    return "ok";
                });
        ReferenceConfig<Middle> middle = new ReferenceConfig<>();
        middle.setInterface(Middle.class);
        middle.setInjvm(true);
        bootstrap
                .application(new ApplicationConfig("dubbo-tracing-attachments-test"))
                .protocol(protocol)
                .service(downstreamService)
                .service(middleService)
                .reference(downstream)
                .reference(middle)
                .start();
        RpcContext.getClientAttachment().setAttachment("baggage", "from-a");
        RpcContext.getClientAttachment().setAttachment("business", "from-a");
        RpcContext.getClientAttachment().setAttachment("tracestate", "vendor=kept");
        var parent =
                SpanContext.create(
                        "11111111111111111111111111111111",
                        "2222222222222222",
                        TraceFlags.getSampled(),
                        TraceState.builder().put("vendor", "kept").build());
        try (var scope = Context.root().with(Span.wrap(parent)).makeCurrent()) {
            assertThat(middle.get().call()).isEqualTo("ok");
        }
        assertThat(middleInput.get())
                .containsEntry("baggage", "from-a")
                .containsEntry("business", "from-a");
        assertThat(received).hasSize(2);
        assertThat(received.get(0)).containsEntry("business", "from-a");
        if (tracing || applicationSelector) {
            assertThat(received.get(0)).doesNotContainKey("baggage");
        } else {
            assertThat(received.get(0)).containsEntry("baggage", "from-a");
        }
        assertThat(received.get(1)).containsEntry("baggage", "explicit-b");
        assertThat(RpcContext.getClientResponseContext().getObjectAttachments())
                .containsEntry("reply-marker", "c1")
                .containsEntry("b-marker", "b1");
        if (applicationSelector) {
            assertThat(RpcContext.getClientResponseContext().getObjectAttachments())
                    .doesNotContainKey("extra");
        } else {
            assertThat(RpcContext.getClientResponseContext().getObjectAttachments())
                    .containsEntry("extra", "c-extra");
        }
        if (tracing) {
            assertThat(received)
                    .allSatisfy(
                            carrier ->
                                    assertThat(carrier).containsEntry("tracestate", "vendor=kept"));
            assertThat(exporter.getFinishedSpanItems()).hasSize(6);
            for (Map<String, Object> carrier : received) {
                String parentId = carrier.get("traceparent").toString().split("-")[2];
                assertThat(exporter.getFinishedSpanItems())
                        .anySatisfy(
                                span -> {
                                    assertThat(span.getKind()).isEqualTo(SpanKind.CLIENT);
                                    assertThat(span.getSpanId()).isEqualTo(parentId);
                                });
                assertThat(exporter.getFinishedSpanItems())
                        .anySatisfy(
                                span -> {
                                    assertThat(span.getKind()).isEqualTo(SpanKind.SERVER);
                                    assertThat(span.getParentSpanId()).isEqualTo(parentId);
                                });
            }
        } else {
            assertThat(exporter.getFinishedSpanItems()).isEmpty();
        }
    }

    public interface Downstream {
        String call();
    }

    public interface Middle {
        String call();
    }

    public interface AsyncService {
        CompletableFuture<String> call();
    }

    /** 模拟提供端命中业务缓存，在治理过滤器之前返回正常结果。 */
    @Activate(group = CommonConstants.PROVIDER, value = "business.cached-response", order = -19000)
    public static final class CachedResponseFilter implements Filter, Filter.Listener {
        final AtomicInteger responses = new AtomicInteger();
        SpanContext activeSpan;

        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            activeSpan = Span.current().getSpanContext();
            return new AsyncRpcResult(
                    CompletableFuture.completedFuture(new AppResponse("cached")), invocation);
        }

        @Override
        public void onResponse(Result result, Invoker<?> invoker, Invocation invocation) {
            responses.incrementAndGet();
            if (invoker.getUrl().getParameter("business.reject-cached-response", false)) {
                result.setException(new IllegalStateException("缓存记录已失效"));
            }
        }

        @Override
        public void onError(Throwable error, Invoker<?> invoker, Invocation invocation) {
            throw new AssertionError("业务缓存应正常返回", error);
        }
    }
}
