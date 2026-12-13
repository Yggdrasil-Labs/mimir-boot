package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Client;
import feign.Request;
import feign.Response;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

class RpcFeignOptionalDependenciesTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void customTransportAndMetricsWorkInIsolatedLoaderWithOptionalTypesPresentOrAbsent(
            boolean optionalTypesAbsent) throws Exception {
        String[] classpath = System.getProperty("java.class.path").split(File.pathSeparator);
        AtomicInteger lookups = new AtomicInteger();
        URL[] urls = new URL[classpath.length];
        for (int index = 0; index < classpath.length; index++) {
            urls[index] = new File(classpath[index]).toURI().toURL();
        }
        try (URLClassLoader loader =
                new URLClassLoader(urls, ClassLoader.getPlatformClassLoader()) {
                    @Override
                    protected Class<?> loadClass(String name, boolean resolve)
                            throws ClassNotFoundException {
                        if ("feign.okhttp.OkHttpClient".equals(name)) {
                            lookups.incrementAndGet();
                        }
                        if (optionalTypesAbsent
                                && (name.startsWith("feign.okhttp.")
                                        || name.startsWith("okhttp3.")
                                        || name.startsWith("io.micrometer.tracing.")
                                        || name.startsWith("com.yggdrasil.labs.tracing."))) {
                            throw new ClassNotFoundException(name);
                        }
                        return super.loadClass(name, resolve);
                    }
                }) {
            Class<?> probe = Class.forName(IsolatedProbe.class.getName(), true, loader);
            assertThat(probe.getClassLoader()).isSameAs(loader);
            probe.getMethod("verify").invoke(null);
            if (optionalTypesAbsent) {
                assertThat(lookups).hasValue(1);
            }
        }
    }

    public static final class IsolatedProbe {

        /** 在独立类加载器中执行真实路径，避免父加载器中的可选依赖掩盖缺失场景。 */
        public static void verify() throws Exception {
            RpcFeignTracingTest.RecordingStrategy strategy =
                    new RpcFeignTracingTest.RecordingStrategy();
            RpcFeignCapability capability =
                    new RpcFeignCapability(
                            new RpcHookChain(List.of()),
                            context -> Map.of(),
                            new FeignProperties(),
                            strategy);
            Client transport =
                    (request, options) ->
                            Response.builder()
                                    .request(request)
                                    .status(204)
                                    .headers(Map.of())
                                    .build();
            Client client = capability.enrich(transport);
            Response response =
                    client.execute(
                            Request.create(
                                    Request.HttpMethod.GET,
                                    "http://example.test",
                                    Map.of(),
                                    null,
                                    null,
                                    null),
                            new Request.Options());
            assertThat(response.status()).isEqualTo(204);
            assertThat(strategy.started).isEqualTo(1);

            AtomicInteger stops = new AtomicInteger();
            ObservationRegistry original = ObservationRegistry.create();
            original.observationConfig()
                    .observationHandler(
                            new ObservationHandler<Observation.Context>() {
                                @Override
                                public boolean supportsContext(Observation.Context context) {
                                    return true;
                                }

                                @Override
                                public void onStop(Observation.Context context) {
                                    stops.incrementAndGet();
                                }
                            });
            Observation.start("isolated.feign", new RpcFeignMetricsRegistry(original)).stop();
            assertThat(stops).hasValue(1);
        }
    }
}
