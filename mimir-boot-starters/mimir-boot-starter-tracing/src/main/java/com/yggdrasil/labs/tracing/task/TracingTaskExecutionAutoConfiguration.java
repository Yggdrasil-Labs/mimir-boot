package com.yggdrasil.labs.tracing.task;

import java.util.concurrent.Executor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnThreading;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.autoconfigure.thread.Threading;
import org.springframework.boot.task.ThreadPoolTaskExecutorBuilder;
import org.springframework.boot.task.ThreadPoolTaskExecutorCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/** 仅向 Boot 默认平台执行器安装追踪与 MDC 的组合装饰器。 */
@AutoConfiguration(
        afterName = {
            "com.yggdrasil.labs.tracing.config.TracingAutoConfiguration",
            "com.yggdrasil.labs.tracing.config.TracingTaskBeansAutoConfiguration"
        },
        before = TaskExecutionAutoConfiguration.class,
        beforeName = "com.yggdrasil.labs.log.config.MdcTaskExecutionAutoConfiguration")
@ConditionalOnClass(ThreadPoolTaskExecutor.class)
@ConditionalOnProperty(prefix = "mimir.boot.tracing", name = "enabled", havingValue = "true")
public class TracingTaskExecutionAutoConfiguration {
    private static final Logger LOGGER =
            LoggerFactory.getLogger(TracingTaskExecutionAutoConfiguration.class);

    /** 在 Boot 注册默认 Builder 前确定是否允许自动安装。 */
    @Bean
    @ConditionalOnThreading(Threading.PLATFORM)
    @ConditionalOnMissingBean(
            value = {Executor.class, ThreadPoolTaskExecutorBuilder.class},
            type = TracingApplicationTaskExecutorPostProcessor.LEGACY_BUILDER)
    static TracingApplicationTaskExecutorPostProcessor tracingApplicationTaskExecutorPostProcessor(
            ListableBeanFactory beanFactory,
            ObjectProvider<ThreadPoolTaskExecutorCustomizer> customizers,
            ObjectProvider<TaskDecorator> decorators,
            ObjectProvider<TracingTasks> tasks) {
        return new TracingApplicationTaskExecutorPostProcessor(
                beanFactory, customizers, decorators, tasks);
    }

    /** 用户执行器、Builder 和虚拟线程由应用显式组合，保留其原有配置。 */
    @Bean
    static SmartInitializingSingleton tracingTaskExecutionNotice(
            ObjectProvider<TracingApplicationTaskExecutorPostProcessor> adapter) {
        return () -> {
            if (adapter.getIfAvailable() == null) {
                LOGGER.info(
                        "默认执行器未自动接入追踪传播；自动范围限于 Boot 默认 Builder 创建的平台池。用户执行器、Builder 或虚拟线程请使用"
                                + " TracingTasks.wrap 或 TracingTasks.compose 显式接入");
            }
        };
    }
}
