package com.yggdrasil.labs.rpc.feign.client;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.BiConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.hook.RpcHookInvocation;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Client;
import feign.Request;
import feign.Response;

/** 包装 Feign Client，统一 Hook 与上下文传播。 */
public class RpcFeignClient implements Client {

    private static final Logger LOGGER = LoggerFactory.getLogger(RpcFeignClient.class);
    private static final ThreadLocal<SubclassTraceBinding> SUBCLASS_TRACE = new ThreadLocal<>();

    /** 仅允许进入 Hook 元数据的请求头，避免任意扩展凭据头经 Hook 或日志泄露。 */
    private static final Set<String> SAFE_ATTACHMENT_HEADERS =
            Set.of(
                    "accept",
                    "accept-encoding",
                    "accept-language",
                    "content-type",
                    "user-agent",
                    "x-request-id",
                    "x-correlation-id",
                    "x-trace-id",
                    "traceparent",
                    "tracestate",
                    "b3",
                    "x-b3-traceid",
                    "x-b3-spanid",
                    "x-b3-parentspanid",
                    "x-b3-sampled",
                    "x-b3-flags");

    private final Client delegate;
    private final RpcHookChain hookChain;
    private final RpcTracerBridge tracerBridge;
    private final FeignProperties properties;
    private final RpcTracingStrategy tracingStrategy;
    private final RpcFeignOkHttpCache okHttpCache = new RpcFeignOkHttpCache();

    public RpcFeignClient(
            Client delegate,
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            FeignProperties properties) {
        this(delegate, hookChain, tracerBridge, properties, null);
    }

    public RpcFeignClient(
            Client delegate,
            RpcHookChain hookChain,
            RpcTracerBridge tracerBridge,
            FeignProperties properties,
            RpcTracingStrategy tracingStrategy) {
        this.delegate = delegate;
        this.hookChain = hookChain;
        this.tracerBridge = tracerBridge;
        this.properties = properties;
        this.tracingStrategy = tracingStrategy;
        LOGGER.debug(
                "RpcFeignClient initialized with enabled={}, contextPropagationEnabled={}",
                properties.isEnabled(),
                properties.isContextPropagationEnabled());
    }

    Client withTracingStrategy(RpcTracingStrategy strategy) {
        if (strategy == null
                || tracingStrategy != null
                || !RpcFeignTransportClients.allowsTracing(this)) {
            return this;
        }
        Client traced =
                new RpcFeignCapability(hookChain, tracerBridge, properties, strategy)
                        .traceTransport(delegate);
        RpcFeignSendingClient sending = traced::execute;
        if (getClass() != RpcFeignClient.class) {
            // 自定义子类保留其虚调用与既有治理，并通过线程绑定让实际发送处创建 CLIENT Span。
            return new TracedSubclassClient(this, strategy, sending);
        }
        // 旧包装仍拥有其 Hook、Bridge 与开关，追踪由实际传输委托持有。
        return new RpcFeignClient(sending, hookChain, tracerBridge, properties, strategy);
    }

    static boolean isTracedSubclass(Client client) {
        return client instanceof TracedSubclassClient;
    }

    /** 判断该客户端实例是否已由 Mimir 实际承担角色追踪。 */
    static boolean hasActiveTracing(Client client) {
        return client instanceof TracedSubclassClient
                || (client instanceof RpcFeignClient rpcClient
                        && rpcClient.tracingStrategy != null
                        && rpcClient.allowsTracing());
    }

    /** 保留手动包装实例的治理及传播开关，供最终传输接管核对。 */
    public boolean allowsTracing() {
        return properties.isEnabled() && properties.isContextPropagationEnabled();
    }

    Client delegate() {
        return delegate;
    }

    private Response executeSubclassWithStrategy(
            RpcTracingStrategy strategy,
            Client tracedDelegate,
            Request request,
            Request.Options options)
            throws IOException {
        SubclassTraceBinding previous = SUBCLASS_TRACE.get();
        SUBCLASS_TRACE.set(new SubclassTraceBinding(this, strategy, tracedDelegate));
        try {
            return execute(request, options);
        } finally {
            if (previous == null) {
                SUBCLASS_TRACE.remove();
            } else {
                SUBCLASS_TRACE.set(previous);
            }
        }
    }

    @Override
    public Response execute(Request request, Request.Options options) throws IOException {
        SanitizedUrl sanitizedUrl = sanitizeUrl(request.url());
        if (!properties.isEnabled()) {
            if (LOGGER.isDebugEnabled()) {
                LOGGER.debug(
                        "RpcFeignClient: Filter disabled, bypassing for url={}",
                        sanitizedUrl.debugUrl());
            }
            return delegate.execute(request, options);
        }

        RpcCallMetadata metadata =
                RpcCallMetadata.builder()
                        .service(sanitizedUrl.service())
                        .method(request.httpMethod().name())
                        .protocol(protocol(sanitizedUrl))
                        .target(sanitizedUrl.target())
                        .attachments(toStringMap(request.headers()))
                        .build();
        RpcCallContext context = RpcCallContext.create(metadata);

        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "RpcFeignClient: Processing HTTP call - service={}, method={}, protocol={},"
                            + " target={}, url={}",
                    metadata.getService(),
                    metadata.getMethod(),
                    metadata.getProtocol(),
                    metadata.getTarget(),
                    sanitizedUrl.debugUrl());
        }

        long startNanos = System.nanoTime();
        try (RpcHookInvocation invocation = hookChain.open(context)) {
            // 在资源关闭前完成失败回调，保留 onError 先于 cleanup 的生命周期顺序。
            try {
                invocation.before();
                Response response = executeTransport(request, options, context);
                Duration duration = Duration.ofNanos(System.nanoTime() - startNanos);
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug(
                            "RpcFeignClient: HTTP call succeeded - service={}, method={}, url={},"
                                    + " status={}, duration={}ms",
                            metadata.getService(),
                            metadata.getMethod(),
                            sanitizedUrl.debugUrl(),
                            response.status(),
                            duration.toMillis());
                }
                invocation.completeSuccess(RpcCallResult.success(duration));
                return response;
            } catch (Throwable throwable) {
                Duration duration = Duration.ofNanos(System.nanoTime() - startNanos);
                if (LOGGER.isDebugEnabled()) {
                    LOGGER.debug(
                            "RpcFeignClient: HTTP call failed - service={}, method={}, url={},"
                                    + " duration={}ms, error={}",
                            metadata.getService(),
                            metadata.getMethod(),
                            sanitizedUrl.debugUrl(),
                            duration.toMillis(),
                            throwable.getClass().getSimpleName());
                }
                invocation.completeFailure(RpcCallResult.failure(duration, throwable), throwable);
                throw propagate(throwable);
            }
        }
    }

    private Response executeTransport(
            Request request, Request.Options options, RpcCallContext context) throws IOException {
        RpcTracingStrategy activeStrategy = activeTracingStrategy();
        Client transport = tracingDelegate();
        if (activeStrategy == null || !properties.isContextPropagationEnabled()) {
            return transport.execute(injectContext(request, context), options);
        }
        if (transport instanceof RpcFeignSendingClient) {
            return transport.execute(injectContext(request, context), options);
        }
        if (RpcFeignOptionalTypes.isOkHttpClient(transport)) {
            return okHttpCache
                    .resolve(transport, activeStrategy)
                    .execute(injectContext(request, context), options);
        }
        RpcFeignTransportClients.checkTransport(transport);
        Map<String, Collection<String>> headers = copyHeaders(request);
        headers.keySet().removeIf(RpcFeignClient::isW3cHeader);
        RpcTraceCall call = startTrace(activeStrategy, context, headers);
        long started = System.nanoTime();
        try {
            try (RpcTraceScope ignored = openTraceScope(call)) {
                Request wrapped = injectContext(copyRequest(request, headers), context);
                Response response = transport.execute(wrapped, options);
                finishTrace(
                        call,
                        RpcCallResult.success(elapsed(started)),
                        OptionalInt.of(response.status()));
                return response;
            }
        } catch (Throwable error) {
            finishTrace(call, RpcCallResult.failure(elapsed(started), error), OptionalInt.empty());
            throw propagate(error);
        }
    }

    private static Map<String, Collection<String>> copyHeaders(Request request) {
        return request.headers() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(request.headers());
    }

    private RpcTraceCall startTrace(
            RpcTracingStrategy strategy,
            RpcCallContext context,
            Map<String, Collection<String>> headers) {
        return startTrace(
                strategy,
                context.getMetadata(),
                (name, value) -> {
                    if (name == null) {
                        return;
                    }
                    headers.keySet().removeIf(key -> key.equalsIgnoreCase(name));
                    if (value != null) {
                        headers.put(name, java.util.List.of(value));
                    }
                });
    }

    static RpcTraceCall startTrace(
            RpcTracingStrategy strategy,
            RpcCallMetadata metadata,
            BiConsumer<String, String> writer) {
        try {
            RpcTraceCall call = strategy.startClient(metadata, writer);
            return call == null ? RpcTraceCall.noop() : call;
        } catch (RuntimeException error) {
            traceFailure("start", error);
            return RpcTraceCall.noop();
        }
    }

    static RpcTraceScope openTraceScope(RpcTraceCall call) {
        try {
            // 所有权交给返回的包装器；两个发送调用点均用 try-with-resources 关闭包装器，进而关闭此作用域。
            @SuppressWarnings("PMD.CloseResource")
            RpcTraceScope scope = call.openScope();
            return () -> {
                try {
                    if (scope != null) {
                        scope.close();
                    }
                } catch (RuntimeException error) {
                    traceFailure("scope.close", error);
                }
            };
        } catch (RuntimeException error) {
            traceFailure("scope.open", error);
            return RpcTraceScope.noop();
        }
    }

    static void finishTrace(RpcTraceCall call, RpcCallResult result, OptionalInt status) {
        try {
            call.finish(result, status);
        } catch (RuntimeException error) {
            traceFailure("finish", error);
        }
    }

    private static void traceFailure(String phase, RuntimeException error) {
        LOGGER.debug("RPC Feign 追踪失败: phase={}, type={}", phase, error.getClass().getSimpleName());
    }

    static Duration elapsed(long started) {
        return Duration.ofNanos(System.nanoTime() - started);
    }

    private static boolean isW3cHeader(String name) {
        return "traceparent".equalsIgnoreCase(name) || "tracestate".equalsIgnoreCase(name);
    }

    private static Request copyRequest(Request request, Map<String, Collection<String>> headers) {
        if (request.url() == null) {
            return request;
        }
        return Request.create(
                request.httpMethod(),
                request.url(),
                headers,
                request.body(),
                request.charset(),
                request.requestTemplate());
    }

    private Request injectContext(Request request, RpcCallContext context) {
        if (!properties.isContextPropagationEnabled()) {
            return request;
        }
        Map<String, String> injected = tracerBridge.inject(context);
        if (injected == null || injected.isEmpty()) {
            return request;
        }
        if (request.url() == null) {
            return request;
        }
        if (LOGGER.isDebugEnabled()) {
            LOGGER.debug(
                    "RpcFeignClient: Injecting context propagation headers: {}", injected.keySet());
        }
        Map<String, Collection<String>> newHeaders = copyHeaders(request);
        boolean w3cOwned = ownsW3c();
        injected.forEach(
                (key, value) -> {
                    if (key == null) {
                        return;
                    }
                    // 真实追踪启用时，旧桥继续提供 requestId 等扩展字段，标准字段仅由策略写入。
                    if (!w3cOwned || !isW3cHeader(key)) {
                        newHeaders.keySet().removeIf(existing -> existing.equalsIgnoreCase(key));
                        if (value != null) {
                            newHeaders.put(key, java.util.List.of(value));
                        }
                    }
                });
        return Request.create(
                request.httpMethod(),
                request.url(),
                newHeaders,
                request.body(),
                request.charset(),
                request.requestTemplate());
    }

    // 所有权绑定原客户端实例，必须按对象身份比较而非子类 equals。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private RpcTracingStrategy activeTracingStrategy() {
        if (tracingStrategy != null) {
            return tracingStrategy;
        }
        SubclassTraceBinding binding = SUBCLASS_TRACE.get();
        // 所有权绑定到本次调用的原客户端实例，必须按对象身份比较，不能采用子类的 equals。
        return binding != null && binding.owner() == this ? binding.strategy() : null;
    }

    private boolean ownsW3c() {
        return activeTracingStrategy() != null;
    }

    // 按原客户端实例身份匹配子类绑定，避免跨实例串用委托。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private Client tracingDelegate() {
        SubclassTraceBinding binding = SUBCLASS_TRACE.get();
        // 仅替换当前旧子类调用的发送委托，原实例和嵌套子类的绑定均保持独立。
        return binding != null && binding.owner() == this ? binding.delegate() : delegate;
    }

    private IOException propagate(Throwable throwable) throws IOException {
        if (throwable instanceof Error error) {
            throw error;
        }
        if (throwable instanceof IOException ioException) {
            return ioException;
        }
        if (throwable instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        return new IOException("RPC Feign call failed", throwable);
    }

    private Map<String, String> toStringMap(Map<String, Collection<String>> headers) {
        if (headers == null) {
            return Map.of();
        }
        Map<String, String> map = new LinkedHashMap<>();
        headers.forEach(
                (k, v) -> {
                    if (isSafeAttachmentHeader(k) && v != null && !v.isEmpty()) {
                        map.put(k, String.join(",", v));
                    }
                });
        return map;
    }

    private SanitizedUrl sanitizeUrl(String rawUrl) {
        if (rawUrl == null) {
            return placeholder("[missing-url]");
        }
        try {
            URI uri = URI.create(rawUrl);
            if (uri.isOpaque()) {
                return placeholder("[opaque-url]");
            }
            if (uri.isAbsolute()) {
                if (uri.getHost() == null) {
                    return placeholder("[invalid-authority]");
                }
                String authority = authority(uri);
                String path = uri.getRawPath() == null ? "" : uri.getRawPath();
                return new SanitizedUrl(
                        uri.getHost(), authority, uri.getScheme() + "://" + authority + path);
            }
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            return new SanitizedUrl("[unknown-service]", path, path);
        } catch (IllegalArgumentException exception) {
            return placeholder("[invalid-url]");
        }
    }

    private SanitizedUrl placeholder(String value) {
        return new SanitizedUrl("[unknown-service]", value, value);
    }

    private String authority(URI uri) {
        return RpcFeignTransportClients.formatAuthority(uri.getHost(), uri.getPort(), null);
    }

    private record SubclassTraceBinding(
            RpcFeignClient owner, RpcTracingStrategy strategy, Client delegate) {}

    private static final class TracedSubclassClient implements RpcFeignSendingClient {
        private final RpcFeignClient subclass;
        private final RpcTracingStrategy strategy;
        private final Client delegate;

        private TracedSubclassClient(
                RpcFeignClient subclass, RpcTracingStrategy strategy, Client delegate) {
            this.subclass = subclass;
            this.strategy = strategy;
            this.delegate = delegate;
        }

        @Override
        public Response execute(Request request, Request.Options options) throws IOException {
            return subclass.executeSubclassWithStrategy(strategy, delegate, request, options);
        }
    }

    private String protocol(SanitizedUrl sanitizedUrl) {
        String debugUrl = sanitizedUrl.debugUrl();
        if (debugUrl.startsWith("[")) {
            return null;
        }
        return URI.create(debugUrl).getScheme();
    }

    private record SanitizedUrl(String service, String target, String debugUrl) {}

    private static boolean isSafeAttachmentHeader(String name) {
        return name != null && SAFE_ATTACHMENT_HEADERS.contains(name.toLowerCase(Locale.ROOT));
    }
}
