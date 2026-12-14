package com.yggdrasil.labs.rpc.dubbo.tracing;

import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Result;

/** 按调用和角色协调追踪与观察 Wrapper 的逆序回调，兼容显式排在 default 之前的观察扩展。 */
public enum DubboObservationCompletion {
    CLIENT,
    SERVER;

    void enter(Invocation invocation) {
        invocation.put(this, Boolean.TRUE);
    }

    boolean pending(Invocation invocation) {
        return Boolean.TRUE.equals(invocation.get(this));
    }

    /** 在角色回调中提交终态；若外层观察回调还未执行，交给它使用最终结果提交。 */
    public void finish(Invocation invocation, DubboTraceCall call, Result result, Throwable error) {
        if (pending(invocation)) {
            invocation.put(this, call);
        } else {
            call.finishInScope(result, error);
        }
    }

    void leave(Invocation invocation, Result result, Throwable error) {
        Object pending = invocation.get(this);
        invocation.put(this, null);
        if (pending instanceof DubboTraceCall call) {
            call.finishInScope(result, error);
        }
    }
}
