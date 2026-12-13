package com.yggdrasil.labs.rpc.dubbo.filter;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;

import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.rpc.dubbo.tracing.DubboFutureTrace;
import com.yggdrasil.labs.rpc.dubbo.tracing.DubboObservationCompletion;
import com.yggdrasil.labs.rpc.dubbo.tracing.DubboTraceCall;

/** 在 ConsumerContextFilter 之后、观察 Wrapper 之前覆盖一次逻辑集群调用。 */
@Activate(group = CommonConstants.CONSUMER, order = Integer.MIN_VALUE + 49)
public final class RpcDubboClusterFilter implements ClusterFilter, ClusterFilter.Listener {
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        var support = RpcDubboSupportHolder.current();
        if (!support.tracingEnabled()) {
            return invoker.invoke(invocation);
        }
        DubboTraceCall call = DubboTraceCall.start(support, invoker, invocation, false);
        invocation.put(DubboTraceCall.class, call);
        String serviceName =
                invoker.getInterface() == null ? null : invoker.getInterface().getName();
        boolean proxyOwnsCompletion =
                DubboFutureTrace.claim(
                        serviceName,
                        invocation.getMethodName(),
                        invocation.getParameterTypes(),
                        call);
        invocation.put(RpcDubboClusterFilter.class, new Completion(call, proxyOwnsCompletion));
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
        // 集群 Listener 按逆序执行，含观察 Wrapper 的业务回调调整结果后才提交 CLIENT 终态。
        if (invocation.get(RpcDubboClusterFilter.class) instanceof Completion completion
                && !completion.proxyOwned()) {
            DubboObservationCompletion.CLIENT.finish(invocation, completion.call(), result, error);
        }
    }

    private record Completion(DubboTraceCall call, boolean proxyOwned) {}
}
