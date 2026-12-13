package com.yggdrasil.labs.rpc.feign.client;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import io.micrometer.observation.GlobalObservationConvention;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationFilter;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationPredicate;
import io.micrometer.observation.ObservationRegistry;

/** 原注册表的指标视图：保留策略及非追踪处理器，不修改共享注册表。 */
final class RpcFeignMetricsRegistry implements ObservationRegistry {

    private final ObservationRegistry source;
    private final ObservationConfig config;
    private final boolean empty;

    RpcFeignMetricsRegistry(ObservationRegistry source) {
        this.source = source;
        this.config = new ObservationConfig();
        ObservationConfig original = source.observationConfig();
        List<ObservationHandler<?>> handlers = readList(original, "observationHandlers");
        int retained = 0;
        for (ObservationHandler<?> handler : handlers) {
            ObservationHandler<?> selected = withoutTracing(handler);
            if (selected != null) {
                config.observationHandler(selected);
                retained++;
            }
        }
        this.empty = retained == 0;
        RpcFeignMetricsRegistry.<ObservationPredicate>readList(original, "observationPredicates")
                .forEach(config::observationPredicate);
        RpcFeignMetricsRegistry.<ObservationFilter>readList(original, "observationFilters")
                .forEach(config::observationFilter);
        for (Object convention : readList(original, "observationConventions")) {
            if (convention instanceof GlobalObservationConvention<?> global) {
                config.observationConvention(global);
            }
        }
    }

    @Override
    public boolean isNoop() {
        return empty || source.isNoop();
    }

    @Override
    public Observation getCurrentObservation() {
        return source.getCurrentObservation();
    }

    @Override
    public Observation.Scope getCurrentObservationScope() {
        return source.getCurrentObservationScope();
    }

    @Override
    public void setCurrentObservationScope(Observation.Scope scope) {
        source.setCurrentObservationScope(scope);
    }

    @Override
    public ObservationConfig observationConfig() {
        return config;
    }

    private static ObservationHandler<?> withoutTracing(ObservationHandler<?> handler) {
        if (handler == null) {
            return null;
        }
        if (isTracingAwareMeterHandler(handler.getClass())) {
            // 该包装器在终态要求原生 TracingContext；指标视图只复用其原指标处理器。
            return withoutTracing(meterDelegate(handler));
        }
        if (isTracingType(handler.getClass())) {
            return null;
        }
        if (handler instanceof ObservationHandler.CompositeObservationHandler composite) {
            return filterComposite(composite);
        }
        return handler;
    }

    private static ObservationHandler<?> filterComposite(
            ObservationHandler.CompositeObservationHandler composite) {
        List<ObservationHandler<?>> retained = new ArrayList<>();
        for (ObservationHandler<?> nested : composite.getHandlers()) {
            ObservationHandler<?> selected = withoutTracing(nested);
            if (selected != null) {
                retained.add(selected);
            }
        }
        if (retained.isEmpty()) {
            return null;
        }
        if (composite.getClass()
                == ObservationHandler.FirstMatchingCompositeObservationHandler.class) {
            return new ObservationHandler.FirstMatchingCompositeObservationHandler(retained);
        }
        if (composite.getClass()
                == ObservationHandler.AllMatchingCompositeObservationHandler.class) {
            return new ObservationHandler.AllMatchingCompositeObservationHandler(retained);
        }
        throw new IllegalStateException("Mimir Feign 追踪无法隔离自定义复合 ObservationHandler，请显式接入指标观察");
    }

    private static boolean isTracingAwareMeterHandler(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName()
                    .equals("io.micrometer.tracing.handler.TracingAwareMeterObservationHandler")) {
                return true;
            }
        }
        return false;
    }

    private static ObservationHandler<?> meterDelegate(ObservationHandler<?> handler) {
        for (Class<?> current = handler.getClass();
                current != null;
                current = current.getSuperclass()) {
            if (current.getName()
                    .equals("io.micrometer.tracing.handler.TracingAwareMeterObservationHandler")) {
                try {
                    Field field = current.getDeclaredField("delegate");
                    field.setAccessible(true);
                    return (ObservationHandler<?>) field.get(handler);
                } catch (ReflectiveOperationException | RuntimeException error) {
                    throw new IllegalStateException(
                            "Mimir Feign 无法复用原生指标处理器；支持基线为 Micrometer Tracing 1.3.13", error);
                }
            }
        }
        return null;
    }

    private static boolean isTracingType(Class<?> type) {
        if (type == null) {
            return false;
        }
        if (type.getName().equals("io.micrometer.tracing.handler.TracingObservationHandler")
                || type.getName()
                        .equals("com.yggdrasil.labs.tracing.tracing.TraceObservationHandler")) {
            return true;
        }
        for (Class<?> contract : type.getInterfaces()) {
            if (isTracingType(contract)) {
                return true;
            }
        }
        return isTracingType(type.getSuperclass());
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> readList(ObservationConfig original, String name) {
        try {
            Field field = ObservationConfig.class.getDeclaredField(name);
            field.setAccessible(true);
            return List.copyOf((List<T>) field.get(original));
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalStateException(
                    "Mimir Feign 无法读取指标观察策略；支持基线为 Micrometer 1.13.15", error);
        }
    }
}
