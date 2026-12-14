package com.yggdrasil.labs.rpc.dubbo.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;

import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.yggdrasil.labs.rpc.core.config.RpcCoreAutoConfiguration;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

class DubboAutoConfigurationTest {

    private DubboAutoConfiguration configuration;
    private DubboProperties properties;
    private RpcHookChain hookChain;
    private RpcTracerBridge tracerBridge;

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    RpcCoreAutoConfiguration.class, DubboAutoConfiguration.class));

    @BeforeEach
    void setUp() {
        configuration = new DubboAutoConfiguration();
        properties = new DubboProperties();
        hookChain = mock(RpcHookChain.class);
        tracerBridge = mock(RpcTracerBridge.class);
    }

    @AfterEach
    void tearDown() {
        RpcDubboSupportHolder.set(null, null, null);
    }

    @Test
    void shouldCreateRpcDubboSupportHolder() {
        RpcDubboSupportHolder holder =
                configuration.rpcDubboSupportHolder(properties, hookChain, tracerBridge);

        assertNotNull(holder);
        assertSame(RpcDubboSupportHolder.getInstance(), holder);
        assertSame(hookChain, holder.getHookChain());
        assertSame(tracerBridge, holder.getTracerBridge());
        assertSame(properties, holder.getProperties());
    }

    @Test
    void shouldSetPropertiesCorrectly() {
        properties.setEnabled(false);
        properties.setContextPropagationEnabled(false);

        RpcDubboSupportHolder holder =
                configuration.rpcDubboSupportHolder(properties, hookChain, tracerBridge);

        assertNotNull(holder);
        assertFalse(holder.getProperties().isEnabled());
        assertFalse(holder.getProperties().isContextPropagationEnabled());
    }

    @Test
    void crossThreadDestroyOnlyClearsSnapshotOwnedByThatConfiguration() throws Exception {
        configuration.rpcDubboSupportHolder(properties, hookChain, tracerBridge);
        RpcDubboSupportHolder.Snapshot first = RpcDubboSupportHolder.current();
        new DubboAutoConfiguration().destroy();
        assertThat(RpcDubboSupportHolder.current()).isSameAs(first);

        DubboAutoConfiguration second = new DubboAutoConfiguration();
        var worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(
                            () ->
                                    second.rpcDubboSupportHolder(
                                            new DubboProperties(), hookChain, tracerBridge))
                    .get(5, TimeUnit.SECONDS);
            RpcDubboSupportHolder.Snapshot latest = RpcDubboSupportHolder.current();
            assertThat(latest).isNotSameAs(first);
            worker.submit(configuration::destroy).get(5, TimeUnit.SECONDS);
            assertThat(RpcDubboSupportHolder.current()).isSameAs(latest);
            second.destroy();
            assertThat(RpcDubboSupportHolder.current().properties()).isNull();
            configuration.destroy();
            assertThat(RpcDubboSupportHolder.current().properties()).isNull();
        } finally {
            worker.shutdownNow();
            second.destroy();
        }
    }

    @Test
    void honorsAdapterSwitch() {
        runner.withPropertyValues("mimir.boot.dubbo.enabled=false")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).doesNotHaveBean(RpcDubboSupportHolder.class);
                        });
    }

    @Test
    void skipsDefaultAdapterWhenCoreDisabled() {
        runner.withPropertyValues("mimir.boot.rpc.core.enabled=false")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).doesNotHaveBean(RpcDubboSupportHolder.class);
                        });
    }

    @Test
    void skipsExplicitAdapterWhenCoreDisabled() {
        runner.withPropertyValues(
                        "mimir.boot.rpc.core.enabled=false", "mimir.boot.dubbo.enabled=true")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            assertThat(context).doesNotHaveBean(RpcDubboSupportHolder.class);
                        });
    }

    @Test
    void registersDefaultAdapter() {
        runner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(RpcDubboSupportHolder.class);
                });
    }

    @Test
    void bindsContextPropagationSwitchWithoutDisablingAdapter() {
        runner.withPropertyValues("mimir.boot.dubbo.context-propagation-enabled=false")
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            DubboProperties bound = context.getBean(DubboProperties.class);
                            assertThat(bound.isEnabled()).isTrue();
                            assertThat(bound.isContextPropagationEnabled()).isFalse();
                            assertThat(context.getBean(RpcDubboSupportHolder.class).getProperties())
                                    .isSameAs(bound);
                        });
    }

    @Test
    void runsAfterRpcCoreAutoConfiguration() {
        AutoConfiguration autoConfiguration =
                DubboAutoConfiguration.class.getAnnotation(AutoConfiguration.class);

        assertThat(autoConfiguration).isNotNull();
        assertThat(autoConfiguration.after()).containsExactly(RpcCoreAutoConfiguration.class);
    }
}
