package com.yggdrasil.labs.tracing.config;

import java.util.function.UnaryOperator;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.task.TaskDecorator;
import org.springframework.util.ClassUtils;

import com.yggdrasil.labs.log.config.TaskContextPropagation;
import com.yggdrasil.labs.log.task.MdcTasks;
import com.yggdrasil.labs.tracing.task.TracingTasks;
import com.yggdrasil.labs.tracing.tracing.TracingPipeline;

/** 提供追踪任务包装及日志 Starter 的可选配合。 */
@AutoConfiguration(
        after = TracingPipelineAutoConfiguration.class,
        beforeName = "com.yggdrasil.labs.log.config.MdcTaskExecutionAutoConfiguration")
@ConditionalOnProperty(prefix = "mimir.boot.tracing", name = "enabled", havingValue = "true")
public class TracingTaskBeansAutoConfiguration {
    private static final String MDC_TASKS_CLASS = "com.yggdrasil.labs.log.task.MdcTasks";

    @Bean
    @ConditionalOnMissingBean
    TracingTasks mimirTracingTasks(TracingPipeline pipeline, Environment environment) {
        return new TracingTasks(pipeline.registry(), resolveMdcOuter(environment));
    }

    private static UnaryOperator<TaskDecorator> resolveMdcOuter(Environment environment) {
        if (Boolean.TRUE.equals(
                        environment.getProperty("mimir.boot.log.mdc.enabled", Boolean.class))
                && ClassUtils.isPresent(
                        MDC_TASKS_CLASS,
                        TracingTaskBeansAutoConfiguration.class.getClassLoader())) {
            return LogMdcBridge.mdcOuter();
        }
        return UnaryOperator.identity();
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "com.yggdrasil.labs.log.config.TaskContextPropagation")
    static class LogTaskConfiguration {
        @Bean
        @ConditionalOnMissingBean(TaskContextPropagation.class)
        TaskContextPropagation mimirTaskContextPropagation(TracingTasks tasks) {
            return tasks::compose;
        }
    }

    private static final class LogMdcBridge {
        private static UnaryOperator<TaskDecorator> mdcOuter() {
            return MdcTasks::compose;
        }
    }
}
