package com.yggdrasil.labs.log.web;

import jakarta.servlet.http.HttpServletRequest;

/** 可选的访问日志上下文桥，避免 Log 强依赖追踪实现。 */
public interface AccessLogContext {
    /** 捕获当前入口的追踪与日志身份。 */
    RunnableScope capture();

    /** 有容器终态所有者时，移交最终日志回调；否则使用原日志生命周期。 */
    default boolean deferUntilCompletion(HttpServletRequest request, Runnable action) {
        return false;
    }

    /** 可重复恢复且在退出时归还调用线程状态的日志快照。 */
    @FunctionalInterface
    interface RunnableScope {
        /** 在快照身份下执行回调，保留其异常语义。 */
        void run(Runnable action);
    }
}
