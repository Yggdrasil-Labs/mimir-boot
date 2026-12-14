package com.yggdrasil.labs.rpc.core.tracing;

import java.util.OptionalInt;

import com.yggdrasil.labs.rpc.core.context.RpcCallResult;

/** 共享的空操作追踪句柄与作用域单例，避免热路径重复分配。 */
final class NoopRpcTrace {

    static final RpcTraceScope SCOPE =
            () -> {
                // 无需恢复上下文。
            };

    static final RpcTraceCall CALL =
            new RpcTraceCall() {
                @Override
                public RpcTraceScope openScope() {
                    return SCOPE;
                }

                @Override
                public void finish(RpcCallResult result, OptionalInt httpStatus) {
                    // 未安装追踪策略或策略故障时继续业务调用。
                }
            };

    private NoopRpcTrace() {}
}
