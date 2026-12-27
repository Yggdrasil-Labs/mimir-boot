package com.yggdrasil.labs.tracing.task;

import java.util.concurrent.Callable;
import java.util.function.UnaryOperator;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;
import org.springframework.util.Assert;
import org.springframework.util.ClassUtils;

import com.yggdrasil.labs.tracing.core.TraceMdcScope;
import com.yggdrasil.labs.tracing.core.TraceScope;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;

/**
 * 传播异步任务提交方的追踪身份，不为任务新建 Span。
 *
 * <p>调用 wrap 或装饰任务时只捕获不可变 SpanContext 与 requestId，不持有提交方 Observation、Span 或 baggage。执行时隔离工作线程的
 * Observation 绑定，退出后恢复原引用及三个身份 MDC 键，其他 MDC 键仍由其拥有者管理。
 */
public final class TracingTasks {
    private static final String REQUEST_ID = "requestId";
    private static final String MDC_TASK_DECORATOR_CLASS =
            "com.yggdrasil.labs.log.task.MdcTaskDecorator";
    private final ObservationRegistry registry;
    private final UnaryOperator<TaskDecorator> mdcOuter;

    /** 创建仅传播追踪身份的包装器。 */
    public TracingTasks(ObservationRegistry registry) {
        this(registry, UnaryOperator.identity());
    }

    /** 创建包装器；启用旧 MDC 传播时由 Log 提供全 MDC 外层。 */
    public TracingTasks(ObservationRegistry registry, UnaryOperator<TaskDecorator> mdcOuter) {
        Assert.notNull(registry, "registry 不能为 null");
        Assert.notNull(mdcOuter, "mdcOuter 不能为 null");
        this.registry = registry;
        this.mdcOuter = mdcOuter;
    }

    /** 捕获当前身份；包装任务可重复执行，原异常直接传播。 */
    public Runnable wrap(Runnable task) {
        Assert.notNull(task, "task 不能为 null");
        return compose(null).decorate(task);
    }

    /** 捕获当前身份；保留结果、checked exception 与重复执行语义。 */
    public <V> Callable<V> wrap(Callable<V> task) {
        Assert.notNull(task, "task 不能为 null");
        return new CallableInvocation<>(task, compose(null));
    }

    /**
     * 按全 MDC 外层、追踪身份、业务装饰器的顺序组合。
     *
     * <p>传入原始业务装饰器（可空），before 和 after 均在提交方追踪 scope 内执行。同一实例组合过的装饰器原样返回。
     */
    public TaskDecorator compose(TaskDecorator business) {
        if (business instanceof TracingTaskDecorator decorated && decorated.owner.equals(this)) {
            return business;
        }
        boolean legacyMdc =
                business != null
                        && ClassUtils.isPresent(
                                MDC_TASK_DECORATOR_CLASS, TracingTasks.class.getClassLoader())
                        && LogMdcDecoratorBridge.isLegacyMdcDecorator(business);
        if (legacyMdc && !ClassUtils.hasMethod(business.getClass(), "unwrapBusiness")) {
            return composeLegacyMdc(business);
        }
        TaskDecorator effectiveBusiness =
                legacyMdc ? LogMdcDecoratorBridge.unwrapBusiness(business) : business;
        TaskDecorator tracing =
                runnable -> {
                    Assert.notNull(runnable, "runnable 不能为 null");
                    Snapshot snapshot =
                            new Snapshot(Span.current().getSpanContext(), MDC.get(REQUEST_ID));
                    Runnable inner =
                            effectiveBusiness == null
                                    ? runnable
                                    : effectiveBusiness.decorate(runnable);
                    return () -> run(snapshot, inner);
                };
        TaskDecorator outer = mdcOuter.apply(tracing);
        if (legacyMdc) {
            // MdcTasks.compose 对已有外层幂等，保证全量 MDC 始终位于追踪身份外层且仅包装一次。
            outer = LogMdcDecoratorBridge.ensureOuterMdc(outer);
        }
        return new TracingTaskDecorator(this, outer);
    }

    // Log 2.4.0 无法拆出内层业务装饰器。仅在复制完整 MDC 时校正提交方身份，避免重复包装。
    TaskDecorator composeLegacyMdc(TaskDecorator decorator) {
        return new TracingTaskDecorator(
                this,
                task -> {
                    Snapshot snapshot =
                            new Snapshot(Span.current().getSpanContext(), MDC.get(REQUEST_ID));
                    TraceScope identity = new TraceScope(Context.current());
                    try (identity) {
                        Runnable inner = decorator.decorate(task);
                        return () -> run(snapshot, inner);
                    }
                });
    }

    private static final class LogMdcDecoratorBridge {
        private static boolean isLegacyMdcDecorator(TaskDecorator decorator) {
            return decorator instanceof com.yggdrasil.labs.log.task.MdcTaskDecorator;
        }

        private static TaskDecorator unwrapBusiness(TaskDecorator decorator) {
            return ((com.yggdrasil.labs.log.task.MdcTaskDecorator) decorator).unwrapBusiness();
        }

        private static TaskDecorator ensureOuterMdc(TaskDecorator decorator) {
            return com.yggdrasil.labs.log.task.MdcTasks.compose(decorator);
        }
    }

    @SuppressWarnings({
        "PMD.CloseResource",
        "PMD.UnusedLocalVariable"
    }) // 作用域由 try-with-resources 逆序释放。
    private void run(Snapshot snapshot, Runnable task) {
        Observation.Scope previous = registry.getCurrentObservationScope();
        registry.setCurrentObservationScope(null);
        try (TraceMdcScope requestScope = TraceMdcScope.put(REQUEST_ID, snapshot.requestId());
                TraceScope trace =
                        new TraceScope(Context.root().with(Span.wrap(snapshot.context())))) {
            task.run();
        } finally {
            // 不 close/stop 原 Observation：其生命周期仍归工作线程原拥有者。
            registry.setCurrentObservationScope(previous);
        }
    }

    private record Snapshot(SpanContext context, String requestId) {}

    private record TracingTaskDecorator(TracingTasks owner, TaskDecorator delegate)
            implements TaskDecorator {
        @Override
        public Runnable decorate(Runnable runnable) {
            return delegate.decorate(runnable);
        }
    }

    /** 每次调用独立保存结果，允许同一 Callable 快照在线程池中重复或并发执行。 */
    private static final class CallableInvocation<V> implements Runnable, Callable<V> {
        private final Callable<V> task;
        private final Runnable decorated;
        private final ThreadLocal<Result<V>> result = new ThreadLocal<>();

        CallableInvocation(Callable<V> task, TaskDecorator decorator) {
            this.task = task;
            this.decorated = decorator.decorate(this);
        }

        @Override
        public V call() throws Exception {
            Result<V> previous = result.get();
            Result<V> current = new Result<>();
            result.set(current);
            try {
                decorated.run();
                if (current.failure != null) {
                    throw current.failure;
                }
                return current.value;
            } finally {
                if (previous == null) {
                    result.remove();
                } else {
                    result.set(previous);
                }
            }
        }

        @Override
        public void run() {
            Result<V> current = result.get();
            try {
                current.value = task.call();
            } catch (Exception failure) {
                current.failure = failure;
            }
        }
    }

    private static final class Result<V> {
        private V value;
        private Exception failure;
    }
}
