package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.util.function.Consumer;

import org.apache.dubbo.rpc.BaseFilter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.ListenableFilter;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;

import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

/** 原生扩展负责角色退让，外层顺序适配始终转交应用 wrapper 及其 Listener（含 ListenableFilter）。 */
abstract class DubboObservationAdapter implements BaseFilter, BaseFilter.Listener {
    private final BaseFilter delegate;
    private final boolean nativeObservation;

    DubboObservationAdapter(BaseFilter delegate, boolean nativeObservation) {
        this.delegate = delegate;
        this.nativeObservation = nativeObservation;
    }

    private boolean bypass() {
        return nativeObservation && RpcDubboSupportHolder.current().tracingEnabled();
    }

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        if (bypass()) {
            return invoker.invoke(invocation);
        }
        invocation.put(this, Boolean.TRUE);
        if (!nativeObservation && RpcDubboSupportHolder.current().tracingEnabled()) {
            completion().enter(invocation);
        }
        return delegate.invoke(invoker, invocation);
    }

    private DubboObservationCompletion completion() {
        return this instanceof ClusterFilter
                ? DubboObservationCompletion.CLIENT
                : DubboObservationCompletion.SERVER;
    }

    @Override
    public void onResponse(Result result, Invoker<?> invoker, Invocation invocation) {
        complete(
                invocation,
                result,
                null,
                listener -> listener.onResponse(result, invoker, invocation));
    }

    @Override
    public void onError(Throwable error, Invoker<?> invoker, Invocation invocation) {
        complete(invocation, null, error, listener -> listener.onError(error, invoker, invocation));
    }

    private void complete(
            Invocation invocation,
            Result result,
            Throwable error,
            Consumer<BaseFilter.Listener> callback) {
        if (!consumeDelegated(invocation)) {
            return;
        }
        Throwable failure = error;
        try {
            notifyListener(invocation, callback);
        } catch (RuntimeException | Error thrown) {
            failure = thrown;
            throw thrown;
        } finally {
            if (!nativeObservation) {
                completion().leave(invocation, result, failure);
            }
        }
    }

    @SuppressWarnings("deprecation") // 兼容仍继承 Dubbo ListenableFilter 的应用自定义观察扩展。
    private void notifyListener(Invocation invocation, Consumer<BaseFilter.Listener> callback) {
        if (delegate instanceof ListenableFilter listenableFilter) {
            try {
                BaseFilter.Listener listener = listenableFilter.listener(invocation);
                if (listener != null) {
                    callback.accept(listener);
                }
            } finally {
                listenableFilter.removeListener(invocation);
            }
        } else if (delegate instanceof BaseFilter.Listener listener) {
            callback.accept(listener);
        }
    }

    private boolean consumeDelegated(Invocation invocation) {
        if (Boolean.TRUE.equals(invocation.get(this))) {
            invocation.put(this, null);
            return true;
        }
        return false;
    }
}
