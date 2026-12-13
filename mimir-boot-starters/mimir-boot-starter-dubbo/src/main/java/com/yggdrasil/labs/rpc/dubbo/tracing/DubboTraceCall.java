package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

import com.yggdrasil.labs.common.constant.CommonConstants;
import com.yggdrasil.labs.common.constant.HttpHeaderConstants;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

/** 在协议线程和终态线程之间传递句柄，追踪故障不改变业务结果。 */
public final class DubboTraceCall {
    private static final Logger LOGGER = LoggerFactory.getLogger(DubboTraceCall.class);
    private final RpcTraceCall delegate;
    private final long started = System.nanoTime();
    private final AtomicBoolean finished = new AtomicBoolean();
    private final Map<String, String> headers;
    private final String requestId;
    private final boolean provider;

    private DubboTraceCall(
            RpcTraceCall delegate,
            Map<String, String> headers,
            String requestId,
            boolean provider) {
        this.delegate = delegate == null ? RpcTraceCall.noop() : delegate;
        this.headers = headers;
        this.requestId = requestId;
        this.provider = provider;
    }

    /** 使用调用方已捕获的依赖快照创建角色句柄，并保存客户端每次尝试使用的传播字段。 */
    public static DubboTraceCall start(
            RpcDubboSupportHolder.Snapshot support,
            Invoker<?> invoker,
            Invocation invocation,
            boolean provider) {
        Map<String, String> headers = new LinkedHashMap<>();
        RpcTraceCall call = RpcTraceCall.noop();
        boolean startedOk = false;
        try {
            URL url = invoker.getUrl();
            String serviceName =
                    invoker.getInterface() == null ? "unknown" : invoker.getInterface().getName();
            // 固定使用 "dubbo" 作为 OTel rpc.system 语义约定值。
            RpcCallMetadata metadata =
                    RpcCallMetadata.builder()
                            .service(serviceName)
                            .method(invocation.getMethodName())
                            .protocol("dubbo")
                            .target(url == null ? null : url.getAddress())
                            .build();
            call =
                    provider
                            ? support.tracingStrategy()
                                    .startServer(
                                            metadata,
                                            key -> DubboTraceAttachments.read(invocation, key))
                            : support.tracingStrategy().startClient(metadata, headers::put);
            startedOk = true;
        } catch (RuntimeException failure) {
            headers.clear();
            diagnostic(failure);
        }
        String inboundRequestId =
                provider
                        ? DubboTraceAttachments.read(
                                invocation, HttpHeaderConstants.REQUEST_ID_HEADER)
                        : MDC.get(CommonConstants.REQUEST_ID);
        DubboTraceCall created = new DubboTraceCall(call, headers, inboundRequestId, provider);
        if (!provider && startedOk) {
            created.inject(invocation);
        }
        return created;
    }

    /** 以本次集群调用的身份覆盖每次实际发送的载体，并主动清理残留标准双头。 */
    public void inject(Invocation invocation) {
        if (provider || headers.isEmpty()) {
            return;
        }
        try {
            DubboTraceAttachments.inject(invocation, headers);
        } catch (RuntimeException failure) {
            diagnostic(failure);
        }
    }

    /** 将作用域的关闭责任交给返回句柄，关闭时恢复线程上的请求身份。 */
    public RpcTraceScope openScope() {
        return openScope(provider);
    }

    /**
     * 打开线程追踪作用域。
     *
     * @param manageRequestId 在提供端是否由追踪适配器安装或清理 requestId；为 false 时保留自定义 Bridge
     *     已安装的身份。消费端仍恢复本次调用捕获的有效身份
     * @return 可关闭的作用域句柄
     */
    @SuppressWarnings("PMD.CloseResource")
    public RpcTraceScope openScope(boolean manageRequestId) {
        RpcTraceScope scope = null;
        try {
            scope = delegate.openScope();
            String previousRequestId = MDC.get(CommonConstants.REQUEST_ID);
            boolean modifiedRequestId = false;
            if ((manageRequestId || !provider) && MdcRpcTracerBridge.isValidIdentifier(requestId)) {
                MDC.put(CommonConstants.REQUEST_ID, requestId);
                modifiedRequestId = true;
            } else if (manageRequestId) {
                MDC.remove(CommonConstants.REQUEST_ID);
                modifiedRequestId = true;
            }
            boolean restoreRequestId = modifiedRequestId;
            RpcTraceScope opened = scope;
            return () -> {
                try {
                    if (opened != null) {
                        opened.close();
                    }
                } catch (RuntimeException failure) {
                    diagnostic(failure);
                } finally {
                    if (restoreRequestId) {
                        if (previousRequestId == null) {
                            MDC.remove(CommonConstants.REQUEST_ID);
                        } else {
                            MDC.put(CommonConstants.REQUEST_ID, previousRequestId);
                        }
                    }
                }
            };
        } catch (RuntimeException failure) {
            closeQuietly(scope);
            diagnostic(failure);
            return RpcTraceScope.noop();
        }
    }

    private static void closeQuietly(RpcTraceScope scope) {
        if (scope != null) {
            try {
                scope.close();
            } catch (RuntimeException closeFailure) {
                diagnostic(closeFailure);
            }
        }
    }

    /** 同步异常也要等待外层观察回调决定最终异常；Dubbo 不为 Error 调用 Listener，须就地收尾。 */
    @SuppressWarnings("PMD.UnusedLocalVariable") // 作用域由 try-with-resources 关闭。
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        try (var scope = openScope(provider)) {
            try {
                return invoker.invoke(invocation);
            } catch (RuntimeException | Error error) {
                var completion =
                        provider
                                ? DubboObservationCompletion.SERVER
                                : DubboObservationCompletion.CLIENT;
                if (error instanceof Error || !completion.pending(invocation)) {
                    finish(error);
                }
                throw error;
            }
        }
    }

    /** 在 Dubbo 完成线程安装作用域再记录终态。 */
    @SuppressWarnings("PMD.UnusedLocalVariable") // 回调线程的原作用域在退出时恢复。
    public void finishInScope(Result result, Throwable error) {
        try (var scope = openScope(provider)) {
            finish(result, error);
        }
    }

    /** 同时考虑异步回调异常和 Result 内携带的业务异常。 */
    public void finish(Result result, Throwable error) {
        Throwable completionFailure = unwrapCompletion(error);
        finish(
                completionFailure != null
                        ? completionFailure
                        : result != null && result.hasException() ? result.getException() : null);
    }

    /** 仅首次终态有效，迟到回包不能改写成功、失败或取消。 */
    public void finish(Throwable error) {
        if (!finished.compareAndSet(false, true)) {
            return;
        }
        Throwable unwrapped = unwrapCompletion(error);
        Duration duration = Duration.ofNanos(System.nanoTime() - started);
        try {
            delegate.finish(
                    unwrapped == null
                            ? RpcCallResult.success(duration)
                            : RpcCallResult.failure(duration, unwrapped),
                    OptionalInt.empty());
        } catch (RuntimeException failure) {
            diagnostic(failure);
        }
    }

    private static Throwable unwrapCompletion(Throwable error) {
        // Dubbo 逐层附加完成回调或 CompletableFuture 派生链会包装取消与业务失败，追踪记录原始异常。
        Throwable current = error;
        while (current instanceof CompletionException && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }

    private static void diagnostic(RuntimeException failure) {
        LOGGER.warn("Dubbo 追踪辅助操作失败，保留业务结果，异常类型={}", failure.getClass().getName());
    }
}
