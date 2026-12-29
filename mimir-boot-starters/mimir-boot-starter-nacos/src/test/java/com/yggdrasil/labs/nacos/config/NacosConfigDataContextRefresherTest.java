package com.yggdrasil.labs.nacos.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.cloud.autoconfigure.RefreshAutoConfiguration.RefreshProperties;
import org.springframework.cloud.context.config.ContextRefreshedWithApplicationEvent;
import org.springframework.cloud.context.environment.EnvironmentChangeEvent;
import org.springframework.cloud.context.scope.refresh.RefreshScope;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import com.yggdrasil.labs.nacos.configdata.ManagedNacosPropertySource;
import com.yggdrasil.labs.nacos.configdata.NacosConfigDataResourceKey;

class NacosConfigDataContextRefresherTest {

    private final NacosConfigDataResourceKey key =
            new NacosConfigDataResourceKey("localhost:8848", "test", "group", "app.yaml");

    @Test
    void shouldRemoveDisappearedDocumentsOnlyForSuccessfullyReloadedResource() {
        StandardEnvironment live = new StandardEnvironment();
        StandardEnvironment reloaded = new StandardEnvironment();
        ManagedNacosPropertySource oldDocument = owned(key, "document-1");
        ManagedNacosPropertySource nextDocument = owned(key, "document-0");
        ManagedNacosPropertySource unrelated =
                owned(
                        new NacosConfigDataResourceKey(
                                "localhost:8848", "another-namespace", "group", "app.yaml"),
                        "another-resource");
        live.getPropertySources().addFirst(oldDocument);
        live.getPropertySources().addFirst(nextDocument);
        live.getPropertySources().addLast(unrelated);
        reloaded.getPropertySources().addFirst(nextDocument);

        NacosConfigDataContextRefresher.reconcileNacosSources(
                live, reloaded, Map.of("document-1", oldDocument, "another-resource", unrelated));

        assertNull(live.getPropertySources().get("document-1"));
        assertSame(nextDocument, live.getPropertySources().get("document-0"));
        assertSame(unrelated, live.getPropertySources().get("another-resource"));
    }

    @Test
    void shouldRetainExistingSourceWhenReloadHasNoSuccessfulMarker() {
        StandardEnvironment live = new StandardEnvironment();
        ManagedNacosPropertySource previous = owned(key, "previous");
        live.getPropertySources().addFirst(previous);

        NacosConfigDataContextRefresher.reconcileNacosSources(
                live, new StandardEnvironment(), Map.of("previous", previous));

        assertSame(previous, live.getPropertySources().get("previous"));
    }

    @Test
    void shouldNotTreatRetainedOldDocumentAsSuccessfulReload() {
        StandardEnvironment live = new StandardEnvironment();
        StandardEnvironment reloaded = new StandardEnvironment();
        ManagedNacosPropertySource retained = owned(key, "document-0");
        ManagedNacosPropertySource other = owned(key, "document-1");
        live.getPropertySources().addFirst(retained);
        live.getPropertySources().addLast(other);
        reloaded.getPropertySources().addFirst(retained);

        NacosConfigDataContextRefresher.reconcileNacosSources(
                live, reloaded, Map.of("document-0", retained, "document-1", other));

        assertSame(other, live.getPropertySources().get("document-1"));
    }

    @Test
    void shouldPreserveApplicationSourceWithNameOfOldDocument() {
        StandardEnvironment live = new StandardEnvironment();
        StandardEnvironment reloaded = new StandardEnvironment();
        MapPropertySource application =
                new MapPropertySource("document-1", Map.of("app.custom", "retained"));
        ManagedNacosPropertySource empty = owned(key, "empty-resource");
        live.getPropertySources().addFirst(application);
        live.getPropertySources().addFirst(empty);
        reloaded.getPropertySources().addFirst(empty);

        NacosConfigDataContextRefresher.reconcileNacosSources(
                live, reloaded, Map.of("document-1", application));

        assertSame(application, live.getPropertySources().get("document-1"));
        assertSame(empty, live.getPropertySources().get("empty-resource"));
    }

    @Test
    void directUpdateEnvironmentOutsideRefreshEnvironmentDoesNotLeakSyncState() {
        try (AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext()) {
            context.refresh();
            NacosConfigDataContextRefresher refresher =
                    new NacosConfigDataContextRefresher(
                            context, new RefreshScope(), new RefreshProperties());
            bindApplication(refresher, context);
            refresher.updateEnvironment();
            assertFalse(
                    NacosConfigDataContextRefresher.consumeRecentlySynced(
                            context.getEnvironment()));
        }
    }

    @Test
    void refreshEnvironmentDeduplicatesEventOnceAndCleansThreadLocalOnFailure() {
        try (AnnotationConfigApplicationContext context =
                new AnnotationConfigApplicationContext()) {
            context.refresh();
            AtomicInteger decryptCalls = new AtomicInteger();
            NacosEncryptAutoConfiguration autoConfig =
                    new NacosEncryptAutoConfiguration(new NacosEncryptProperties()) {
                        @Override
                        void processDecrypt(ConfigurableEnvironment environment) {
                            decryptCalls.incrementAndGet();
                        }
                    };
            autoConfig.setApplicationContext(context);
            context.getEnvironment()
                    .getPropertySources()
                    .addFirst(
                            new MapPropertySource(
                                    "encrypt-props",
                                    Map.of("mimir.boot.nacos.encrypt.enabled", "true")));

            NacosConfigDataContextRefresher refresher =
                    new NacosConfigDataContextRefresher(
                            context, new RefreshScope(), new RefreshProperties()) {
                        @Override
                        protected void updateEnvironment() {
                            super.updateEnvironment();
                            autoConfig.onEnvironmentChange(
                                    new EnvironmentChangeEvent(context, java.util.Set.of("k")));
                            autoConfig.onEnvironmentChange(
                                    new EnvironmentChangeEvent(context, java.util.Set.of("k")));
                        }
                    };
            bindApplication(refresher, context);
            refresher.refreshEnvironment();
            // 首次事件命中栈帧去重跳过，第二次独立事件正常触发解密；刷新结束后 ThreadLocal 已清理。
            assertEquals(1, decryptCalls.get());
            assertFalse(
                    NacosConfigDataContextRefresher.consumeRecentlySynced(
                            context.getEnvironment()));

            NacosConfigDataContextRefresher failingRefresher =
                    new NacosConfigDataContextRefresher(
                            context, new RefreshScope(), new RefreshProperties()) {
                        @Override
                        protected void updateEnvironment() {
                            super.updateEnvironment();
                            assertTrue(
                                    NacosConfigDataContextRefresher.consumeRecentlySynced(
                                            context.getEnvironment()));
                            throw new IllegalStateException("refresh failed");
                        }
                    };
            bindApplication(failingRefresher, context);
            assertThrows(IllegalStateException.class, failingRefresher::refreshEnvironment);
            assertFalse(
                    NacosConfigDataContextRefresher.consumeRecentlySynced(
                            context.getEnvironment()));
        }
    }

    private static void bindApplication(
            NacosConfigDataContextRefresher refresher, AnnotationConfigApplicationContext context) {
        if (!context.getEnvironment().getPropertySources().contains("defaultProperties")) {
            context.getEnvironment()
                    .getPropertySources()
                    .addLast(
                            new MapPropertySource(
                                    "defaultProperties",
                                    Map.of("spring.cloud.nacos.config.enabled", "false")));
        }
        SpringApplication application = new SpringApplication(Object.class);
        application.setDefaultProperties(Map.of("spring.cloud.nacos.config.enabled", "false"));
        refresher.onApplicationEvent(
                new ContextRefreshedWithApplicationEvent(application, new String[0], context));
    }

    private ManagedNacosPropertySource owned(NacosConfigDataResourceKey resource, String name) {
        return new ManagedNacosPropertySource(resource, new MapPropertySource(name, Map.of()));
    }
}
