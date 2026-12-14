package com.yggdrasil.labs.rpc.feign.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.cloud.openfeign.FeignClientFactory;
import org.springframework.cloud.openfeign.clientconfig.FeignClientConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;

import com.yggdrasil.labs.rpc.core.config.RpcCoreAutoConfiguration;
import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.feign.client.RpcFeignCapability;
import com.yggdrasil.labs.rpc.feign.client.RpcFeignClient;
import com.yggdrasil.labs.rpc.feign.client.RpcFeignObservationCapability;

import feign.Capability;
import feign.Client;
import feign.Request;
import feign.Response;
import feign.micrometer.FeignContext;
import feign.micrometer.MicrometerObservationCapability;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;

class FeignTracingNamedClientTest {
    private final ApplicationContextRunner runner = runner(TransportConfiguration.class);

    private static ApplicationContextRunner runner(Class<?> transportConfiguration) {
        return new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                RpcCoreAutoConfiguration.class,
                                FeignAutoConfiguration.class,
                                org.springframework.cloud.openfeign.FeignAutoConfiguration.class))
                .withUserConfiguration(Clients.class, transportConfiguration)
                .withPropertyValues("mimir.boot.tracing.enabled=true");
    }

    @Test
    void legacyClientBeanKeepsItsGovernanceAndGainsOneTracedSend() {
        assertLegacyClient(LegacyClientConfiguration.class, 0);
    }

    @Test
    void legacyClientSubclassKeepsItsOverrideAndBridgeWhileTracingOwnsW3c() {
        assertLegacyClient(LegacySubclassConfiguration.class, 1);
    }

    private static void assertLegacyClient(Class<?> configuration, int overrides) {
        runner(configuration)
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            Counts counts = context.getBean(Counts.class);
                            assertThat(context.getBean(Calls.class).results).hasSize(1);
                            assertThat(counts.observations).hasValue(1);
                            assertThat(counts.sends).hasValue(1);
                            assertThat(counts.hooks).hasValue(0);
                            assertThat(counts.bridges).hasValue(0);
                            assertThat(counts.legacyHooks).hasValue(1);
                            assertThat(counts.legacyBridges).hasValue(1);
                            assertThat(counts.overrides).hasValue(overrides);
                            assertThat(counts.sentHeaders)
                                    .containsEntry("traceparent", List.of("attempt"));
                            assertThat(counts.sentHeaders)
                                    .containsEntry("X-Request-Id", List.of("legacy"));
                        });
    }

    @Test
    void legacyCapabilityBeanGainsTracingAndKeepsOneGovernanceInvocation() {
        runner.withUserConfiguration(LegacyCapabilityConfiguration.class)
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            Counts counts = context.getBean(Counts.class);
                            assertThat(context.getBean(Calls.class).results).hasSize(1);
                            assertThat(counts.observations).hasValue(1);
                            assertThat(counts.sends).hasValue(1);
                            assertThat(counts.hooks).hasValue(1);
                            assertThat(counts.bridges).hasValue(1);
                            assertThat(counts.sentHeaders)
                                    .containsEntry("traceparent", List.of("attempt"));
                        });
    }

    @Test
    void legacyCapabilityWithoutNativeObservationStillTracesActualSend() {
        runner.withUserConfiguration(LegacyCapabilityConfiguration.class)
                .withPropertyValues("spring.cloud.openfeign.micrometer.enabled=false")
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            assertThat(context.getBean(Calls.class).results).hasSize(1);
                            assertThat(context.getBean(Counts.class).sends).hasValue(1);
                        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"enabled", "propagation"})
    void legacyClientInstanceSwitchPreservesNativeTracing(String disabledSwitch) {
        runner(InstanceConfiguredLegacyClientConfiguration.class)
                .withPropertyValues("test.legacy." + disabledSwitch + "=false")
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            assertThat(context.getBean(Calls.class).results).isEmpty();
                            assertThat(context.getBean(Counts.class).nativeStarts).hasValue(1);
                            assertThat(context.getBean(Counts.class).observations).hasValue(1);
                            assertThat(context.getBean(Counts.class).sends).hasValue(1);
                        });
    }

    @Test
    void legacyEntriesKeepNativeObservationWhenGlobalOrProtocolTracingIsDisabled() {
        for (ApplicationContextRunner legacy :
                List.of(
                        runner(LegacyClientConfiguration.class),
                        runner.withUserConfiguration(LegacyCapabilityConfiguration.class))) {
            assertNoAutomaticTracing(legacy.withPropertyValues("mimir.boot.tracing.enabled=false"));
            assertNoAutomaticTracing(
                    legacy.withPropertyValues(
                            "mimir.boot.feign.context-propagation-enabled=false"));
        }
    }

    @Test
    void inheritedLegacyCapabilityDoesNotTraceIsolatedNamedClient() {
        runner.withUserConfiguration(LegacyCapabilityConfiguration.class)
                .run(
                        context -> {
                            context.getBean(Isolated.class).ping();
                            assertThat(context.getBean(Calls.class).results).isEmpty();
                            assertThat(context.getBean(Counts.class).observations).hasValue(1);
                        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void localLegacyCapabilityTracesWithoutInheritingParentConfiguration(
            boolean observationDisabled) {
        ApplicationContextRunner local =
                observationDisabled
                        ? runner.withPropertyValues(
                                "spring.cloud.openfeign.micrometer.enabled=false")
                        : runner;
        local.run(
                context -> {
                    context.getBean(Local.class).ping();
                    assertThat(context.getBean(Calls.class).results).hasSize(1);
                    assertThat(context.getBean(Counts.class).sends).hasValue(1);
                    assertThat(context.getBean(Counts.class).nativeStarts).hasValue(0);
                    assertThat(context.getBean(Counts.class).observations)
                            .hasValue(observationDisabled ? 0 : 1);
                });
    }

    @Test
    void missingGovernanceComponentsPreservesNativeObservation() {
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                FeignAutoConfiguration.class,
                                org.springframework.cloud.openfeign.FeignAutoConfiguration.class))
                .withUserConfiguration(Clients.class, TransportConfiguration.class)
                .withPropertyValues("mimir.boot.tracing.enabled=true")
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            assertThat(context).doesNotHaveBean(RpcFeignCapability.class);
                            assertThat(context.getBean(Calls.class).results).isEmpty();
                            assertThat(context.getBean(Counts.class).observations).hasValue(1);
                            assertThat(
                                            context.getBean(FeignClientFactory.class)
                                                    .getInstance(
                                                            "inherited",
                                                            MicrometerObservationCapability.class))
                                    .isExactlyInstanceOf(MicrometerObservationCapability.class);
                        });
    }

    @Test
    void disabledGlobalTracingIgnoresApplicationStrategy() {
        assertNoAutomaticTracing(runner.withPropertyValues("mimir.boot.tracing.enabled=false"));
    }

    @Test
    void missingGlobalTracingSwitchIgnoresApplicationStrategy() {
        assertNoAutomaticTracing(
                new ApplicationContextRunner()
                        .withConfiguration(
                                AutoConfigurations.of(
                                        RpcCoreAutoConfiguration.class,
                                        FeignAutoConfiguration.class,
                                        org.springframework.cloud.openfeign.FeignAutoConfiguration
                                                .class))
                        .withUserConfiguration(Clients.class, TransportConfiguration.class));
    }

    private static void assertNoAutomaticTracing(ApplicationContextRunner runner) {
        runner.run(
                context -> {
                    context.getBean(Inherited.class).ping();
                    assertThat(context.getBean(Calls.class).results).isEmpty();
                    assertThat(context.getBean(Counts.class).observations).hasValue(1);
                    assertThat(context.getBean(Counts.class).nativeStarts).hasValue(1);
                });
    }

    @Test
    void namedClientReplacesItsOwnObservationAndPreservesCustomCapability() {
        runner.run(
                context -> {
                    context.getBean(Inherited.class).ping();

                    assertThat(context.getBean(Calls.class).results).hasSize(1);
                    assertThat(context.getBean(Counts.class).observations).hasValue(1);
                    assertThat(context.getBean(Counts.class).custom).hasValue(1);
                    assertThat(
                                    context.getBean(FeignClientFactory.class)
                                            .getInstance(
                                                    "inherited",
                                                    MicrometerObservationCapability.class))
                            .isInstanceOf(RpcFeignObservationCapability.class);
                });
    }

    @Test
    void closingParentInheritancePreservesIndependentNativeObservation() {
        runner.run(
                context -> {
                    context.getBean(Isolated.class).ping();

                    assertThat(context.getBean(Calls.class).results).isEmpty();
                    assertThat(context.getBean(Counts.class).observations).hasValue(1);
                    assertThat(
                                    context.getBean(FeignClientFactory.class)
                                            .getInstance(
                                                    "isolated",
                                                    MicrometerObservationCapability.class))
                            .isExactlyInstanceOf(MicrometerObservationCapability.class);
                });
    }

    @Test
    void coreTemplateSwitchDoesNotDisableProtocolTracing() {
        runner.withPropertyValues("mimir.boot.rpc.core.context-propagation-enabled=false")
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            assertThat(context.getBean(Calls.class).results).hasSize(1);
                        });
    }

    @Test
    void disabledProtocolPropagationKeepsNativeObservationAndGovernanceCapability() {
        runner.withPropertyValues("mimir.boot.feign.context-propagation-enabled=false")
                .run(
                        context -> {
                            context.getBean(Inherited.class).ping();
                            assertThat(context.getBean(Calls.class).results).isEmpty();
                            assertThat(context.getBean(Counts.class).observations).hasValue(1);
                            assertThat(
                                            context.getBean(FeignClientFactory.class)
                                                    .getInstance(
                                                            "inherited",
                                                            MicrometerObservationCapability.class))
                                    .isExactlyInstanceOf(MicrometerObservationCapability.class);
                        });
    }

    @Test
    void parentSharedObservationDoesNotDoubleTraceNamedClientWithLocalTransport() {
        runner(InstanceConfiguredLegacyClientConfiguration.class)
                .withUserConfiguration(ParentObservationConfiguration.class)
                .withPropertyValues("test.legacy.enabled=false")
                .run(
                        context -> {
                            context.getBean(LocalTransportClient.class).ping();
                            assertThat(context.getBean(Calls.class).results).hasSize(1);
                            assertThat(context.getBean(Counts.class).nativeStarts).hasValue(0);
                            assertThat(context.getBean(Counts.class).observations).hasValue(1);
                        });
    }

    @Test
    void customSubclassWrappingValidOkHttpTracesInsteadOfRejecting() throws Exception {
        var server =
                com.sun.net.httpserver.HttpServer.create(
                        new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/ping",
                exchange -> {
                    exchange.sendResponseHeaders(204, -1);
                    exchange.close();
                });
        server.start();
        okhttp3.OkHttpClient raw =
                new okhttp3.OkHttpClient.Builder()
                        .retryOnConnectionFailure(false)
                        .followRedirects(false)
                        .followSslRedirects(false)
                        .build();
        try {
            Calls calls = new Calls();
            AtomicInteger subclassOverrides = new AtomicInteger();
            RpcFeignClient subclass =
                    new RpcFeignClient(
                            new feign.okhttp.OkHttpClient(raw),
                            new RpcHookChain(List.of()),
                            context -> Map.of("X-Request-Id", "sub-req"),
                            new FeignProperties()) {
                        @Override
                        public Response execute(Request request, Request.Options options)
                                throws IOException {
                            subclassOverrides.incrementAndGet();
                            return super.execute(request, options);
                        }
                    };
            Client enriched =
                    new RpcFeignCapability(
                                    new RpcHookChain(List.of()),
                                    context -> Map.of(),
                                    new FeignProperties(),
                                    calls)
                            .enrich(subclass);
            Request request =
                    Request.create(
                            Request.HttpMethod.GET,
                            "http://127.0.0.1:" + server.getAddress().getPort() + "/ping",
                            Map.of(),
                            null,
                            null,
                            null);
            Request.Options options =
                    new Request.Options(
                            1,
                            java.util.concurrent.TimeUnit.SECONDS,
                            1,
                            java.util.concurrent.TimeUnit.SECONDS,
                            false);
            Response response = enriched.execute(request, options);
            assertThat(response.status()).isEqualTo(204);
            assertThat(subclassOverrides).hasValue(1);
            assertThat(calls.results).hasSize(1);
        } finally {
            server.stop(0);
            raw.dispatcher().executorService().shutdownNow();
            raw.connectionPool().evictAll();
        }
    }

    @FeignClient(name = "inherited", url = "http://example.test")
    interface Inherited {
        @GetMapping("/ping")
        void ping();
    }

    @FeignClient(
            name = "isolated",
            url = "http://example.test",
            configuration = IsolatedConfiguration.class)
    interface Isolated {
        @GetMapping("/ping")
        void ping();
    }

    @FeignClient(
            name = "local",
            url = "http://example.test",
            configuration = LocalConfiguration.class)
    interface Local {
        @GetMapping("/ping")
        void ping();
    }

    @FeignClient(
            name = "local-transport",
            url = "http://example.test",
            configuration = LocalTransportConfiguration.class)
    interface LocalTransportClient {
        @GetMapping("/ping")
        void ping();
    }

    static class LocalTransportConfiguration {
        @Bean
        Client localTransport(Counts counts) {
            return transportClient(counts);
        }
    }

    static class ParentObservationConfiguration {
        @Bean
        MicrometerObservationCapability parentObservationCapability(ObservationRegistry registry) {
            return new MicrometerObservationCapability(registry);
        }
    }

    static class LocalConfiguration extends IsolatedConfiguration {
        @Bean
        RpcFeignCapability localLegacyCapability(
                RpcHookChain hooks, RpcTracerBridge bridge, FeignProperties properties) {
            return new RpcFeignCapability(hooks, bridge, properties);
        }
    }

    static class IsolatedConfiguration {
        @Bean
        FeignClientConfigurer isolatedConfigurer() {
            return new FeignClientConfigurer() {
                @Override
                public boolean inheritParentConfiguration() {
                    return false;
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableFeignClients(
            clients = {Inherited.class, Isolated.class, Local.class, LocalTransportClient.class})
    static class Clients {
        @Bean
        Calls calls() {
            return new Calls();
        }

        @Bean
        Counts counts() {
            return new Counts();
        }

        @Bean
        RpcHook countingHook(Counts counts) {
            return new RpcHook() {
                @Override
                public void before(RpcCallContext context) {
                    counts.hooks.incrementAndGet();
                }
            };
        }

        @Bean
        RpcTracerBridge countingBridge(Counts counts) {
            return context -> {
                counts.bridges.incrementAndGet();
                return Map.of();
            };
        }

        @Bean
        CountingCapability countingCapability(Counts counts) {
            return new CountingCapability(counts);
        }

        @Bean
        ObservationRegistry observationRegistry(Counts counts) {
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(
                            new ObservationHandler<FeignContext>() {
                                @Override
                                public boolean supportsContext(
                                        io.micrometer.observation.Observation.Context context) {
                                    return context instanceof FeignContext;
                                }

                                @Override
                                public void onStop(FeignContext context) {
                                    counts.observations.incrementAndGet();
                                }
                            });
            registry.observationConfig()
                    .observationHandler(
                            new DefaultTracingObservationHandler(Tracer.NOOP) {
                                @Override
                                public void onStart(
                                        io.micrometer.observation.Observation.Context context) {
                                    counts.nativeStarts.incrementAndGet();
                                    super.onStart(context);
                                }
                            });
            return registry;
        }
    }

    static class TransportConfiguration {
        @Bean
        Client transport(Counts counts) {
            return transportClient(counts);
        }
    }

    static class LegacyClientConfiguration {
        @Bean
        Client transport(Counts counts) {
            return legacyTransport(counts, false);
        }
    }

    static class LegacySubclassConfiguration {
        @Bean
        Client transport(Counts counts) {
            return legacyTransport(counts, true);
        }
    }

    static class InstanceConfiguredLegacyClientConfiguration {
        @Bean
        Client transport(Counts counts, Environment environment) {
            FeignProperties properties = new FeignProperties();
            properties.setEnabled(
                    environment.getProperty("test.legacy.enabled", boolean.class, true));
            properties.setContextPropagationEnabled(
                    environment.getProperty("test.legacy.propagation", boolean.class, true));
            return new RpcFeignClient(
                    transportClient(counts),
                    new RpcHookChain(List.of()),
                    context -> Map.of(),
                    properties);
        }
    }

    private static Client legacyTransport(Counts counts, boolean subclass) {
        RpcHook hook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        counts.legacyHooks.incrementAndGet();
                    }
                };
        RpcHookChain hooks = new RpcHookChain(List.of(hook));
        RpcTracerBridge bridge =
                context -> {
                    counts.legacyBridges.incrementAndGet();
                    return Map.of("traceparent", "old-bridge", "X-Request-Id", "legacy");
                };
        if (subclass) {
            return new RpcFeignClient(
                    transportClient(counts), hooks, bridge, new FeignProperties()) {
                @Override
                public Response execute(Request request, Request.Options options)
                        throws IOException {
                    counts.overrides.incrementAndGet();
                    return super.execute(request, options);
                }
            };
        }
        return new RpcFeignClient(transportClient(counts), hooks, bridge, new FeignProperties());
    }

    static class LegacyCapabilityConfiguration {
        @Bean
        RpcFeignCapability legacyCapability(
                RpcHookChain hooks, RpcTracerBridge bridge, FeignProperties properties) {
            return new RpcFeignCapability(hooks, bridge, properties);
        }
    }

    private static Client transportClient(Counts counts) {
        return (request, options) -> {
            counts.sends.incrementAndGet();
            counts.sentHeaders = request.headers();
            return Response.builder().request(request).status(204).headers(Map.of()).build();
        };
    }

    public static class CountingCapability implements Capability {
        private final Counts counts;

        CountingCapability(Counts counts) {
            this.counts = counts;
        }

        @Override
        public Client enrich(Client client) {
            return (request, options) -> {
                counts.custom.incrementAndGet();
                return client.execute(request, options);
            };
        }
    }

    static class Counts {
        final AtomicInteger observations = new AtomicInteger();
        final AtomicInteger custom = new AtomicInteger();
        final AtomicInteger sends = new AtomicInteger();
        final AtomicInteger hooks = new AtomicInteger();
        final AtomicInteger bridges = new AtomicInteger();
        final AtomicInteger legacyHooks = new AtomicInteger();
        final AtomicInteger legacyBridges = new AtomicInteger();
        final AtomicInteger overrides = new AtomicInteger();
        final AtomicInteger nativeStarts = new AtomicInteger();
        Map<String, Collection<String>> sentHeaders = Map.of();
    }

    static class Calls implements RpcTracingStrategy {
        final List<RpcCallResult> results = new ArrayList<>();

        @Override
        public RpcTraceCall startClient(RpcCallMetadata call, BiConsumer<String, String> writer) {
            writer.accept("traceparent", "attempt");
            return new RpcTraceCall() {
                @Override
                public RpcTraceScope openScope() {
                    return RpcTraceScope.noop();
                }

                @Override
                public void finish(RpcCallResult result, OptionalInt status) {
                    results.add(result);
                }
            };
        }

        @Override
        public RpcTraceCall startServer(RpcCallMetadata call, Function<String, String> reader) {
            throw new UnsupportedOperationException("仅验证客户端");
        }
    }
}
