package com.yggdrasil.labs.log.config;

import org.springframework.core.task.TaskDecorator;

/**
 * 可选的任务上下文组合策略与默认执行器接管标记。
 *
 * <p>当外部模块（如 {@code mimir-boot-starter-tracing}）提供此 Bean 时，应由该模块自行接管默认执行器的唯一组合安装点；此时 {@link
 * MdcTaskExecutionAutoConfiguration} 自动退让。请勿在未配套提供执行器安装器时单独注册此 Bean。未注册此 Bean 时保留原 MDC 传播行为。
 */
@FunctionalInterface
public interface TaskContextPropagation {
    /** 组合原始业务装饰器；{@code business} 可为 {@code null}。 */
    TaskDecorator compose(TaskDecorator business);
}
