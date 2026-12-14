package com.yggdrasil.labs.rpc.core.tracing;

import java.util.OptionalInt;

import com.yggdrasil.labs.rpc.core.context.RpcCallResult;

/** 可跨线程持有的 RPC 调用句柄；线程作用域与调用终态分别管理。 */
public interface RpcTraceCall {

    /**
     * 在当前线程打开作用域，并在同一线程关闭；关闭不结束调用。
     *
     * <p>同一调用句柄可在异步跨线程的不同阶段多次打开作用域，返回值不得为 {@code null}。
     *
     * @return 非空的线程作用域句柄
     */
    RpcTraceScope openScope();

    /**
     * 提交终态；实现必须隔离追踪故障，且并发重复调用仅首次生效。
     *
     * @param result 非空的调用结果
     * @param httpStatus 非空的 HTTP 状态码（无状态码或非 HTTP 协议传 {@link OptionalInt#empty()}）
     */
    void finish(RpcCallResult result, OptionalInt httpStatus);

    /**
     * 提交无 HTTP 状态码的终态（供 Dubbo 等非 HTTP 协议便捷调用）。
     *
     * @param result 非空的调用结果
     */
    default void finish(RpcCallResult result) {
        finish(result, OptionalInt.empty());
    }

    /** 返回不改变上下文且不记录终态的句柄。 */
    static RpcTraceCall noop() {
        return NoopRpcTrace.CALL;
    }
}
