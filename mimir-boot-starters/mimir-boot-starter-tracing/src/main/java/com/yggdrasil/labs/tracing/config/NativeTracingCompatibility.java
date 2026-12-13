package com.yggdrasil.labs.tracing.config;

import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationHandler.CompositeObservationHandler;
import io.micrometer.observation.ObservationHandler.FirstMatchingCompositeObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.handler.DefaultTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingReceiverTracingObservationHandler;
import io.micrometer.tracing.handler.PropagatingSenderTracingObservationHandler;
import io.micrometer.tracing.handler.TracingObservationHandler;
import io.micrometer.tracing.otel.bridge.OtelPropagator;
import io.micrometer.tracing.otel.bridge.OtelTracer;
import io.opentelemetry.api.trace.TracerProvider;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;

/** 只复用实际安装且能确认 provider 和传播语义的原生处理器。 */
final class NativeTracingCompatibility
        implements TracingPipelineAutoConfiguration.MicrometerPipeline {
    private static final String SHARED_STATE = "sharedState";
    private static final String TRACER = "tracer";
    private static final String PROPAGATOR = "propagator";
    private static final String OTEL_TRACER = "io.micrometer.tracing.otel.bridge.OtelTracer";
    private static final String BOOT_PROPAGATOR =
            "org.springframework.boot.actuate.autoconfigure.tracing.CompositeTextMapPropagator";

    private final ObjectProvider<Tracer> tracers;
    private final Environment environment;

    NativeTracingCompatibility(ObjectProvider<Tracer> tracers, Environment environment) {
        this.tracers = tracers;
        this.environment = environment;
    }

    @Override
    public boolean nativeTracing(ObservationRegistry registry, TracerProvider provider) {
        tracers.stream().filter(tracer -> tracer != Tracer.NOOP).forEach(this::requireOtelBridge);
        var registered = registeredHandlers(registry);
        var active =
                registered.stream().flatMap(NativeTracingCompatibility::activeHandlers).toList();
        if (active.isEmpty()) {
            return false;
        }
        requireRoleGroup(registered, active);
        if (environment.getProperty("management.tracing.baggage.enabled", boolean.class, true)) {
            throw new IllegalStateException(
                    "请设置 management.tracing.baggage.enabled=false 以启用 Mimir 追踪。");
        }
        var sdkTracer = provider.get(TracingPipelineAutoConfiguration.INSTRUMENTATION_NAME);
        var sharedState = read(sdkTracer, SHARED_STATE);
        for (var handler : active) {
            requireOtelBridge(handler.getTracer());
            requireSameProvider(
                    read(handler.getTracer(), TRACER), sdkTracer.getClass(), sharedState);
            if (handler.getClass() != DefaultTracingObservationHandler.class) {
                requireW3cPropagation(handler, sdkTracer.getClass(), sharedState);
            }
        }
        return true;
    }

    private static void requireRoleGroup(
            Collection<ObservationHandler<?>> registered,
            List<TracingObservationHandler<?>> active) {
        if (active.size() != 3
                || registered.stream().noneMatch(handler -> isNativeRoleGroup(handler, active))) {
            throw new IllegalStateException(
                    "Mimir 追踪需要同一个 ObservationRegistry 实际注册接收端、发送端和默认追踪处理器，"
                            + "并按首次匹配分组。请恢复 Boot 原生观察处理器或关闭 Mimir 追踪。");
        }
    }

    private static boolean isNativeRoleGroup(
            ObservationHandler<?> handler, List<TracingObservationHandler<?>> active) {
        if (handler.getClass() != FirstMatchingCompositeObservationHandler.class) {
            return false;
        }
        var group = ((FirstMatchingCompositeObservationHandler) handler).getHandlers();
        if (!group.equals(active)
                || active.get(2).getClass() != DefaultTracingObservationHandler.class) {
            return false;
        }
        return group.stream()
                                .filter(
                                        candidate ->
                                                candidate
                                                        .getClass()
                                                        .equals(
                                                                PropagatingReceiverTracingObservationHandler
                                                                        .class))
                                .count()
                        == 1
                && group.stream()
                                .filter(
                                        candidate ->
                                                candidate
                                                        .getClass()
                                                        .equals(
                                                                PropagatingSenderTracingObservationHandler
                                                                        .class))
                                .count()
                        == 1;
    }

    private void requireOtelBridge(Tracer tracer) {
        if (!ClassUtils.isPresent(OTEL_TRACER, getClass().getClassLoader())
                || !tracer.getClass().equals(OtelTracer.class)) {
            throw new IllegalStateException(
                    "mimir.boot.tracing.enabled=true 时发现不兼容的 Tracer "
                            + tracer.getClass().getName());
        }
    }

    private static void requireW3cPropagation(
            TracingObservationHandler<?> handler, Class<?> sdkTracerType, Object sharedState) {
        var propagator = read(handler, PROPAGATOR);
        if (propagator.getClass() != OtelPropagator.class
                || !isW3cOnly(read(propagator, PROPAGATOR))) {
            throw new IllegalStateException(
                    "原生追踪处理器需要仅使用 W3C Trace Context。"
                            + "请设置 management.tracing.propagation.type=w3c。");
        }
        requireSameProvider(read(propagator, TRACER), sdkTracerType, sharedState);
    }

    private static boolean isW3cOnly(Object propagator) {
        var w3c = W3CTraceContextPropagator.getInstance();
        return w3c.equals(propagator)
                || (BOOT_PROPAGATOR.equals(propagator.getClass().getName())
                        && List.of(w3c).equals(read(propagator, "injectors"))
                        && List.of(w3c).equals(read(propagator, "extractors"))
                        && read(propagator, "baggagePropagator") == null);
    }

    private static void requireSameProvider(
            Object tracer, Class<?> sdkTracerType, Object sharedState) {
        if (tracer.getClass() != sdkTracerType || !sharedState.equals(read(tracer, SHARED_STATE))) {
            throw new IllegalStateException(
                    "原生观察处理器与 Mimir RPC 必须使用同一个 OpenTelemetry provider。"
                            + "请检查 OtelTracer 和传播器的装配。");
        }
    }

    private static Stream<TracingObservationHandler<?>> activeHandlers(
            ObservationHandler<?> handler) {
        if (handler instanceof TracingObservationHandler<?> tracing) {
            return tracing.getTracer() == Tracer.NOOP ? Stream.empty() : Stream.of(tracing);
        }
        if (handler instanceof CompositeObservationHandler composite) {
            return composite.getHandlers().stream()
                    .flatMap(NativeTracingCompatibility::activeHandlers);
        }
        return Stream.empty();
    }

    @SuppressWarnings("unchecked") // Micrometer 1.13 的公开配置接口仅支持注册，无法枚举已安装处理器。
    private static Collection<ObservationHandler<?>> registeredHandlers(
            ObservationRegistry registry) {
        return (Collection<ObservationHandler<?>>)
                read(registry.observationConfig(), "observationHandlers");
    }

    private static Object read(Object target, String name) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw new IllegalStateException(
                    "无法确认原生追踪管线的装配。支持基线为 Micrometer 1.13 / Tracing 1.3 与 OpenTelemetry 1.38。",
                    failure);
        }
    }
}
