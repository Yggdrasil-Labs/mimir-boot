package com.yggdrasil.labs.rpc.feign.client;

import java.io.IOException;
import java.util.function.BooleanSupplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;

import feign.Client;
import feign.Response;
import feign.micrometer.DefaultFeignObservationConvention;
import feign.micrometer.FeignContext;
import feign.micrometer.FeignObservationConvention;
import feign.micrometer.FeignObservationDocumentation;
import feign.micrometer.MicrometerObservationCapability;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/**
 * 统一托管同步观察生命周期，补齐原生与纯指标两个分支的 {@code IOException} 终态；纯指标分支剥离原生追踪以保证角色 Span 仅由 RPC 策略持有，原生分支保留原注册表。
 * Mimir 尚未接管 AsyncClient，因此异步增强沿用父类原生观察。
 *
 * <p>排序紧跟 {@link RpcFeignCapability}（{@code HIGHEST_PRECEDENCE}）之后，以便直接识别实际被 Mimir 接管或跳过的 {@link
 * Client}，避免被中间自定义 Capability 或父容器默认 Client 干扰。
 */
public final class RpcFeignObservationCapability extends MicrometerObservationCapability
        implements Ordered {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(RpcFeignObservationCapability.class);

    private final ObservationRegistry registry;
    private final FeignObservationConvention convention;
    private final BooleanSupplier transportTracing;

    public RpcFeignObservationCapability(
            ObservationRegistry registry, FeignObservationConvention convention) {
        this(registry, convention, () -> true);
    }

    /** 在实际增强时核对命名客户端的传输所有权，避免提前实例化其传输 Bean。 */
    public RpcFeignObservationCapability(
            ObservationRegistry registry,
            FeignObservationConvention convention,
            BooleanSupplier transportTracing) {
        super(registry, convention);
        this.registry = registry;
        this.convention = convention;
        this.transportTracing = transportTracing;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }

    @Override
    public Client enrich(Client client) {
        ObservationRegistry targetRegistry =
                shouldUseMetricsOnly(client) ? metricsRegistry() : nativeRegistry();
        return (request, options) -> {
            FeignContext context = new FeignContext(request);
            // 不打开 Observation.Scope，保留两条同步分支既有作用域行为并统一补齐异常与停止终态。
            Observation observation = startObservation(context, targetRegistry);
            try {
                Response response = client.execute(context.getCarrier(), options);
                context.setResponse(response);
                return response;
            } catch (IOException | RuntimeException | Error error) {
                observeFailure(observation, error);
                throw error;
            } finally {
                stopObservation(observation);
            }
        };
    }

    private ObservationRegistry nativeRegistry() {
        return registry == null ? ObservationRegistry.NOOP : registry;
    }

    private boolean shouldUseMetricsOnly(Client client) {
        // 已由 RpcFeignCapability 实际附加 Mimir 追踪的客户端，必定剥离原生追踪，不受父容器默认 Client 影响；
        // 明确禁用了 Mimir 追踪的旧包装或包含它的 LoadBalancer，保留原生追踪。
        return RpcFeignClient.hasActiveTracing(client)
                || (RpcFeignTransportClients.allowsTracing(client)
                        && transportTracing.getAsBoolean());
    }

    private ObservationRegistry metricsRegistry() {
        return registry == null || registry.isNoop()
                ? ObservationRegistry.NOOP
                : new RpcFeignMetricsRegistry(registry);
    }

    private Observation startObservation(FeignContext context, ObservationRegistry metrics) {
        try {
            return FeignObservationDocumentation.DEFAULT
                    .observation(
                            convention,
                            DefaultFeignObservationConvention.INSTANCE,
                            () -> context,
                            metrics)
                    .start();
        } catch (RuntimeException error) {
            observationFailure("start", error);
            return null;
        }
    }

    private static void observeFailure(Observation observation, Throwable failure) {
        if (observation != null) {
            try {
                observation.error(failure);
            } catch (RuntimeException error) {
                observationFailure("error", error);
            }
        }
    }

    private static void stopObservation(Observation observation) {
        if (observation != null) {
            try {
                observation.stop();
            } catch (RuntimeException error) {
                observationFailure("stop", error);
            }
        }
    }

    private static void observationFailure(String phase, RuntimeException error) {
        LOGGER.debug(
                "RPC Feign 指标观察失败: phase={}, type={}", phase, error.getClass().getSimpleName());
    }
}
