package com.yggdrasil.labs.rpc.dubbo.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.apache.dubbo.rpc.model.ApplicationModel;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.yggdrasil.labs.rpc.core.config.RpcCoreAutoConfiguration;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

import io.micrometer.observation.ObservationRegistry;

class DubboTracingRegistryConfigurationTest {
    @Test
    void usesSameRegistryAndRejectsAnotherOwner() {
        ApplicationModel model =
                org.apache.dubbo.rpc.model.FrameworkModel.defaultModel().newApplication();
        try {
            ObservationRegistry spring = ObservationRegistry.create();
            DubboTracingRegistryConfiguration.bind(model, spring);
            DubboTracingRegistryConfiguration.bind(model, spring);
            assertThat(model.getBeanFactory().getBean(ObservationRegistry.class)).isSameAs(spring);
            assertThatThrownBy(
                            () ->
                                    DubboTracingRegistryConfiguration.bind(
                                            model, ObservationRegistry.create()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("ObservationRegistry");
        } finally {
            model.destroy();
        }
    }

    @Test
    void dubboAutoConfigurationClearsSupportSnapshotWhenContextCloses() {
        new ApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                RpcCoreAutoConfiguration.class,
                                DubboAutoConfiguration.class,
                                DubboTracingRegistryConfiguration.class))
                .withPropertyValues("mimir.boot.tracing.enabled=false")
                .run(
                        context -> {
                            assertThat(RpcDubboSupportHolder.current().properties()).isNotNull();
                        });
        assertThat(RpcDubboSupportHolder.current().properties()).isNull();
    }

    @Test
    void tracingRegistryConfigurationRespectsDubboDisabledProperty() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(DubboTracingRegistryConfiguration.class))
                .withPropertyValues(
                        "mimir.boot.tracing.enabled=true", "mimir.boot.dubbo.enabled=false")
                .run(
                        context ->
                                assertThat(context)
                                        .doesNotHaveBean("rpcDubboObservationRegistryBridge"));
    }

    @Test
    void multipleContextsBindTheirOwnApplicationModelsWithoutDefaultModelCrossTalk() {
        ApplicationModel firstModel =
                org.apache.dubbo.rpc.model.FrameworkModel.defaultModel().newApplication();
        ApplicationModel secondModel =
                org.apache.dubbo.rpc.model.FrameworkModel.defaultModel().newApplication();
        ObservationRegistry defaultRegistry = ObservationRegistry.create();
        DubboTracingRegistryConfiguration.bind(ApplicationModel.defaultModel(), defaultRegistry);
        try {
            var baseRunner =
                    new ApplicationContextRunner()
                            .withConfiguration(
                                    AutoConfigurations.of(
                                            RpcCoreAutoConfiguration.class,
                                            DubboAutoConfiguration.class,
                                            DubboTracingRegistryConfiguration.class))
                            .withPropertyValues("mimir.boot.tracing.enabled=true")
                            .withBean(
                                    com.yggdrasil.labs.rpc.core.tracing.RpcTracingStrategy.class,
                                    () ->
                                            org.mockito.Mockito.mock(
                                                    com.yggdrasil.labs.rpc.core.tracing
                                                            .RpcTracingStrategy.class));
            ObservationRegistry firstRegistry = ObservationRegistry.create();
            ObservationRegistry secondRegistry = ObservationRegistry.create();
            baseRunner
                    .withBean(ApplicationModel.class, () -> firstModel)
                    .withBean(ObservationRegistry.class, () -> firstRegistry)
                    .withBean(
                            org.apache.dubbo.config.ServiceConfig.class,
                            org.apache.dubbo.config.ServiceConfig::new)
                    .run(
                            firstCtx -> {
                                assertThat(firstCtx).hasNotFailed();
                                assertThat(
                                                firstModel
                                                        .getBeanFactory()
                                                        .getBean(ObservationRegistry.class))
                                        .isSameAs(firstRegistry);
                                baseRunner
                                        .withBean(ApplicationModel.class, () -> secondModel)
                                        .withBean(ObservationRegistry.class, () -> secondRegistry)
                                        .withBean(
                                                org.apache.dubbo.config.ReferenceConfig.class,
                                                org.apache.dubbo.config.ReferenceConfig::new)
                                        .run(
                                                secondCtx -> {
                                                    assertThat(secondCtx).hasNotFailed();
                                                    assertThat(
                                                                    secondModel
                                                                            .getBeanFactory()
                                                                            .getBean(
                                                                                    ObservationRegistry
                                                                                            .class))
                                                            .isSameAs(secondRegistry);
                                                });
                            });
        } finally {
            secondModel.destroy();
            firstModel.destroy();
            ApplicationModel.reset();
        }
    }
}
