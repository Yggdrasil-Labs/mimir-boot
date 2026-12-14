package com.yggdrasil.labs.rpc.dubbo.filter;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;

import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.rpc.dubbo.tracing.DubboObservationCompletion;
import com.yggdrasil.labs.rpc.dubbo.tracing.DubboTraceCall;

/** 在 ContextFilter 之后、观察 Wrapper 之前开始观察，覆盖业务过滤器的早退和异常。 */
@Activate(group = CommonConstants.PROVIDER, order = Integer.MIN_VALUE + 49)
public final class RpcDubboProviderTracingFilter implements Filter, Filter.Listener {
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        var support = RpcDubboSupportHolder.current();
        if (!support.tracingEnabled()) {
            return invoker.invoke(invocation);
        }
        DubboTraceCall call = DubboTraceCall.start(support, invoker, invocation, true);
        // 与消费端集群句柄分开保存，injvm 和嵌套调用不会覆盖 CLIENT 的所有权。
        invocation.put(RpcDubboProviderTracingFilter.class, call);
        return call.invoke(invoker, invocation);
    }

    @Override
    public void onResponse(Result result, Invoker<?> invoker, Invocation invocation) {
        finish(invocation, result, null);
    }

    @Override
    public void onError(Throwable error, Invoker<?> invoker, Invocation invocation) {
        finish(invocation, null, error);
    }

    private void finish(Invocation invocation, Result result, Throwable error) {
        // Dubbo 按过滤器逆序回调，含观察 Wrapper 的业务回调调整结果后才记录 SERVER 终态。
        if (invocation.get(RpcDubboProviderTracingFilter.class) instanceof DubboTraceCall call) {
            DubboObservationCompletion.SERVER.finish(invocation, call, result, error);
        }
    }
}
