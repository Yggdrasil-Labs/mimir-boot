package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.sun.net.httpserver.HttpServer;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Feign;
import feign.Request;
import feign.Retryer;

class RpcFeignOkHttpTest {

    @Test
    void dnsFailureBeforeNetworkInterceptorFinishesOneFailedCall() {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        UnknownHostException failure = new UnknownHostException("controlled DNS failure");
        List<String> events = new CopyOnWriteArrayList<>();
        okhttp3.OkHttpClient http =
                safeClientBuilder()
                        .dns(
                                hostname -> {
                                    assertThat(strategy.started).isEqualTo(1);
                                    throw failure;
                                })
                        .eventListener(
                                new okhttp3.EventListener() {
                                    @Override
                                    public void callStart(okhttp3.Call call) {
                                        events.add("start");
                                    }

                                    @Override
                                    public void dnsStart(okhttp3.Call call, String domainName) {
                                        events.add("dns");
                                    }

                                    @Override
                                    public void callFailed(okhttp3.Call call, IOException error) {
                                        assertThat(error).isSameAs(failure);
                                        events.add("failed");
                                    }
                                })
                        .build();
        try {
            feign.Client client = tracedClient(http, strategy);
            Request request = request("http://dns-failure.test/ping");

            assertThatThrownBy(() -> client.execute(request, options())).isSameAs(failure);

            assertThat(strategy.started).isEqualTo(1);
            assertThat(strategy.results)
                    .singleElement()
                    .satisfies(
                            result -> {
                                assertThat(result.isSuccess()).isFalse();
                                assertThat(result.getError()).contains(failure);
                            });
            assertThat(strategy.statuses).containsExactly(OptionalInt.empty());
            assertThat(strategy.closed).hasValue(1);
            assertThat(events).containsExactly("start", "dns", "failed");
        } finally {
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    void dnsFailureAndFeignRetryFinishSeparateCalls() throws Exception {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        UnknownHostException failure = new UnknownHostException("first DNS lookup");
        AtomicInteger lookups = new AtomicInteger();
        List<String> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/ping",
                exchange -> {
                    received.add(exchange.getRequestHeaders().getFirst("traceparent"));
                    exchange.sendResponseHeaders(204, -1);
                    exchange.close();
                });
        server.start();
        okhttp3.OkHttpClient http =
                safeClientBuilder()
                        .dns(
                                hostname -> {
                                    if (lookups.incrementAndGet() == 1) {
                                        throw failure;
                                    }
                                    return List.of(InetAddress.getLoopbackAddress());
                                })
                        .build();
        try {
            RpcFeignTracingTest.Echo client =
                    echo(http, strategy, "http://dns-retry.test:" + server.getAddress().getPort());

            client.ping();

            assertThat(received).containsExactly("attempt-2");
            assertThat(lookups).hasValue(2);
            assertThat(strategy.started).isEqualTo(2);
            assertThat(strategy.results).hasSize(2);
            assertThat(strategy.results.get(0).getError()).contains(failure);
            assertThat(strategy.results.get(1).isSuccess()).isTrue();
            assertThat(strategy.statuses).containsExactly(OptionalInt.empty(), OptionalInt.of(204));
            assertThat(strategy.closed).hasValue(2);
        } finally {
            server.stop(0);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    void applicationFallbackPreservesResponseAndRecordsConnectionFailure() throws IOException {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        UnknownHostException failure = new UnknownHostException("fallback DNS failure");
        okhttp3.OkHttpClient http =
                safeClientBuilder()
                        .dns(
                                hostname -> {
                                    throw failure;
                                })
                        .addInterceptor(
                                chain -> {
                                    try {
                                        return chain.proceed(chain.request());
                                    } catch (UnknownHostException error) {
                                        assertThat(error).isSameAs(failure);
                                        assertThat(strategy.closed).hasValue(1);
                                        return new okhttp3.Response.Builder()
                                                .request(chain.request())
                                                .protocol(okhttp3.Protocol.HTTP_1_1)
                                                .code(204)
                                                .message("application fallback")
                                                .build();
                                    }
                                })
                        .build();

        try (feign.Response response =
                tracedClient(http, strategy)
                        .execute(request("http://fallback.test/ping"), options())) {
            assertThat(response.status()).isEqualTo(204);
            assertThat(strategy.results)
                    .singleElement()
                    .satisfies(
                            result -> {
                                assertThat(result.isSuccess()).isFalse();
                                assertThat(result.getError()).contains(failure);
                            });
            assertThat(strategy.statuses).containsExactly(OptionalInt.empty());
            assertThat(strategy.started).isEqualTo(1);
        } finally {
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    void refusedTcpConnectionFinishesOneFailedCall() throws IOException {
        int port;
        try (ServerSocket reserved = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = reserved.getLocalPort();
        }

        assertConnectionFailure("http://127.0.0.1:" + port, IOException.class);
    }

    @Test
    void failedTlsHandshakeFinishesOneFailedCall() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread peer =
                    new Thread(
                            () -> {
                                try (Socket socket = server.accept()) {
                                    socket.getOutputStream()
                                            .write(
                                                    "HTTP/1.1 400 Bad Request\r\n\r\n"
                                                            .getBytes(StandardCharsets.US_ASCII));
                                } catch (IOException error) {
                                    throw new IllegalStateException(error);
                                }
                            });
            peer.start();
            try {
                assertConnectionFailure(
                        "https://127.0.0.1:" + server.getLocalPort(), SSLException.class);
            } finally {
                peer.join(TimeUnit.SECONDS.toMillis(3));
            }
            assertThat(peer.isAlive()).isFalse();
        }
    }

    private static void assertConnectionFailure(String url, Class<? extends IOException> type) {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        okhttp3.OkHttpClient http = safeClientBuilder().build();
        feign.Client client = tracedClient(http, strategy);
        Request request = request(url + "/ping");
        try {
            assertThatThrownBy(() -> client.execute(request, options())).isInstanceOf(type);
            assertThat(strategy.started).isEqualTo(1);
            assertThat(strategy.results)
                    .singleElement()
                    .satisfies(
                            result -> {
                                assertThat(result.isSuccess()).isFalse();
                                assertThat(result.getError()).get().isInstanceOf(type);
                            });
            assertThat(strategy.statuses).containsExactly(OptionalInt.empty());
            assertThat(strategy.closed).hasValue(1);
        } finally {
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void realNetworkRetryHasSeparateParentsAndTerminalResults(boolean legacyWrapper)
            throws Exception {
        runNetworkScenario(false, legacyWrapper);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void native503ReplayIsObservedEvenWhenConnectionRetryIsDisabled(boolean legacyWrapper)
            throws Exception {
        runNetworkScenario(true, legacyWrapper);
    }

    private static void runNetworkScenario(boolean statusReplay, boolean legacyWrapper)
            throws Exception {
        RpcFeignTracingTest.RecordingStrategy strategy =
                new RpcFeignTracingTest.RecordingStrategy();
        List<String> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(
                "/ping",
                exchange -> {
                    received.add(exchange.getRequestHeaders().getFirst("traceparent"));
                    if (received.size() == 1) {
                        if (statusReplay) {
                            exchange.getResponseHeaders().set("Retry-After", "0");
                            exchange.sendResponseHeaders(503, -1);
                        }
                        exchange.close();
                        return;
                    }
                    exchange.sendResponseHeaders(204, -1);
                    exchange.close();
                });
        server.start();
        okhttp3.OkHttpClient http = safeClientBuilder().build();
        try {
            feign.Client transport = new feign.okhttp.OkHttpClient(http);
            if (legacyWrapper) {
                transport =
                        new RpcFeignClient(
                                transport,
                                new RpcHookChain(List.of()),
                                new NoopRpcTracerBridge(),
                                new FeignProperties());
            }
            RpcFeignTracingTest.Echo client =
                    Feign.builder()
                            .client(
                                    new RpcFeignCapability(
                                                    new RpcHookChain(List.of()),
                                                    new NoopRpcTracerBridge(),
                                                    new FeignProperties(),
                                                    strategy)
                                            .enrich(transport))
                            .options(options())
                            .retryer(new Retryer.Default(1, 1, 2))
                            .target(
                                    RpcFeignTracingTest.Echo.class,
                                    "http://127.0.0.1:" + server.getAddress().getPort());

            client.ping();

            assertThat(received).containsExactly("attempt-1", "attempt-2");
            assertThat(strategy.results).hasSize(2);
            assertThat(strategy.closed).hasValue(2);
            assertThat(strategy.results.get(0).isSuccess()).isEqualTo(statusReplay);
            assertThat(strategy.results.get(1).isSuccess()).isTrue();
            assertThat(strategy.statuses.get(1).orElseThrow()).isEqualTo(204);
            if (statusReplay) {
                assertThat(strategy.statuses.get(0).orElseThrow()).isEqualTo(503);
            }
        } finally {
            server.stop(0);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    private static okhttp3.OkHttpClient.Builder safeClientBuilder() {
        return new okhttp3.OkHttpClient.Builder()
                .retryOnConnectionFailure(false)
                .followRedirects(false)
                .followSslRedirects(false);
    }

    private static Request.Options options() {
        return new Request.Options(2, TimeUnit.SECONDS, 2, TimeUnit.SECONDS, false);
    }

    private static Request request(String url) {
        return Request.create(
                Request.HttpMethod.GET, url, Map.of(), null, StandardCharsets.UTF_8, null);
    }

    private static feign.Client tracedClient(
            okhttp3.OkHttpClient http, RpcFeignTracingTest.RecordingStrategy strategy) {
        return new RpcFeignCapability(
                        new RpcHookChain(List.of()),
                        new NoopRpcTracerBridge(),
                        new FeignProperties(),
                        strategy)
                .enrich((feign.Client) new feign.okhttp.OkHttpClient(http));
    }

    private static RpcFeignTracingTest.Echo echo(
            okhttp3.OkHttpClient http, RpcFeignTracingTest.RecordingStrategy strategy, String url) {
        return Feign.builder()
                .client(tracedClient(http, strategy))
                .options(options())
                .retryer(new Retryer.Default(1, 1, 2))
                .target(RpcFeignTracingTest.Echo.class, url);
    }

    @Test
    void doesNotSilentlyRewriteUnsafeOkHttpConfiguration() {
        assertThatThrownBy(
                        () ->
                                new RpcFeignCapability(
                                                new RpcHookChain(List.of()),
                                                new NoopRpcTracerBridge(),
                                                new FeignProperties(),
                                                new RpcFeignTracingTest.RecordingStrategy())
                                        .enrich(
                                                (feign.Client)
                                                        new feign.okhttp.OkHttpClient(
                                                                new okhttp3.OkHttpClient())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("retryOnConnectionFailure=false");
    }
}
