package com.yggdrasil.labs.tracing.task;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.task.ThreadPoolTaskExecutorBuilder;
import org.springframework.boot.task.ThreadPoolTaskExecutorCustomizer;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import com.yggdrasil.labs.log.config.MdcTaskExecutionAutoConfiguration;
import com.yggdrasil.labs.log.config.TaskContextPropagation;

import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Scope;

@ExtendWith(OutputCaptureExtension.class)
class TracingTaskExecutionAutoConfigurationTest {
    private static final SpanContext PARENT =
            SpanContext.create(
                    "11111111111111111111111111111111",
                    "2222222222222222",
                    TraceFlags.getSampled(),
                    TraceState.getDefault());
    private static final List<Seen> EVENTS = new CopyOnWriteArrayList<>();

    private final ApplicationContextRunner tracingRunner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    com.yggdrasil.labs.tracing.config
                                            .TracingTaskBeansAutoConfiguration.class,
                                    TracingTaskExecutionAutoConfiguration.class,
                                    TaskExecutionAutoConfiguration.class))
                    .withUserConfiguration(TaskBeans.class)
                    .withPropertyValues(
                            "mimir.boot.tracing.enabled=true",
                            "spring.task.execution.pool.core-size=1");

    private final ApplicationContextRunner runner =
            tracingRunner.withConfiguration(
                    AutoConfigurations.of(MdcTaskExecutionAutoConfiguration.class));

    @AfterEach
    void reset() {
        MDC.clear();
        EVENTS.clear();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void default_pool_has_one_composed_decorator_with_optional_full_mdc(boolean fullMdc) {
        runner.withPropertyValues("mimir.boot.log.mdc.enabled=" + fullMdc)
                .withUserConfiguration(BusinessDecorator.class)
                .run(
                        context -> {
                            assertThat(context)
                                    .hasSingleBean(
                                            TracingApplicationTaskExecutorPostProcessor.class);
                            assertThat(context)
                                    .doesNotHaveBean("mdcApplicationTaskExecutorPostProcessor");
                            ThreadPoolTaskExecutor executor = executor(context);
                            assertThat(context.getBean("taskExecutor")).isSameAs(executor);
                            submitAndCheck(executor, true, fullMdc ? "submitter" : null);
                            assertThat(EVENTS)
                                    .extracting(Seen::phase)
                                    .containsExactly("before", "body", "after");
                            assertThat(EVENTS)
                                    .allSatisfy(
                                            seen ->
                                                    assertIdentity(
                                                            seen, fullMdc ? "submitter" : null));
                            EVENTS.clear();

                            // Builder 可继续供应用自建池，不会自动带上追踪适配。
                            ThreadPoolTaskExecutor custom =
                                    context.getBean(ThreadPoolTaskExecutorBuilder.class).build();
                            custom.initialize();
                            try {
                                submitAndCheck(custom, false, null);
                            } finally {
                                custom.shutdown();
                            }
                        });
    }

    @ParameterizedTest
    @CsvSource({
        "MISSING,false",
        "true,true",
        "on,true",
        "yes,true",
        "1,true",
        "false,false",
        "off,false",
        "no,false",
        "0,false"
    })
    void mdc_boolean_aliases_control_business_context_with_tracing(
            String rawValue, boolean enabled) {
        var switchRunner = runner;
        if (!"MISSING".equals(rawValue)) {
            switchRunner =
                    switchRunner.withPropertyValues("mimir.boot.log.mdc.enabled=" + rawValue);
        }
        switchRunner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    submitAndCheck(executor(context), true, enabled ? "submitter" : null);
                });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void invalid_mdc_boolean_fails_with_log_regardless_of_tracing(boolean tracingEnabled) {
        runner.withPropertyValues(
                        "mimir.boot.log.mdc.enabled=invalid",
                        "mimir.boot.tracing.enabled=" + tracingEnabled)
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure())
                                    .hasStackTraceContaining("mimir.boot.log.mdc.enabled")
                                    .hasRootCauseInstanceOf(IllegalArgumentException.class);
                        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"true", "invalid"})
    void tracing_without_log_does_not_parse_or_propagate_its_mdc_switch(String rawValue) {
        tracingRunner
                .withClassLoader(new FilteredClassLoader("com.yggdrasil.labs.log"))
                .withPropertyValues("mimir.boot.log.mdc.enabled=" + rawValue)
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).doesNotHaveBean("mimirTaskContextPropagation");
                            submitAndCheck(executor(context), true, null);
                        });
    }

    @ParameterizedTest
    @CsvSource({
        "MISSING,false",
        "true,true",
        "on,true",
        "yes,true",
        "1,true",
        "false,false",
        "off,false",
        "no,false",
        "0,false"
    })
    void older_log_without_shared_boolean_entry_keeps_existing_tracing_behavior(
            String rawValue, boolean enabled) {
        var legacyRunner =
                tracingRunner.withClassLoader(
                        new FilteredClassLoader(
                                "com.yggdrasil.labs.log.config.MdcPropagationCondition"));
        if (!"MISSING".equals(rawValue)) {
            legacyRunner =
                    legacyRunner.withPropertyValues("mimir.boot.log.mdc.enabled=" + rawValue);
        }
        legacyRunner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    submitAndCheck(executor(context), true, enabled ? "submitter" : null);
                });
    }

    @Test
    void older_log_keeps_existing_invalid_boolean_failure() {
        tracingRunner
                .withClassLoader(
                        new FilteredClassLoader(
                                "com.yggdrasil.labs.log.config.MdcPropagationCondition"))
                .withPropertyValues("mimir.boot.log.mdc.enabled=invalid")
                .run(
                        context -> {
                            assertThat(context).hasFailed();
                            assertThat(context.getStartupFailure())
                                    .hasStackTraceContaining("invalid")
                                    .hasRootCauseInstanceOf(IllegalArgumentException.class);
                        });
    }

    @Test
    void missing_or_disabled_switch_keeps_default_executor_behavior() {
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                TracingTaskExecutionAutoConfiguration.class,
                                TaskExecutionAutoConfiguration.class))
                .run(
                        context -> {
                            assertThat(context)
                                    .doesNotHaveBean(
                                            TracingApplicationTaskExecutorPostProcessor.class);
                            submitAndCheck(executor(context), false, null);
                        });
        runner.withPropertyValues("mimir.boot.tracing.enabled=false")
                .run(
                        context -> {
                            assertThat(context)
                                    .doesNotHaveBean(
                                            TracingApplicationTaskExecutorPostProcessor.class);
                            submitAndCheck(executor(context), false, null);
                        });
    }

    @Test
    void user_builder_preserves_settings_and_explicit_composition_works(CapturedOutput output) {
        runner.withUserConfiguration(UserBuilder.class)
                .run(
                        context -> {
                            assertThat(context)
                                    .doesNotHaveBean(
                                            TracingApplicationTaskExecutorPostProcessor.class);
                            ThreadPoolTaskExecutor executor = executor(context);
                            assertThat(executor.getCorePoolSize()).isEqualTo(3);
                            assertThat(executor.getThreadNamePrefix()).isEqualTo("custom-");
                            submitAndCheck(executor, false, null);
                            assertThat(output).contains("TracingTasks.compose");
                        });
        EVENTS.clear();
        runner.withUserConfiguration(ComposedBuilder.class)
                .run(
                        context -> {
                            ThreadPoolTaskExecutor executor = executor(context);
                            assertThat(executor.getCorePoolSize()).isEqualTo(3);
                            submitAndCheck(executor, true, null);
                            assertThat(EVENTS)
                                    .extracting(Seen::phase)
                                    .containsExactly("before", "body", "after");
                        });
    }

    @Test
    void pool_tuning_customizer_and_decorator_customizer_yield_and_can_explicitly_compose(
            CapturedOutput output) {
        runner.withUserConfiguration(TuningCustomizer.class, BusinessDecorator.class)
                .run(
                        context -> {
                            ThreadPoolTaskExecutor executor = executor(context);
                            assertThat(executor.getCorePoolSize()).isEqualTo(3);
                            submitAndCheck(executor, false, null);
                            assertThat(EVENTS)
                                    .extracting(Seen::phase)
                                    .containsExactly("before", "body", "after");
                            assertThat(output).contains("未自动接入追踪传播");
                        });
        EVENTS.clear();
        runner.withUserConfiguration(DecoratorCustomizer.class)
                .run(
                        context -> {
                            submitAndCheck(executor(context), false, null);
                            assertThat(EVENTS)
                                    .extracting(Seen::phase)
                                    .containsExactly("before", "body", "after");
                        });
        EVENTS.clear();
        runner.withUserConfiguration(TuningCustomizer.class, ComposingCustomizer.class)
                .run(
                        context -> {
                            assertThat(executor(context).getCorePoolSize()).isEqualTo(3);
                            submitAndCheck(executor(context), true, null);
                            assertThat(EVENTS)
                                    .extracting(Seen::phase)
                                    .containsExactly("before", "body", "after");
                            assertThat(EVENTS).allSatisfy(seen -> assertIdentity(seen, null));
                        });
    }

    @Test
    void business_decorator_selection_matches_boot_unique_and_primary_rules() {
        runner.withBean(
                        "a",
                        TaskDecorator.class,
                        TracingTaskExecutionAutoConfigurationTest::recording)
                .withBean(
                        "b",
                        TaskDecorator.class,
                        TracingTaskExecutionAutoConfigurationTest::recording)
                .run(
                        context -> {
                            submitAndCheck(executor(context), true, null);
                            assertThat(EVENTS).extracting(Seen::phase).containsExactly("body");
                        });
        EVENTS.clear();
        runner.withUserConfiguration(PrimaryBusinessDecorators.class)
                .run(
                        context -> {
                            submitAndCheck(executor(context), true, null);
                            assertThat(EVENTS)
                                    .extracting(Seen::phase)
                                    .containsExactly("before", "body", "after");
                        });
    }

    @Test
    void virtual_thread_mode_yields_only_when_runtime_supports_it(CapturedOutput output) {
        runner.withPropertyValues("spring.threads.virtual.enabled=true")
                .run(
                        context -> {
                            if (Runtime.version().feature() >= 21) {
                                assertThat(context)
                                        .doesNotHaveBean(
                                                TracingApplicationTaskExecutorPostProcessor.class);
                                assertThat(output).contains("虚拟线程").contains("TracingTasks.wrap");
                            } else {
                                assertThat(context)
                                        .hasSingleBean(
                                                TracingApplicationTaskExecutorPostProcessor.class);
                                submitAndCheck(executor(context), true, null);
                            }
                        });
    }

    @Test
    @SuppressWarnings("removal")
    void legacy_customizer_builder_and_user_executor_are_preserved() {
        runner.withBean(
                        org.springframework.boot.task.TaskExecutorCustomizer.class,
                        () -> executor -> executor.setThreadNamePrefix("legacy-"))
                .run(
                        context -> {
                            assertThat(executor(context).getThreadNamePrefix())
                                    .isEqualTo("legacy-");
                            submitAndCheck(executor(context), false, null);
                        });
        runner.withBean(
                        org.springframework.boot.task.TaskExecutorBuilder.class,
                        () ->
                                new org.springframework.boot.task.TaskExecutorBuilder()
                                        .threadNamePrefix("builder-"))
                .run(
                        context -> {
                            assertThat(context)
                                    .doesNotHaveBean(
                                            TracingApplicationTaskExecutorPostProcessor.class);
                            assertThat(executor(context).getThreadNamePrefix())
                                    .isEqualTo("builder-");
                            submitAndCheck(executor(context), false, null);
                        });
        Executor direct = Runnable::run;
        runner.withBean("userExecutor", Executor.class, () -> direct)
                .run(
                        context -> {
                            assertThat(context)
                                    .doesNotHaveBean(
                                            TracingApplicationTaskExecutorPostProcessor.class);
                            assertThat(context.getBean(Executor.class)).isSameAs(direct);
                        });
    }

    private static ThreadPoolTaskExecutor executor(
            org.springframework.context.ApplicationContext context) {
        return context.getBean("applicationTaskExecutor", ThreadPoolTaskExecutor.class);
    }

    private static void submitAndCheck(
            ThreadPoolTaskExecutor executor, boolean traced, String tenant) throws Exception {
        try (Scope ignored = Span.wrap(PARENT).makeCurrent()) {
            MDC.put("requestId", "request");
            MDC.put("tenantId", "submitter");
            Seen seen =
                    executor.submit(
                                    () -> {
                                        Seen current = Seen.capture("body");
                                        EVENTS.add(current);
                                        return current;
                                    })
                            .get(5, TimeUnit.SECONDS);
            // 直接向底层池提交屏障，等待装饰器 after 完成，同时检查归还后的线程身份。
            FutureTask<Seen> barrier = new FutureTask<>(() -> Seen.capture("restored"));
            executor.getThreadPoolExecutor().getQueue().put(barrier);
            Seen restored = barrier.get(5, TimeUnit.SECONDS);
            assertThat(restored.context().isValid()).isFalse();
            assertThat(restored.requestId()).isNull();
            if (traced) {
                assertIdentity(seen, tenant);
            } else {
                assertThat(seen.context().isValid()).isFalse();
                assertThat(seen.requestId()).isNull();
            }
            assertThat(Span.current().getSpanContext()).isEqualTo(PARENT);
        } finally {
            MDC.clear();
        }
    }

    private static void assertIdentity(Seen seen, String tenant) {
        assertThat(seen.context()).isEqualTo(PARENT);
        assertThat(seen.traceId()).isEqualTo(PARENT.getTraceId());
        assertThat(seen.spanId()).isEqualTo(PARENT.getSpanId());
        assertThat(seen.requestId()).isEqualTo("request");
        assertThat(seen.tenant()).isEqualTo(tenant);
    }

    private static TaskDecorator recording() {
        return task ->
                () -> {
                    EVENTS.add(Seen.capture("before"));
                    try {
                        task.run();
                    } finally {
                        EVENTS.add(Seen.capture("after"));
                    }
                };
    }

    private record Seen(
            String phase,
            SpanContext context,
            String traceId,
            String spanId,
            String requestId,
            String tenant) {
        static Seen capture(String phase) {
            return new Seen(
                    phase,
                    Span.current().getSpanContext(),
                    MDC.get("traceId"),
                    MDC.get("spanId"),
                    MDC.get("requestId"),
                    MDC.get("tenantId"));
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TaskBeans {
        @Bean
        com.yggdrasil.labs.tracing.core.TracingPipeline pipeline() {
            return new com.yggdrasil.labs.tracing.core.TracingPipeline(
                    io.opentelemetry.api.OpenTelemetry.noop().getTracer("task-test"),
                    ObservationRegistry.create());
        }
    }

    @Test
    void taskBeansDoNotExposeRawUnaryOperatorAndHonorCustomTaskContextPropagation()
            throws Exception {
        java.util.concurrent.atomic.AtomicBoolean customComposed =
                new java.util.concurrent.atomic.AtomicBoolean();
        runner.withPropertyValues("mimir.boot.log.mdc.enabled=true")
                .withBean(
                        TaskContextPropagation.class,
                        () ->
                                business -> {
                                    customComposed.set(true);
                                    return runnable -> runnable;
                                })
                .run(
                        context -> {
                            assertThat(
                                            context.getBeansOfType(
                                                    java.util.function.UnaryOperator.class))
                                    .isEmpty();
                            FutureTask<String> task = new FutureTask<>(() -> "ok");
                            executor(context).execute(task);
                            assertThat(task.get(5, TimeUnit.SECONDS)).isEqualTo("ok");
                            assertThat(customComposed).isTrue();
                        });
    }

    @Configuration(proxyBeanMethods = false)
    static class BusinessDecorator {
        @Bean
        TaskDecorator businessDecorator() {
            return recording();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class PrimaryBusinessDecorators {
        @Bean
        @Primary
        TaskDecorator primary() {
            return recording();
        }

        @Bean
        TaskDecorator secondary() {
            return task ->
                    () -> {
                        EVENTS.add(Seen.capture("unexpected"));
                        task.run();
                    };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class UserBuilder {
        @Bean
        ThreadPoolTaskExecutorBuilder builder() {
            return new ThreadPoolTaskExecutorBuilder().corePoolSize(3).threadNamePrefix("custom-");
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ComposedBuilder {
        @Bean
        ThreadPoolTaskExecutorBuilder builder(TracingTasks tasks) {
            return new ThreadPoolTaskExecutorBuilder()
                    .corePoolSize(3)
                    .taskDecorator(tasks.compose(recording()));
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class TuningCustomizer {
        @Bean
        ThreadPoolTaskExecutorCustomizer tuning() {
            return executor -> executor.setCorePoolSize(3);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class DecoratorCustomizer {
        @Bean
        ThreadPoolTaskExecutorCustomizer decorator() {
            return executor -> executor.setTaskDecorator(recording());
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class ComposingCustomizer {
        @Bean
        ThreadPoolTaskExecutorCustomizer composed(TracingTasks tasks) {
            return executor -> executor.setTaskDecorator(tasks.compose(recording()));
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
        "false,false",
        "false,true",
        "true,false",
        "true,true"
    })
    void legacy_mdc_decorator_stays_outer_without_overwriting_tracing_identity(
            boolean fullMdcEnabled, boolean withBusiness) {
        var decoratorRunner =
                runner.withPropertyValues("mimir.boot.log.mdc.enabled=" + fullMdcEnabled)
                        .withBean(
                                "legacyMdcDecorator",
                                TaskDecorator.class,
                                () ->
                                        withBusiness
                                                ? com.yggdrasil.labs.log.task.MdcTasks.compose(
                                                        recording())
                                                : new com.yggdrasil.labs.log.task
                                                        .MdcTaskDecorator());
        decoratorRunner.run(
                context -> {
                    ThreadPoolTaskExecutor executor = executor(context);
                    // 场景 1：有效 Span + 缺失 traceId/spanId
                    try (Scope ignored = Span.wrap(PARENT).makeCurrent()) {
                        MDC.put("requestId", "req-missing");
                        MDC.put("tenantId", "tenant-a");
                        Seen body =
                                executor.submit(
                                                () -> {
                                                    Seen captured = Seen.capture("body");
                                                    EVENTS.add(captured);
                                                    return captured;
                                                })
                                        .get(5, TimeUnit.SECONDS);
                        assertLegacyRun(executor, body, withBusiness, "req-missing", "tenant-a");
                    } finally {
                        MDC.clear();
                    }
                    EVENTS.clear();

                    // 场景 2：有效 Span + 过期 traceId/spanId，且任务抛出异常
                    try (Scope ignored = Span.wrap(PARENT).makeCurrent()) {
                        MDC.put("traceId", "stale-trace");
                        MDC.put("spanId", "stale-span");
                        MDC.put("requestId", "req-stale");
                        MDC.put("tenantId", "tenant-b");
                        org.assertj.core.api.Assertions.assertThatThrownBy(
                                        () ->
                                                executor.submit(
                                                                () -> {
                                                                    EVENTS.add(
                                                                            Seen.capture("body"));
                                                                    throw new IllegalStateException(
                                                                            "task boom");
                                                                })
                                                        .get(5, TimeUnit.SECONDS))
                                .hasCauseInstanceOf(IllegalStateException.class);
                        Seen body =
                                EVENTS.stream()
                                        .filter(event -> "body".equals(event.phase()))
                                        .findFirst()
                                        .orElseThrow();
                        assertLegacyRun(executor, body, withBusiness, "req-stale", "tenant-b");
                    } finally {
                        MDC.clear();
                    }
                    EVENTS.clear();

                    // 场景 3：无有效 Span + 残留过期 traceId/spanId，任务内不得被旧 MDC 污染
                    MDC.put("traceId", "stale-trace");
                    MDC.put("spanId", "stale-span");
                    MDC.put("requestId", "req-no-span");
                    MDC.put("tenantId", "tenant-c");
                    Seen noSpanBody =
                            executor.submit(
                                            () -> {
                                                Seen captured = Seen.capture("body");
                                                EVENTS.add(captured);
                                                return captured;
                                            })
                                    .get(5, TimeUnit.SECONDS);
                    assertThat(noSpanBody.context().isValid()).isFalse();
                    assertThat(noSpanBody.traceId()).isNull();
                    assertThat(noSpanBody.spanId()).isNull();
                    assertThat(noSpanBody.requestId()).isEqualTo("req-no-span");
                    assertThat(noSpanBody.tenant()).isEqualTo("tenant-c");
                    assertWorkerRestored(executor);
                });
    }

    private static void assertLegacyRun(
            ThreadPoolTaskExecutor executor,
            Seen body,
            boolean withBusiness,
            String requestId,
            String tenant)
            throws Exception {
        // 先经单线程池队列屏障等待外层 TaskDecorator 的 finally(after) 与上下文恢复完成，再读取 EVENTS 快照。
        assertWorkerRestored(executor);
        assertThat(body.context()).isEqualTo(PARENT);
        assertThat(body.traceId()).isEqualTo(PARENT.getTraceId());
        assertThat(body.spanId()).isEqualTo(PARENT.getSpanId());
        assertThat(body.requestId()).isEqualTo(requestId);
        assertThat(body.tenant()).isEqualTo(tenant);
        List<Seen> recordedEvents = List.copyOf(EVENTS);
        if (withBusiness) {
            assertThat(recordedEvents)
                    .extracting(Seen::phase)
                    .containsExactly("before", "body", "after");
            assertThat(recordedEvents)
                    .allSatisfy(
                            seen -> {
                                assertThat(seen.traceId()).isEqualTo(PARENT.getTraceId());
                                assertThat(seen.spanId()).isEqualTo(PARENT.getSpanId());
                                assertThat(seen.requestId()).isEqualTo(requestId);
                                assertThat(seen.tenant()).isEqualTo(tenant);
                            });
        } else {
            assertThat(recordedEvents).extracting(Seen::phase).containsExactly("body");
        }
    }

    private static void assertWorkerRestored(ThreadPoolTaskExecutor executor) throws Exception {
        FutureTask<Seen> barrier = new FutureTask<>(() -> Seen.capture("restored"));
        executor.getThreadPoolExecutor().getQueue().put(barrier);
        Seen restored = barrier.get(5, TimeUnit.SECONDS);
        assertThat(restored.context().isValid()).isFalse();
        assertThat(restored.traceId()).isNull();
        assertThat(restored.spanId()).isNull();
        assertThat(restored.requestId()).isNull();
        assertThat(restored.tenant()).isNull();
    }
}
