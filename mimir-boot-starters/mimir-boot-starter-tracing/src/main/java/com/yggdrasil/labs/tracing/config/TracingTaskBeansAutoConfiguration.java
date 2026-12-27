package com.yggdrasil.labs.tracing.config;

import java.util.function.UnaryOperator;

import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.task.TaskDecorator;
import org.springframework.util.ClassUtils;

import com.yggdrasil.labs.log.config.MdcPropagationCondition;
import com.yggdrasil.labs.log.config.TaskContextPropagation;
import com.yggdrasil.labs.log.task.MdcTasks;
import com.yggdrasil.labs.tracing.core.ConditionalOnTracingProperty;
import com.yggdrasil.labs.tracing.core.TracingPipeline;
import com.yggdrasil.labs.tracing.task.TracingTasks;

/** 提供追踪任务包装及日志 Starter 的可选配合。 */
@AutoConfiguration(
        after = TracingPipelineAutoConfiguration.class,
        beforeName = "com.yggdrasil.labs.log.config.MdcTaskExecutionAutoConfiguration")
@ConditionalOnTracingProperty("mimir.boot.tracing.enabled")
public class TracingTaskBeansAutoConfiguration {
    private static final String MDC_TASKS_CLASS = "com.yggdrasil.labs.log.task.MdcTasks";
    private static final String MDC_CONDITION_CLASS =
            "com.yggdrasil.labs.log.config.MdcPropagationCondition";

    @Bean
    @ConditionalOnMissingBean
    TracingTasks mimirTracingTasks(
            TracingPipeline pipeline,
            Environment environment,
            ConfigurableListableBeanFactory beanFactory) {
        return new TracingTasks(
                pipeline.registry(),
                resolveMdcOuter(environment, beanFactory.getBeanClassLoader()));
    }

    private static UnaryOperator<TaskDecorator> resolveMdcOuter(
            Environment environment, ClassLoader classLoader) {
        if (!ClassUtils.isPresent(MDC_TASKS_CLASS, classLoader)) {
            return UnaryOperator.identity();
        }
        // 旧版 Log 尚未提供统一入口，只在该入口缺席时保留原有读取语义。
        boolean enabled =
                ClassUtils.isPresent(MDC_CONDITION_CLASS, classLoader)
                        ? LogMdcConditionBridge.isEnabled(environment)
                        : Boolean.TRUE.equals(
                                environment.getProperty(
                                        "mimir.boot.log.mdc.enabled", Boolean.class));
        return enabled ? LogMdcBridge.mdcOuter() : UnaryOperator.identity();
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

    private static final class LogMdcConditionBridge {
        private static boolean isEnabled(Environment environment) {
            return MdcPropagationCondition.isEnabled(environment);
        }
    }
}
