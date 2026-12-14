package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.cluster.LoadBalance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.tracing.rpc.OtelRpcTracingStrategy;

import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class RpcDubboNetworkTracingTest {
    private final List<DubboBootstrap> bootstraps = new ArrayList<>();
    private final InMemorySpanExporter exporter = InMemorySpanExporter.create();
    private final SdkTracerProvider provider =
            SdkTracerProvider.builder()
                    .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                    .build();
    private static final List<String> RECEIVED = new CopyOnWriteArrayList<>();
    private static final List<Integer> SELECTED_PORTS = new CopyOnWriteArrayList<>();

    @AfterEach
    void tearDown() {
        try (provider) {
            for (int i = bootstraps.size() - 1; i >= 0; i--) {
                try {
                    bootstraps.get(i).stop();
                } catch (RuntimeException ignored) {
                    // 确保单个 bootstrap 停止失败不影响后续状态清理。
                }
            }
        } finally {
            RECEIVED.clear();
            SELECTED_PORTS.clear();
            RpcDubboSupportHolder.set(null, null, null);
            org.slf4j.MDC.clear();
        }
    }

    private DubboBootstrap bootstrap(String name, boolean nativeRegistry) {
        DubboBootstrap bootstrap = DubboBootstrap.newInstance();
        bootstraps.add(bootstrap);
        bootstrap
                .getApplicationModel()
                .modelEnvironment()
                .updateAppConfigMap(Map.of("dubbo.service.shutdown.wait", "100"));
        ApplicationConfig application = new ApplicationConfig(name);
        application.setQosEnable(false);
        bootstrap.application(application).registry(new RegistryConfig("N/A"));
        if (nativeRegistry) {
            bootstrap
                    .getApplicationModel()
                    .getBeanFactory()
                    .registerBean(ObservationRegistry.create());
        }
        return bootstrap;
    }

    private URL export(boolean failure, boolean nativeRegistry) {
        DubboBootstrap bootstrap =
                bootstrap("dubbo-network-provider-" + bootstraps.size(), nativeRegistry);
        bootstrap
                .getApplicationModel()
                .getDefaultModule()
                .getExtensionLoader(Filter.class)
                .addExtension("retryable-test-failure", RetryableFailureFilter.class);
        ProtocolConfig protocol =
                new ProtocolConfig(
                        "dubbo", org.apache.dubbo.common.utils.NetUtils.getAvailablePort());
        protocol.setHost("127.0.0.1");
        ServiceConfig<Echo> service = new ServiceConfig<>();
        service.setInterface(Echo.class);
        service.setRef(() -> "ok");
        service.setScope("remote");
        service.setProtocol(protocol);
        service.setParameters(Map.of("test.failure", Boolean.toString(failure)));
        service.setFilter("retryable-test-failure");
        bootstrap.protocol(protocol).service(service).start();
        return service.getExportedUrls().get(0);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void oneClusterClientCoversTwoRealProviders(boolean nativeRegistry, boolean finalFailure) {
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of()),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                new OtelRpcTracingStrategy(provider.get("dubbo-network-test")));
        URL first = export(true, nativeRegistry);
        URL second = export(finalFailure, nativeRegistry);
        DubboBootstrap consumer = bootstrap("dubbo-network-consumer", nativeRegistry);
        consumer.getApplicationModel()
                .getExtensionLoader(LoadBalance.class)
                .addExtension("first-failure-test", FirstFailureLoadBalance.class);
        ReferenceConfig<Echo> reference = new ReferenceConfig<>();
        reference.setInterface(Echo.class);
        reference.setInjvm(false);
        reference.setUrl(first.toFullString() + ";" + second.toFullString());
        reference.setRetries(1);
        reference.setLoadbalance("first-failure-test");
        consumer.reference(reference).start();
        if (finalFailure) {
            assertThatThrownBy(() -> reference.get().call()).isInstanceOf(RpcException.class);
        } else {
            assertThat(reference.get().call()).isEqualTo("ok");
        }
        var spans = exporter.getFinishedSpanItems();
        assertThat(spans).hasSize(3);
        var client =
                spans.stream()
                        .filter(span -> span.getKind() == SpanKind.CLIENT)
                        .findFirst()
                        .orElseThrow();
        var servers = spans.stream().filter(span -> span.getKind() == SpanKind.SERVER).toList();
        assertThat(servers)
                .hasSize(2)
                .allSatisfy(
                        server -> {
                            assertThat(server.getParentSpanId()).isEqualTo(client.getSpanId());
                            assertThat(server.getTraceId()).isEqualTo(client.getTraceId());
                            assertThat(server.getStartEpochNanos())
                                    .isGreaterThanOrEqualTo(client.getStartEpochNanos());
                            assertThat(server.getEndEpochNanos())
                                    .isLessThanOrEqualTo(client.getEndEpochNanos());
                        });
        assertThat(RECEIVED)
                .hasSize(2)
                .allSatisfy(parent -> assertThat(parent).contains(client.getSpanId()));
        assertThat(client.getStatus().getStatusCode())
                .isEqualTo(finalFailure ? StatusCode.ERROR : StatusCode.UNSET);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedConnectionBeforeFirstProviderLeavesOnlyOneServer(boolean nativeRegistry)
            throws IOException {
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of()),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                new OtelRpcTracingStrategy(provider.get("dubbo-network-test")));
        URL reached = export(false, nativeRegistry);
        int closedPort;
        try (var reservation = new ServerSocket(0)) {
            closedPort = reservation.getLocalPort();
        }
        URL unreachable = reached.setPort(closedPort).addParameter("test.failure", true);
        DubboBootstrap consumer = bootstrap("dubbo-network-consumer", nativeRegistry);
        consumer.getApplicationModel()
                .getExtensionLoader(LoadBalance.class)
                .addExtension("first-failure-test", FirstFailureLoadBalance.class);
        ReferenceConfig<Echo> reference = new ReferenceConfig<>();
        reference.setInterface(Echo.class);
        reference.setInjvm(false);
        reference.setCheck(false);
        reference.setLazy(true);
        reference.setParameters(
                Map.of("cluster.availablecheck", "false", "send.reconnect", "true"));
        reference.setUrl(unreachable.toFullString() + ";" + reached.toFullString());
        reference.setRetries(1);
        reference.setLoadbalance("first-failure-test");
        consumer.reference(reference).start();

        assertThat(reference.get().call()).isEqualTo("ok");
        assertThat(SELECTED_PORTS).isNotEmpty().first().isEqualTo(closedPort);
        var spans = exporter.getFinishedSpanItems();
        assertThat(spans).hasSize(2);
        var client =
                spans.stream()
                        .filter(span -> span.getKind() == SpanKind.CLIENT)
                        .findFirst()
                        .orElseThrow();
        assertThat(spans.stream().filter(span -> span.getKind() == SpanKind.SERVER))
                .singleElement()
                .satisfies(
                        server ->
                                assertThat(server.getParentSpanId()).isEqualTo(client.getSpanId()));
        assertThat(RECEIVED)
                .singleElement()
                .satisfies(parent -> assertThat(parent).contains(client.getSpanId()));
    }

    public interface Echo {
        String call();
    }

    @Activate(order = 100)
    public static class RetryableFailureFilter implements Filter {
        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            RECEIVED.add(invocation.getAttachment("traceparent"));
            if (invoker.getUrl().getParameter("test.failure", false)) {
                throw new RpcException(
                        RpcException.NETWORK_EXCEPTION, "test retryable transport failure");
            }
            return invoker.invoke(invocation);
        }
    }

    public static class FirstFailureLoadBalance implements LoadBalance {
        @Override
        public <T> Invoker<T> select(List<Invoker<T>> invokers, URL url, Invocation invocation) {
            Invoker<T> selected =
                    invokers.stream()
                            .filter(invoker -> invoker.getUrl().getParameter("test.failure", false))
                            .findFirst()
                            .orElse(invokers.get(0));
            SELECTED_PORTS.add(selected.getUrl().getPort());
            return selected;
        }
    }
}
