package com.yggdrasil.labs.tracing.task;

import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.task.ThreadPoolTaskExecutorCustomizer;
import org.springframework.core.task.TaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.util.ClassUtils;

/** 在初始化前为默认池安装唯一装饰器，不修改可供用户复用的 Builder。 */
class TracingApplicationTaskExecutorPostProcessor implements BeanPostProcessor {
    static final String LEGACY_BUILDER = "org.springframework.boot.task.TaskExecutorBuilder";
    private static final String LEGACY_CUSTOMIZER =
            "org.springframework.boot.task.TaskExecutorCustomizer";
    private static final String TASK_PROPAGATION_CLASS =
            "com.yggdrasil.labs.log.config.TaskContextPropagation";
    private static final Logger LOGGER =
            LoggerFactory.getLogger(TracingApplicationTaskExecutorPostProcessor.class);

    private final ListableBeanFactory beanFactory;
    private final ObjectProvider<ThreadPoolTaskExecutorCustomizer> customizers;
    private final ObjectProvider<TaskDecorator> decorators;
    private final ObjectProvider<TracingTasks> tasks;

    TracingApplicationTaskExecutorPostProcessor(
            ListableBeanFactory beanFactory,
            ObjectProvider<ThreadPoolTaskExecutorCustomizer> customizers,
            ObjectProvider<TaskDecorator> decorators,
            ObjectProvider<TracingTasks> tasks) {
        this.beanFactory = beanFactory;
        this.customizers = customizers;
        this.decorators = decorators;
        this.tasks = tasks;
    }

    @Override
    public Object postProcessBeforeInitialization(Object bean, String name) {
        if (!TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME.equals(name)
                || !(bean instanceof ThreadPoolTaskExecutor executor)) {
            return bean;
        }
        List<String> others =
                Stream.concat(legacyCustomizers(), customizers.orderedStream())
                        .map(customizer -> customizer.getClass().getName())
                        .toList();
        if (!others.isEmpty()) {
            LOGGER.info(
                    "检测到 {} 个执行器定制器 {}，默认执行器未自动接入追踪传播；请在定制器中使用 TracingTasks.compose(existing)",
                    others.size(),
                    others);
            return bean;
        }
        executor.setTaskDecorator(composeDecorator(decorators.getIfUnique()));
        return bean;
    }

    private TaskDecorator composeDecorator(TaskDecorator business) {
        if (ClassUtils.isPresent(TASK_PROPAGATION_CLASS, getClass().getClassLoader())) {
            TaskDecorator composed = LogPropagationBridge.composeIfUnique(beanFactory, business);
            if (composed != null) {
                return composed;
            }
        }
        return tasks.getObject().compose(business);
    }

    private static final class LogPropagationBridge {
        private static TaskDecorator composeIfUnique(
                ListableBeanFactory beanFactory, TaskDecorator business) {
            var propagation =
                    beanFactory
                            .getBeanProvider(
                                    com.yggdrasil.labs.log.config.TaskContextPropagation.class)
                            .getIfUnique();
            return propagation == null ? null : propagation.compose(business);
        }
    }

    private Stream<?> legacyCustomizers() {
        ClassLoader loader = getClass().getClassLoader();
        if (!ClassUtils.isPresent(LEGACY_CUSTOMIZER, loader)) {
            return Stream.empty();
        }
        return beanFactory
                .getBeanProvider(ClassUtils.resolveClassName(LEGACY_CUSTOMIZER, loader))
                .orderedStream();
    }
}
