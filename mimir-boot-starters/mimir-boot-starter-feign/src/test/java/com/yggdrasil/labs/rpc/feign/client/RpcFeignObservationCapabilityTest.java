package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import feign.Client;
import feign.Request;
import feign.Response;
import feign.micrometer.FeignContext;
import feign.micrometer.FeignObservationConvention;
import io.micrometer.common.KeyValues;
import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.handler.TracingAwareMeterObservationHandler;

class RpcFeignObservationCapabilityTest {

    @Test
    void keepsMetricsAndConventionForIOExceptionAndSuccessWithoutInvokingNativeTracing()
            throws IOException {
        AtomicInteger tracingStarts = new AtomicInteger();
        AtomicInteger sends = new AtomicInteger();
        ObservationRegistry registry = ObservationRegistry.create();
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        registry.observationConfig()
                .observationHandler(
                        new ObservationHandler.AllMatchingCompositeObservationHandler(
                                new DefaultTracingObservationHandler(Tracer.NOOP) {
                                    @Override
                                    public void onStart(Observation.Context context) {
                                        tracingStarts.incrementAndGet();
                                    }
                                },
                                new TracingAwareMeterObservationHandler<>(
                                        new DefaultMeterObservationHandler(meters), Tracer.NOOP)));
        IOException primary = new IOException("first");
        Client transport =
                (request, options) -> {
                    if (sends.incrementAndGet() == 1) {
                        throw primary;
                    }
                    return Response.builder()
                            .request(request)
                            .status(204)
                            .headers(Map.of())
                            .build();
                };
        Client client = new RpcFeignObservationCapability(registry, convention()).enrich(transport);
        Request request =
                Request.create(
                        Request.HttpMethod.GET, "http://example.test", Map.of(), null, null, null);

        assertThatThrownBy(() -> client.execute(request, new Request.Options())).isSameAs(primary);
        client.execute(request, new Request.Options());

        assertThat(tracingStarts).hasValue(0);
        assertThat(meters.get("custom.feign").tag("outcome", "failure").timer().count())
                .isEqualTo(1);
        assertThat(meters.get("custom.feign").tag("outcome", "204").timer().count()).isEqualTo(1);
        assertThat(registry.getCurrentObservation()).isNull();
    }

    @Test
    void metricsRegistryPreservesNoopAndObservationCapabilityDoesNotRejectValidOkHttp() {
        assertThat(new RpcFeignMetricsRegistry(ObservationRegistry.NOOP).isNoop()).isTrue();
        ObservationRegistry tracingOnly = ObservationRegistry.create();
        tracingOnly
                .observationConfig()
                .observationHandler(new DefaultTracingObservationHandler(Tracer.NOOP));
        assertThat(new RpcFeignMetricsRegistry(tracingOnly).isNoop()).isTrue();
        okhttp3.OkHttpClient raw =
                new okhttp3.OkHttpClient.Builder()
                        .retryOnConnectionFailure(false)
                        .followRedirects(false)
                        .followSslRedirects(false)
                        .build();
        try {
            Client okHttp = new feign.okhttp.OkHttpClient(raw);
            Client enriched =
                    new RpcFeignObservationCapability(ObservationRegistry.NOOP, convention())
                            .enrich(okHttp);
            assertThat(enriched).isNotNull();
        } finally {
            raw.dispatcher().executorService().shutdownNow();
            raw.connectionPool().evictAll();
        }
    }

    @Test
    void tracingAwareMeterSubclassRetainsOnlyItsMeterDelegate() {
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ObservationRegistry original = ObservationRegistry.create();
        original.observationConfig()
                .observationHandler(
                        new TracingAwareMeterObservationHandler<>(
                                new DefaultMeterObservationHandler(meters), Tracer.NOOP) {
                            @Override
                            public void onStop(Observation.Context context) {
                                throw new AssertionError("指标视图不应调用追踪包装器");
                            }
                        });

        Observation.start("subclass.feign", new RpcFeignMetricsRegistry(original)).stop();

        assertThat(meters.get("subclass.feign").timer().count()).isEqualTo(1);
    }

    @Test
    void asyncClientEnrichPreservesNativeTracingHandler() {
        AtomicInteger tracingStarts = new AtomicInteger();
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig()
                .observationHandler(
                        new DefaultTracingObservationHandler(Tracer.NOOP) {
                            @Override
                            public void onStart(Observation.Context context) {
                                tracingStarts.incrementAndGet();
                                super.onStart(context);
                            }
                        });
        feign.AsyncClient<Object> rawAsync =
                (request, options, context) ->
                        java.util.concurrent.CompletableFuture.completedFuture(
                                Response.builder()
                                        .request(request)
                                        .status(200)
                                        .headers(Map.of())
                                        .build());
        feign.AsyncClient<Object> enriched =
                new RpcFeignObservationCapability(registry, convention()).enrich(rawAsync);
        Request request =
                Request.create(
                        Request.HttpMethod.GET, "http://example.test", Map.of(), null, null, null);
        enriched.execute(request, new Request.Options(), java.util.Optional.empty()).join();
        assertThat(tracingStarts).hasValue(1);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void syncBranchesCompleteObservationOnIoExceptionAndSuccess(boolean metricsOnly)
            throws IOException {
        AtomicInteger tracingStarts = new AtomicInteger();
        AtomicInteger tracingErrors = new AtomicInteger();
        AtomicInteger tracingStops = new AtomicInteger();
        AtomicInteger sends = new AtomicInteger();
        ObservationRegistry registry = ObservationRegistry.create();
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        registry.observationConfig()
                .observationHandler(
                        new ObservationHandler.AllMatchingCompositeObservationHandler(
                                new DefaultTracingObservationHandler(Tracer.NOOP) {
                                    @Override
                                    public void onStart(Observation.Context context) {
                                        tracingStarts.incrementAndGet();
                                        if (context instanceof FeignContext feignContext
                                                && feignContext.getCarrier() != null) {
                                            feignContext
                                                    .getCarrier()
                                                    .header("X-Native-Trace", "present");
                                        }
                                        super.onStart(context);
                                    }

                                    @Override
                                    public void onError(Observation.Context context) {
                                        tracingErrors.incrementAndGet();
                                        super.onError(context);
                                    }

                                    @Override
                                    public void onStop(Observation.Context context) {
                                        tracingStops.incrementAndGet();
                                        super.onStop(context);
                                    }
                                },
                                new TracingAwareMeterObservationHandler<>(
                                        new DefaultMeterObservationHandler(meters), Tracer.NOOP)));
        IOException primary = new IOException("io failure");
        java.util.List<java.util.Collection<String>> seenHeaders = new java.util.ArrayList<>();
        Client transport =
                (request, options) -> {
                    seenHeaders.add(request.headers().get("X-Native-Trace"));
                    if (sends.incrementAndGet() == 1) {
                        throw primary;
                    }
                    return Response.builder()
                            .request(request)
                            .status(204)
                            .headers(Map.of())
                            .build();
                };
        Client client =
                new RpcFeignObservationCapability(registry, convention(), () -> metricsOnly)
                        .enrich(transport);

        assertThatThrownBy(() -> client.execute(mutableRequest(), new Request.Options()))
                .isSameAs(primary);
        assertThat(client.execute(mutableRequest(), new Request.Options()).status()).isEqualTo(204);

        assertThat(sends).hasValue(2);
        assertThat(meters.get("custom.feign").tag("outcome", "failure").timer().count())
                .isEqualTo(1);
        assertThat(meters.get("custom.feign").tag("outcome", "204").timer().count()).isEqualTo(1);
        if (metricsOnly) {
            assertThat(tracingStarts).hasValue(0);
            assertThat(tracingErrors).hasValue(0);
            assertThat(tracingStops).hasValue(0);
            assertThat(seenHeaders).containsExactly(null, null);
        } else {
            assertThat(tracingStarts).hasValue(2);
            assertThat(tracingErrors).hasValue(1);
            assertThat(tracingStops).hasValue(2);
            assertThat(seenHeaders)
                    .allSatisfy(values -> assertThat(values).containsExactly("present"));
        }
        assertThat(registry.getCurrentObservation()).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void syncBranchesDoNotMaskTransportIoExceptionWhenObservationHandlersFail(boolean metricsOnly) {
        AtomicInteger handlerStops = new AtomicInteger();
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig()
                .observationHandler(
                        new ObservationHandler<Observation.Context>() {
                            @Override
                            public boolean supportsContext(Observation.Context context) {
                                return true;
                            }

                            @Override
                            public void onError(Observation.Context context) {
                                throw new IllegalStateException("onError boom");
                            }

                            @Override
                            public void onStop(Observation.Context context) {
                                handlerStops.incrementAndGet();
                                throw new IllegalStateException("onStop boom");
                            }
                        });
        IOException primary = new IOException("io failure");
        Client transport =
                (request, options) -> {
                    throw primary;
                };
        Client client =
                new RpcFeignObservationCapability(registry, convention(), () -> metricsOnly)
                        .enrich(transport);

        assertThatThrownBy(() -> client.execute(mutableRequest(), new Request.Options()))
                .isSameAs(primary);
        assertThat(handlerStops).hasValue(1);
        assertThat(registry.getCurrentObservation()).isNull();
    }

    private static Request mutableRequest() {
        return Request.create(
                Request.HttpMethod.GET,
                "http://example.test",
                new java.util.LinkedHashMap<>(),
                null,
                null,
                null);
    }

    private static FeignObservationConvention convention() {
        return new FeignObservationConvention() {
            @Override
            public String getName() {
                return "custom.feign";
            }

            @Override
            public KeyValues getLowCardinalityKeyValues(FeignContext context) {
                return KeyValues.of(
                        "outcome",
                        context.getResponse() == null
                                ? "failure"
                                : String.valueOf(context.getResponse().status()));
            }
        };
    }
}
