package com.yggdrasil.labs.rpc.feign.client;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalInt;

import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;

import feign.Client;
import feign.Request;
import feign.Response;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.HttpUrl;
import okhttp3.Interceptor;

/** 在 OkHttp 的逐次网络发送处记录角色 Span，覆盖状态码重放及认证重放。 */
final class RpcFeignOkHttpClient implements RpcFeignSendingClient {
    private final okhttp3.OkHttpClient client;
    private final RpcTracingStrategy strategy;

    RpcFeignOkHttpClient(Client original, RpcTracingStrategy strategy) {
        try {
            Field field = original.getClass().getDeclaredField("delegate");
            field.setAccessible(true);
            client = (okhttp3.OkHttpClient) field.get(original);
            if (client == null) {
                throw new IllegalStateException("Mimir Feign OkHttp 实际传输 delegate 为空");
            }
            if (client.retryOnConnectionFailure()
                    || client.followRedirects()
                    || client.followSslRedirects()) {
                throw new IllegalStateException(
                        "Mimir Feign OkHttp 追踪要求显式配置"
                            + " retryOnConnectionFailure=false、followRedirects=false、followSslRedirects=false；不自动修改用户策略");
            }
            this.strategy = strategy;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(
                    "Mimir Feign 无法定位 OkHttp 实际传输；支持基线为 Feign 13.5 / OkHttp 5.5.1", error);
        }
    }

    @Override
    public Response execute(Request request, Request.Options options) throws IOException {
        // Feign 13.5 会按 Options 再复制客户端并覆盖 followRedirects，故逐次核对最终选项。
        if (options != null && options.isFollowRedirects()) {
            throw new IllegalStateException(
                    "Mimir Feign OkHttp 追踪要求 Request.Options.followRedirects=false");
        }
        // 每次 Feign 调用独享尝试状态；复制客户端仍共享原连接池、调度器及应用策略。
        AttemptListener attempts = new AttemptListener(strategy);
        okhttp3.OkHttpClient.Builder builder =
                client.newBuilder()
                        .eventListenerFactory(
                                call -> {
                                    EventListener existing =
                                            client.eventListenerFactory().create(call);
                                    return existing == null ? attempts : existing.plus(attempts);
                                })
                        .addInterceptor(chain -> executeCall(chain, attempts, chain.request()));
        // 置于用户网络拦截器之前，确保新建连接与 keep-alive 复用下均可看到本次尝试的作用域与最终 W3C 头。
        builder.networkInterceptors().add(0, chain -> executeAttempt(chain, attempts));
        Client delegate = new feign.okhttp.OkHttpClient(builder.build());
        try {
            return delegate.execute(request, options);
        } finally {
            attempts.closeRemaining();
        }
    }

    private static okhttp3.Response executeCall(
            Interceptor.Chain chain, AttemptListener attempts, okhttp3.Request request)
            throws IOException {
        try {
            okhttp3.Response response = chain.proceed(request);
            attempts.finishSuccess(response.code());
            return response;
        } catch (IOException | RuntimeException | Error error) {
            attempts.fail(error);
            throw error;
        }
    }

    private static okhttp3.Response executeAttempt(
            Interceptor.Chain chain, AttemptListener attempts) throws IOException {
        okhttp3.Request request = chain.request();
        attempts.start(request);
        okhttp3.Request.Builder builder =
                request.newBuilder().removeHeader("traceparent").removeHeader("tracestate");
        attempts.headers.forEach(
                (name, value) -> {
                    builder.removeHeader(name);
                    if (value != null) {
                        builder.header(name, value);
                    }
                });
        return executeCall(chain, attempts, builder.build());
    }

    private static final class AttemptListener extends EventListener {
        private final RpcTracingStrategy strategy;
        private final Map<String, String> headers = new LinkedHashMap<>();
        private RpcTraceCall current;
        private RpcTraceScope scope;
        private long started;

        private AttemptListener(RpcTracingStrategy strategy) {
            this.strategy = strategy;
        }

        @Override
        public void proxySelectStart(Call call, HttpUrl url) {
            // 路由选择在同步调用线程中先于 DNS/TCP/TLS 执行；缓存命中则无需建立发送 Span。
            start(call.request().newBuilder().url(url).build());
        }

        @Override
        public void followUpDecision(
                Call call, okhttp3.Response response, okhttp3.Request nextRequest) {
            if (nextRequest != null) {
                // 前次网络回调已关闭其作用域，重放沿用业务父节点而不成为前次尝试的子节点。
                start(nextRequest);
            }
        }

        private void start(okhttp3.Request request) {
            if (current != null) {
                return;
            }
            HttpUrl url = request.url();
            RpcCallMetadata metadata =
                    RpcCallMetadata.builder()
                            .service(url.host())
                            .method(request.method())
                            .protocol(url.scheme())
                            .target(
                                    RpcFeignTransportClients.formatAuthority(
                                            url.host(), url.port(), url.scheme()))
                            .build();
            headers.clear();
            current =
                    RpcFeignClient.startTrace(
                            strategy,
                            metadata,
                            (name, value) -> {
                                if (name == null) {
                                    return;
                                }
                                headers.keySet().removeIf(key -> key.equalsIgnoreCase(name));
                                headers.put(name, value);
                            });
            started = System.nanoTime();
            scope = RpcFeignClient.openTraceScope(current);
        }

        private void finishSuccess(int statusCode) {
            if (current == null) {
                return;
            }
            finish(
                    RpcCallResult.success(RpcFeignClient.elapsed(started)),
                    OptionalInt.of(statusCode));
        }

        private void fail(Throwable error) {
            if (current != null) {
                finish(
                        RpcCallResult.failure(RpcFeignClient.elapsed(started), error),
                        OptionalInt.empty());
            }
        }

        private void closeRemaining() {
            if (current != null) {
                finish(
                        RpcCallResult.failure(
                                RpcFeignClient.elapsed(started),
                                new IllegalStateException("OkHttp call exited before completion")),
                        OptionalInt.empty());
            } else if (scope != null) {
                try (RpcTraceScope ignored = scope) {
                    scope = null;
                }
            }
        }

        private void finish(RpcCallResult result, OptionalInt status) {
            if (current == null) {
                return;
            }
            RpcTraceCall completed = current;
            current = null;
            try (RpcTraceScope ignored = scope) {
                scope = null;
                RpcFeignClient.finishTrace(completed, result, status);
            }
        }
    }
}
