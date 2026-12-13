package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Function;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.common.extension.Wrapper;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.BaseFilter;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.InvokeMode;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.ClusterInvoker;
import org.apache.dubbo.rpc.cluster.Directory;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;
import org.apache.dubbo.rpc.cluster.filter.DefaultFilterChainBuilder;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.apache.dubbo.rpc.model.ModuleModel;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceCall;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

class DubboObservationSpiChainTest {
    @ParameterizedTest
    @CsvSource({
        "true,false,false,false",
        "true,false,false,true",
        "true,false,true,false",
        "true,false,true,true",
        "true,true,false,false",
        "true,true,false,true",
        "true,true,true,false",
        "true,true,true,true",
        "false,false,false,false",
        "false,false,false,true",
        "false,false,true,false",
        "false,false,true,true",
        "false,true,false,false",
        "false,true,false,true",
        "false,true,true,false",
        "false,true,true,true"
    })
    void realChainsKeepOneObservationAndApplicationWrapperCallbacks(
            boolean providerSide,
            boolean multipleModules,
            boolean tracing,
            boolean failed,
            @TempDir Path spiRoot)
            throws Exception {
        verifyChain(providerSide, multipleModules, tracing, failed, false, "explicit", spiRoot);
    }

    @ParameterizedTest
    @CsvSource({
        "true,false,explicit", "true,false,default", "true,false,first",
        "true,true,explicit", "true,true,default", "true,true,first",
        "false,false,explicit", "false,false,default", "false,false,first",
        "false,true,explicit", "false,true,default", "false,true,first"
    })
    void realChainsRecordApplicationWrapperFailure(
            boolean providerSide, boolean multipleModules, String activation, @TempDir Path spiRoot)
            throws Exception {
        verifyChain(providerSide, multipleModules, true, false, true, activation, spiRoot);
    }

    @ParameterizedTest
    @CsvSource({"true,false", "true,true", "false,false", "false,true"})
    void synchronousFailureUsesFinalWrapperException(
            boolean providerSide, boolean multipleModules, @TempDir Path spiRoot) throws Exception {
        verifyChain(providerSide, multipleModules, true, true, true, "first", spiRoot);
    }

    private void verifyChain(
            boolean providerSide,
            boolean multipleModules,
            boolean tracing,
            boolean failed,
            boolean wrapperRejects,
            String activation,
            Path spiRoot)
            throws Exception {
        Path dubboDir = Files.createDirectories(spiRoot.resolve("META-INF/dubbo"));
        Files.writeString(
                dubboDir.resolve("org.apache.dubbo.rpc.Filter"),
                "testObservationReceiverWrapper=" + ApplicationReceiverWrapper.class.getName());
        Files.writeString(
                dubboDir.resolve("org.apache.dubbo.rpc.cluster.filter.ClusterFilter"),
                "testObservationSenderWrapper=" + ApplicationSenderWrapper.class.getName());
        ClassLoader previous = Thread.currentThread().getContextClassLoader();
        try (URLClassLoader isolated =
                new URLClassLoader(new java.net.URL[] {spiRoot.toUri().toURL()}, previous)) {
            Thread.currentThread().setContextClassLoader(isolated);
            FrameworkModel framework = new FrameworkModel();
            framework.addClassLoader(isolated);
            ApplicationModel application = framework.newApplication();
            application.addClassLoader(isolated);
            try {
                application.getDefaultModule().addClassLoader(isolated);
                if (multipleModules) {
                    application.newModule().addClassLoader(isolated);
                }
                NativeObservations nativeObservations = new NativeObservations();
                ObservationRegistry registry = ObservationRegistry.create();
                registry.observationConfig().observationHandler(nativeObservations);
                application.getBeanFactory().registerBean(registry);
                Calls calls = new Calls();
                RpcDubboSupportHolder.set(
                        new RpcHookChain(List.of()),
                        new MdcRpcTracerBridge(),
                        new DubboProperties(),
                        tracing ? calls : null);
                for (ModuleModel module : application.getPubModuleModels()) {
                    module.getExtensionLoader(Filter.class)
                            .addExtension("testEarlyReply", EarlyReply.class);
                    module.getExtensionLoader(ClusterFilter.class)
                            .addExtension("testEarlyReply", EarlyReply.class);
                }
                String key = providerSide ? "service.filter" : "reference.filter";
                String explicit =
                        providerSide
                                ? "-default,context,observationreceiver,rpcDubboProviderTracing,testEarlyReply"
                                : "-default,consumercontext,observationsender,rpcDubboTracing,testEarlyReply";
                String selected =
                        switch (activation) {
                            case "default" -> "default,testEarlyReply";
                            case "first" ->
                                    (providerSide ? "observationreceiver" : "observationsender")
                                            + ",default,testEarlyReply";
                            default -> explicit;
                        };
                URL url =
                        URL.valueOf("dubbo://localhost:20880/java.lang.Runnable")
                                .setScopeModel(application)
                                .addParameter("side", providerSide ? "provider" : "consumer")
                                .addParameter(key, selected);
                ClusterInvoker<Runnable> terminal = terminal(url);
                DefaultFilterChainBuilder builder = new DefaultFilterChainBuilder();
                Invoker<Runnable> chain =
                        providerSide
                                ? builder.buildInvokerChain(terminal, key, "provider")
                                : builder.buildClusterInvokerChain(terminal, key, "consumer");
                RpcInvocation invocation = new RpcInvocation();
                invocation.setMethodName("run");
                invocation.setTargetServiceUniqueName(Runnable.class.getName());
                invocation.setInvokeMode(InvokeMode.SYNC);
                Reply reply = new Reply();
                if (wrapperRejects) {
                    reply.wrapperFailure = new IllegalStateException("业务观察回调拒绝结果");
                }
                invocation.put(Reply.class, reply);
                if (failed && wrapperRejects) {
                    reply.throwSynchronously = true;
                    assertThatThrownBy(() -> chain.invoke(invocation))
                            .isSameAs(reply.wrapperFailure);
                    assertThat(reply.errors).hasValue(1);
                    assertThat(calls.completed)
                            .singleElement()
                            .satisfies(
                                    call ->
                                            assertThat(call.getError())
                                                    .containsSame(reply.wrapperFailure));
                    return;
                }
                Result result = chain.invoke(invocation);

                assertThat(reply.invoked).hasValue(1);
                assertThat(nativeObservations.started).hasValue(tracing ? 0 : 1);
                assertThat(nativeObservations.stopped).hasValue(0);
                assertThat(calls.started).hasValue(tracing ? 1 : 0);
                assertThat(calls.completed).isEmpty();
                if (failed) {
                    IllegalStateException failure = new IllegalStateException("业务缓存读取失败");
                    reply.future.completeExceptionally(failure);
                    assertThatThrownBy(result::get).hasRootCause(failure);
                    assertThat(reply.errors).hasValue(1);
                    assertThat(reply.responses).hasValue(0);
                } else {
                    reply.future.complete(new AppResponse("cached"));
                    assertThat(result.get().getValue()).isEqualTo("cached");
                    assertThat(result.get().getException()).isSameAs(reply.wrapperFailure);
                    assertThat(reply.responses).hasValue(1);
                    assertThat(reply.errors).hasValue(0);
                }
                assertThat(nativeObservations.stopped).hasValue(tracing ? 0 : 1);
                assertThat(calls.completed).hasSize(tracing ? 1 : 0);
                if (tracing) {
                    assertThat(calls.completed.get(0).isSuccess())
                            .isEqualTo(!failed && !wrapperRejects);
                    if (wrapperRejects) {
                        assertThat(calls.completed.get(0).getError())
                                .containsSame(reply.wrapperFailure);
                    }
                }
            } finally {
                RpcDubboSupportHolder.set(null, null, null);
                application.destroy();
                framework.destroy();
            }
        } finally {
            Thread.currentThread().setContextClassLoader(previous);
        }
    }

    private ClusterInvoker<Runnable> terminal(URL url) {
        return new ClusterInvoker<>() {
            @Override
            public Class<Runnable> getInterface() {
                return Runnable.class;
            }

            @Override
            public URL getUrl() {
                return url;
            }

            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public void destroy() {
                // 业务终端夹具不持有外部资源。
            }

            @Override
            public Result invoke(Invocation invocation) {
                throw new AssertionError("业务缓存命中后不应继续调用终端");
            }

            @Override
            public URL getRegistryUrl() {
                return url;
            }

            @Override
            public Directory<Runnable> getDirectory() {
                return null;
            }

            @Override
            public boolean isDestroyed() {
                return false;
            }
        };
    }

    static final class NativeObservations implements ObservationHandler<Observation.Context> {
        final AtomicInteger started = new AtomicInteger();
        final AtomicInteger stopped = new AtomicInteger();

        @Override
        public boolean supportsContext(Observation.Context context) {
            return true;
        }

        @Override
        public void onStart(Observation.Context context) {
            started.incrementAndGet();
        }

        @Override
        public void onStop(Observation.Context context) {
            stopped.incrementAndGet();
        }
    }

    static final class Calls implements RpcTracingStrategy {
        final AtomicInteger started = new AtomicInteger();
        final List<RpcCallResult> completed = new ArrayList<>();

        @Override
        public RpcTraceCall startClient(
                RpcCallMetadata metadata, BiConsumer<String, String> writer) {
            return start();
        }

        @Override
        public RpcTraceCall startServer(RpcCallMetadata metadata, Function<String, String> reader) {
            return start();
        }

        private RpcTraceCall start() {
            started.incrementAndGet();
            return new RpcTraceCall() {
                @Override
                public RpcTraceScope openScope() {
                    return RpcTraceScope.noop();
                }

                @Override
                public void finish(RpcCallResult result, OptionalInt status) {
                    completed.add(result);
                }
            };
        }
    }

    static final class Reply {
        RuntimeException wrapperFailure;
        boolean throwSynchronously;
        final CompletableFuture<AppResponse> future = new CompletableFuture<>();
        final AtomicInteger invoked = new AtomicInteger();
        final AtomicInteger responses = new AtomicInteger();
        final AtomicInteger errors = new AtomicInteger();
    }

    /** 业务缓存过滤器在治理前返回尚未完成的业务结果。 */
    @Activate(
            group = {"provider", "consumer"},
            order = -1000)
    public static final class EarlyReply implements Filter, ClusterFilter {
        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            Reply reply = (Reply) invocation.get(Reply.class);
            if (reply.throwSynchronously) {
                throw new IllegalArgumentException("同步调用失败");
            }
            return new AsyncRpcResult(reply.future, invocation);
        }
    }

    abstract static class ApplicationWrapper implements BaseFilter, BaseFilter.Listener {
        private final BaseFilter delegate;

        ApplicationWrapper(BaseFilter delegate) {
            this.delegate = delegate;
        }

        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            if (invocation.get(Reply.class) instanceof Reply reply) {
                reply.invoked.incrementAndGet();
            }
            return delegate.invoke(invoker, invocation);
        }

        @Override
        public void onResponse(Result result, Invoker<?> invoker, Invocation invocation) {
            if (invocation.get(Reply.class) instanceof Reply reply) {
                reply.responses.incrementAndGet();
                if (reply.wrapperFailure != null) {
                    result.setException(reply.wrapperFailure);
                }
            }
            if (delegate instanceof BaseFilter.Listener listener) {
                listener.onResponse(result, invoker, invocation);
            }
        }

        @Override
        public void onError(Throwable error, Invoker<?> invoker, Invocation invocation) {
            if (invocation.get(Reply.class) instanceof Reply reply) {
                reply.errors.incrementAndGet();
                if (reply.throwSynchronously) {
                    throw reply.wrapperFailure;
                }
            }
            if (delegate instanceof BaseFilter.Listener listener) {
                listener.onError(error, invoker, invocation);
            }
        }
    }

    @Wrapper(matches = "observationreceiver", order = 100)
    public static final class ApplicationReceiverWrapper extends ApplicationWrapper
            implements Filter {
        public ApplicationReceiverWrapper(Filter delegate) {
            super(delegate);
        }
    }

    @Wrapper(matches = "observationsender", order = 100)
    public static final class ApplicationSenderWrapper extends ApplicationWrapper
            implements ClusterFilter {
        public ApplicationSenderWrapper(ClusterFilter delegate) {
            super(delegate);
        }
    }
}
