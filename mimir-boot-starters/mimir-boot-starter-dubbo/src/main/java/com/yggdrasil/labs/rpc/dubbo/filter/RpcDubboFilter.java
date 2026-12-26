package com.yggdrasil.labs.rpc.dubbo.filter;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.RpcInvocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcAsyncHookInvocation;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.rpc.dubbo.tracing.DubboTraceCall;

/** 将 Dubbo 调用接入统一 Hook 生命周期与线程追踪作用域。 */
@Activate(group = {CommonConstants.CONSUMER, CommonConstants.PROVIDER})
public class RpcDubboFilter implements Filter {

    private static final Logger LOGGER = LoggerFactory.getLogger(RpcDubboFilter.class);

    // 作用域由 closeScope 在同步返回和异步转交边界关闭；try-with-resources 会改变清理异常语义。
    @SuppressWarnings("PMD.CloseResource")
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        RpcDubboSupportHolder.Snapshot support = RpcDubboSupportHolder.current();
        DubboProperties properties = support.properties();
        RpcHookChain hookChain = support.hookChain();
        RpcTracerBridge tracerBridge = support.tracerBridge();

        if (isUninitialized(properties, hookChain, tracerBridge)) {
            // Spring 未初始化，降级为直通
            logBypass(invoker, invocation, "Spring not initialized, bypassing filter");
            return invoker.invoke(invocation);
        }
        if (!properties.isEnabled()) {
            logBypass(invoker, invocation, "Filter disabled, bypassing");
            return invoker.invoke(invocation);
        }

        boolean providerSide = isProviderSide(invoker);
        DubboTraceCall tracingCall = resolveTraceCall(support, invocation, providerSide);

        Map<String, String> attachments = copyAttachments(snapshotAttachments(invocation));

        RpcCallMetadata metadata = buildMetadata(invoker, invocation, attachments);
        RpcCallContext context = RpcCallContext.create(metadata);

        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "RpcDubboFilter: Processing RPC call - service={}, method={}, protocol={},"
                            + " target={}",
                    metadata.getService(),
                    metadata.getMethod(),
                    metadata.getProtocol(),
                    metadata.getTarget());
        }

        long startNanos = System.nanoTime();
        RpcTraceScope traceScope = RpcTraceScope.noop();
        RpcTraceScope bridgeScope = RpcTraceScope.noop();
        Throwable primaryFailure = null;
        boolean providerBridgePropagation = useProviderBridge(support, providerSide);
        Map<String, String> bridgeAttachments =
                support.tracingEnabled() ? withoutTraceContext(attachments) : attachments;

        try {
            RpcAsyncHookInvocation hookInvocation = hookChain.openAsync(context);
            boolean asyncInvocation = false;
            try {
                if (providerBridgePropagation) {
                    RpcTraceScope extractedScope =
                            tracerBridge.extractScope(context, bridgeAttachments);
                    bridgeScope = extractedScope == null ? RpcTraceScope.noop() : extractedScope;
                }
                if (tracingCall != null) {
                    // 自定义 Bridge 先安装业务上下文，标准追踪随后覆盖 Trace/Span 身份并保留自定义 requestId。
                    traceScope = tracingCall.openScope(providerSide && !providerBridgePropagation);
                }
                hookInvocation.before();

                injectContext(
                        properties,
                        providerSide,
                        support.tracingEnabled(),
                        tracerBridge,
                        context,
                        invocation);

                Result result = invoker.invoke(invocation);
                if (result instanceof AsyncRpcResult) {
                    closeScope(traceScope, null);
                    traceScope = RpcTraceScope.noop();
                    closeScope(bridgeScope, null);
                    bridgeScope = RpcTraceScope.noop();
                    registerAsyncCompletion(
                            result,
                            hookInvocation,
                            metadata,
                            startNanos,
                            providerSide,
                            providerBridgePropagation,
                            tracerBridge,
                            context,
                            bridgeAttachments,
                            tracingCall);
                    asyncInvocation = true;
                } else {
                    primaryFailure = resolveFailure(result, null);
                    completeCall(hookInvocation, metadata, startNanos, result, null);
                }
                return result;
            } catch (Throwable throwable) {
                primaryFailure = throwable;
                completeCall(hookInvocation, metadata, startNanos, null, throwable);
                throw propagate(throwable);
            } finally {
                if (!asyncInvocation) {
                    hookInvocation.completeWithoutResult();
                }
            }
        } finally {
            closeScope(traceScope, primaryFailure);
            closeScope(bridgeScope, primaryFailure);
        }
    }

    private static boolean useProviderBridge(
            RpcDubboSupportHolder.Snapshot support, boolean providerSide) {
        return providerSide
                && support.properties().isContextPropagationEnabled()
                && (!support.tracingEnabled()
                        || support.tracerBridge().getClass() != MdcRpcTracerBridge.class);
    }

    private DubboTraceCall resolveTraceCall(
            RpcDubboSupportHolder.Snapshot support, Invocation invocation, boolean providerSide) {
        if (!support.tracingEnabled()) {
            return null;
        }
        if (providerSide) {
            return invocation.get(RpcDubboProviderTracingFilter.class)
                            instanceof DubboTraceCall serverCall
                    ? serverCall
                    : null;
        }
        if (invocation.get(DubboTraceCall.class) instanceof DubboTraceCall clientCall) {
            clientCall.inject(invocation);
            return clientCall;
        }
        return null;
    }

    private void logBypass(Invoker<?> invoker, Invocation invocation, String reason) {
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "RpcDubboFilter: {} for service={}, method={}",
                    reason,
                    serviceName(invoker),
                    invocation.getMethodName());
        }
    }

    private static boolean isProviderSide(Invoker<?> invoker) {
        var url = invoker.getUrl();
        return url != null
                && CommonConstants.PROVIDER_SIDE.equals(url.getParameter(CommonConstants.SIDE_KEY));
    }

    private static String serviceName(Invoker<?> invoker) {
        Class<?> serviceType = invoker.getInterface();
        return serviceType == null ? "unknown" : serviceType.getName();
    }

    private static RpcCallMetadata buildMetadata(
            Invoker<?> invoker, Invocation invocation, Map<String, String> attachments) {
        var url = invoker.getUrl();
        return RpcCallMetadata.builder()
                .service(serviceName(invoker))
                .method(invocation.getMethodName())
                .protocol(url == null ? null : url.getProtocol())
                .target(url == null ? null : url.getAddress())
                .attachments(attachments)
                .build();
    }

    private boolean isUninitialized(
            DubboProperties properties, RpcHookChain hookChain, RpcTracerBridge tracerBridge) {
        return properties == null || hookChain == null || tracerBridge == null;
    }

    private void injectContext(
            DubboProperties properties,
            boolean providerSide,
            boolean tracingEnabled,
            RpcTracerBridge tracerBridge,
            RpcCallContext context,
            Invocation invocation) {
        if (properties.isContextPropagationEnabled() && !providerSide) {
            Map<String, String> injected = tracerBridge.inject(context);
            if (injected != null && !injected.isEmpty()) {
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug(
                            "RpcDubboFilter: Injecting context propagation headers: {}",
                            injected.keySet());
                }
                injected.forEach(
                        (key, value) -> {
                            if (!tracingEnabled
                                    || !("traceparent".equalsIgnoreCase(key)
                                            || "tracestate".equalsIgnoreCase(key))) {
                                invocation.setAttachment(key, value);
                            }
                        });
            }
        }
    }

    private void registerAsyncCompletion(
            Result result,
            RpcAsyncHookInvocation hookInvocation,
            RpcCallMetadata metadata,
            long startNanos,
            boolean providerSide,
            boolean providerBridgePropagation,
            RpcTracerBridge tracerBridge,
            RpcCallContext context,
            Map<String, String> attachments,
            DubboTraceCall tracingCall) {
        result.whenCompleteWithContext(
                (completedResult, throwable) -> {
                    RpcTraceScope completionScope = RpcTraceScope.noop();
                    RpcTraceScope bridgeCompletionScope = RpcTraceScope.noop();
                    try {
                        if (providerBridgePropagation) {
                            bridgeCompletionScope =
                                    extractCompletionScope(tracerBridge, context, attachments);
                        }
                        if (tracingCall != null) {
                            completionScope =
                                    tracingCall.openScope(
                                            !providerSide || !providerBridgePropagation);
                        }
                        completeCall(
                                hookInvocation, metadata, startNanos, completedResult, throwable);
                    } finally {
                        closeScope(completionScope, resolveFailure(completedResult, throwable));
                        closeScope(
                                bridgeCompletionScope, resolveFailure(completedResult, throwable));
                        hookInvocation.completeWithoutResult();
                    }
                });
    }

    private void completeCall(
            RpcAsyncHookInvocation hookInvocation,
            RpcCallMetadata metadata,
            long startNanos,
            Result result,
            Throwable throwable) {
        Duration duration = Duration.ofNanos(System.nanoTime() - startNanos);
        Throwable error =
                throwable != null
                        ? throwable
                        : result != null && result.hasException() ? result.getException() : null;
        if (error != null) {
            logFailure(metadata, duration, error);
            hookInvocation.completeFailure(RpcCallResult.failure(duration, error), error);
        } else {
            logSuccess(metadata, duration);
            hookInvocation.completeSuccess(RpcCallResult.success(duration));
        }
    }

    @SuppressWarnings("java:S1181") // 完成阶段追踪是辅助能力，失败时不得覆盖已完成的 RPC 结果
    private RpcTraceScope extractCompletionScope(
            RpcTracerBridge tracerBridge, RpcCallContext context, Map<String, String> attachments) {
        try {
            RpcTraceScope extractedScope =
                    tracerBridge.extractScope(
                            context, attachments == null ? Map.of() : attachments);
            return extractedScope == null ? RpcTraceScope.noop() : extractedScope;
        } catch (Throwable extractionFailure) {
            LOGGER.warn(
                    "RPC trace scope extraction failed during async completion; preserving RPC"
                            + " result, error={}",
                    extractionFailure.getClass().getName());
            return RpcTraceScope.noop();
        }
    }

    private void logSuccess(RpcCallMetadata metadata, Duration duration) {
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "RpcDubboFilter: RPC call succeeded - service={}, method={}, duration={}ms",
                    metadata.getService(),
                    metadata.getMethod(),
                    duration.toMillis());
        }
    }

    private RpcException propagate(Throwable throwable) {
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        return new RpcException(throwable);
    }

    private void logFailure(RpcCallMetadata metadata, Duration duration, Throwable error) {
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "RpcDubboFilter: RPC call failed - service={}, method={}, duration={}ms,"
                            + " error={}",
                    metadata.getService(),
                    metadata.getMethod(),
                    duration.toMillis(),
                    error.getClass().getSimpleName(),
                    error);
        }
    }

    private Throwable resolveFailure(Result result, Throwable throwable) {
        if (throwable != null) {
            return throwable;
        }
        return result != null && result.hasException() ? result.getException() : null;
    }

    // trace 清理必须吞掉所有 Throwable；按身份排除异常自身，避免 addSuppressed 自抑制。
    @SuppressWarnings({"java:S1181", "PMD.CompareObjectsWithEquals"})
    private void closeScope(RpcTraceScope scope, Throwable primaryFailure) {
        try {
            scope.close();
        } catch (Throwable closeFailure) {
            if (primaryFailure != null && closeFailure != primaryFailure) {
                primaryFailure.addSuppressed(closeFailure);
            }
            LOGGER.warn("RPC trace scope close failed", closeFailure);
        }
    }

    private Map<String, Object> snapshotAttachments(Invocation invocation) {
        if (invocation instanceof RpcInvocation rpcInvocation) {
            return rpcInvocation.copyObjectAttachments();
        }
        return invocation.getObjectAttachments();
    }

    private Map<String, String> copyAttachments(Map<String, Object> source) {
        if (source == null) {
            return Map.of();
        }
        Map<String, String> copied = new LinkedHashMap<>();
        source.forEach(
                (key, value) -> copied.put(key, value == null ? null : String.valueOf(value)));
        return copied;
    }

    private Map<String, String> withoutTraceContext(Map<String, String> source) {
        Map<String, String> copied = new LinkedHashMap<>(source);
        copied.keySet()
                .removeIf(
                        key ->
                                "traceparent".equalsIgnoreCase(key)
                                        || "tracestate".equalsIgnoreCase(key));
        return copied;
    }
}
