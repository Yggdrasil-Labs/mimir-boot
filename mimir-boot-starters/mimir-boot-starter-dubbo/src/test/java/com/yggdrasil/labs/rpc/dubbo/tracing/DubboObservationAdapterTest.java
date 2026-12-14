package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicInteger;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.BaseFilter;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;
import org.apache.dubbo.rpc.cluster.filter.support.ConsumerContextFilter;
import org.apache.dubbo.rpc.filter.ContextFilter;
import org.apache.dubbo.rpc.filter.GenericFilter;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.dubbo.filter.RpcDubboClusterFilter;
import com.yggdrasil.labs.rpc.dubbo.filter.RpcDubboFilter;
import com.yggdrasil.labs.rpc.dubbo.filter.RpcDubboProviderTracingFilter;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;
import com.yggdrasil.labs.tracing.tracing.TraceObservationHandler;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;

class DubboObservationAdapterTest {
    @Test
    void observationWrappersPreserveOrdinaryExtensionTypes() {
        ApplicationModel application = FrameworkModel.defaultModel().newApplication();
        try {
            var filters = application.getDefaultModule().getExtensionLoader(Filter.class);
            assertThat(filters.getExtension("context")).isExactlyInstanceOf(ContextFilter.class);
            assertThat(filters.getExtension("generic")).isExactlyInstanceOf(GenericFilter.class);
            assertThat(filters.getExtension("rpcDubboFilter"))
                    .isExactlyInstanceOf(RpcDubboFilter.class);
            assertThat(filters.getExtension("observationreceiver"))
                    .isInstanceOf(DubboObservationFilter.class);
            assertThat(
                            filters.getActivateExtension(
                                    URL.valueOf("dubbo://localhost:20880/test?side=provider"),
                                    "service.filter",
                                    CommonConstants.PROVIDER))
                    .extracting(Object::getClass)
                    .containsSubsequence(
                            ContextFilter.class,
                            RpcDubboProviderTracingFilter.class,
                            GenericFilter.class,
                            RpcDubboFilter.class);
            var clusters = application.getDefaultModule().getExtensionLoader(ClusterFilter.class);
            assertThat(clusters.getExtension("consumercontext"))
                    .isExactlyInstanceOf(ConsumerContextFilter.class);
            assertThat(clusters.getExtension("rpcDubboTracing"))
                    .isExactlyInstanceOf(RpcDubboClusterFilter.class);
            assertThat(clusters.getExtension("observationsender"))
                    .isInstanceOf(DubboObservationClusterFilter.class);
        } finally {
            application.destroy();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disabledTracingPreservesNativeResponseAndErrorCallbacks(boolean failed) {
        RpcDubboSupportHolder.set(null, null, null);
        ApplicationModel application = FrameworkModel.defaultModel().newApplication();
        var exporter = InMemorySpanExporter.create();
        try (var provider =
                SdkTracerProvider.builder()
                        .addSpanProcessor(SimpleSpanProcessor.create(exporter))
                        .build()) {
            AtomicInteger started = new AtomicInteger();
            AtomicInteger stopped = new AtomicInteger();
            ObservationRegistry registry = ObservationRegistry.create();
            registry.observationConfig()
                    .observationHandler(new TraceObservationHandler(provider.get("test")));
            registry.observationConfig()
                    .observationHandler(
                            new ObservationHandler<Observation.Context>() {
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
                            });
            application.getBeanFactory().registerBean(registry);
            BaseFilter receiver =
                    application
                            .getDefaultModule()
                            .getExtensionLoader(Filter.class)
                            .getExtension("observationreceiver");
            BaseFilter sender =
                    application
                            .getDefaultModule()
                            .getExtensionLoader(ClusterFilter.class)
                            .getExtension("observationsender");
            Invoker<?> invoker = mock(Invoker.class);
            when(invoker.getUrl()).thenReturn(URL.valueOf("dubbo://localhost:20880/test"));
            when(invoker.getInterface()).thenAnswer(ignored -> Runnable.class);
            RpcInvocation invocation = new RpcInvocation();
            invocation.setMethodName("run");
            invocation.setTargetServiceUniqueName(Runnable.class.getName());
            AppResponse response = new AppResponse("ok");
            when(invoker.invoke(invocation)).thenReturn(response);
            for (BaseFilter filter : new BaseFilter[] {receiver, sender}) {
                assertThat(filter.invoke(invoker, invocation)).isSameAs(response);
                BaseFilter.Listener listener = (BaseFilter.Listener) filter;
                if (failed) {
                    listener.onError(new IllegalStateException("业务调用失败"), invoker, invocation);
                } else {
                    listener.onResponse(response, invoker, invocation);
                }
            }
            assertThat(started).hasValue(2);
            assertThat(stopped).hasValue(2);
            assertThat(exporter.getFinishedSpanItems()).isEmpty();
        } finally {
            application.destroy();
        }
    }

    @Test
    @SuppressWarnings("deprecation")
    void observationFilterForwardsAndCleansUpListenableFilterCallbacks() {
        AtomicInteger responses = new AtomicInteger();
        AtomicInteger errors = new AtomicInteger();
        org.apache.dubbo.rpc.ListenableFilter customListenable =
                new org.apache.dubbo.rpc.ListenableFilter() {
                    @Override
                    public org.apache.dubbo.rpc.Result invoke(
                            Invoker<?> invoker, org.apache.dubbo.rpc.Invocation invocation) {
                        addListener(
                                invocation,
                                new BaseFilter.Listener() {
                                    @Override
                                    public void onResponse(
                                            org.apache.dubbo.rpc.Result result,
                                            Invoker<?> inv,
                                            org.apache.dubbo.rpc.Invocation invc) {
                                        responses.incrementAndGet();
                                    }

                                    @Override
                                    public void onError(
                                            Throwable t,
                                            Invoker<?> inv,
                                            org.apache.dubbo.rpc.Invocation invc) {
                                        errors.incrementAndGet();
                                    }
                                });
                        return invoker.invoke(invocation);
                    }
                };
        DubboObservationFilter wrapper = new DubboObservationFilter(customListenable);
        Invoker<?> invoker = mock(Invoker.class);
        RpcInvocation okInvocation = new RpcInvocation();
        AppResponse response = new AppResponse("ok");
        when(invoker.invoke(okInvocation)).thenReturn(response);

        assertThat(wrapper.invoke(invoker, okInvocation)).isSameAs(response);
        assertThat(customListenable.listener(okInvocation)).isNotNull();
        wrapper.onResponse(response, invoker, okInvocation);
        assertThat(responses).hasValue(1);
        assertThat(customListenable.listener(okInvocation)).isNull();

        RpcInvocation errInvocation = new RpcInvocation();
        when(invoker.invoke(errInvocation)).thenReturn(response);
        wrapper.invoke(invoker, errInvocation);
        wrapper.onError(new IllegalStateException("boom"), invoker, errInvocation);
        assertThat(errors).hasValue(1);
        assertThat(customListenable.listener(errInvocation)).isNull();
    }
}
