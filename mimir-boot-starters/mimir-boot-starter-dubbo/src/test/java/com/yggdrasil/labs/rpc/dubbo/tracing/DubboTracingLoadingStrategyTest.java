package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.dubbo.common.extension.ExtensionLoader;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.cluster.filter.ClusterFilter;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.apache.dubbo.rpc.model.FrameworkModel;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DubboTracingLoadingStrategyTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void applicationOverridesWinRegardlessOfClasspathOrder(
            boolean applicationFirst, @TempDir Path directory) throws Exception {
        Path applicationResources = directory.resolve("application");
        Path extensions = applicationResources.resolve("META-INF/dubbo");
        Files.createDirectories(extensions);
        Files.writeString(
                extensions.resolve(Filter.class.getName()),
                "observationreceiver="
                        + ApplicationReceiver.class.getName()
                        + System.lineSeparator());
        Files.writeString(
                extensions.resolve(ClusterFilter.class.getName()),
                "observationsender=" + ApplicationSender.class.getName() + System.lineSeparator());
        String classpath =
                System.getProperty(
                        "surefire.test.class.path", System.getProperty("java.class.path"));
        String reordered =
                applicationFirst
                        ? applicationResources + File.pathSeparator + classpath
                        : classpath + File.pathSeparator + applicationResources;
        Path log = directory.resolve("application-override.log");
        Process process =
                new ProcessBuilder(
                                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                                "-cp",
                                reordered,
                                ApplicationOverrideProbe.class.getName())
                        .redirectErrorStream(true)
                        .redirectOutput(log.toFile())
                        .start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).withFailMessage(Files.readString(log)).isZero();
        } finally {
            process.destroyForcibly();
        }
    }

    /** 独立进程使用真实类路径与 ServiceLoader，不复用父进程的扩展缓存。 */
    public static final class ApplicationOverrideProbe {
        private ApplicationOverrideProbe() {
            // 夹具只通过 main 执行，不创建实例。
        }

        public static void main(String[] args) {
            ApplicationModel application = FrameworkModel.defaultModel().newApplication();
            try {
                var module = application.getDefaultModule();
                verifyApplicationExtension(
                        module.getExtensionLoader(Filter.class),
                        "observationreceiver",
                        ApplicationReceiver.class);
                verifyApplicationExtension(
                        module.getExtensionLoader(ClusterFilter.class),
                        "observationsender",
                        ApplicationSender.class);
            } finally {
                application.destroy();
            }
        }

        private static <T> void verifyApplicationExtension(
                ExtensionLoader<T> loader, String name, Class<? extends T> expected) {
            Object actual = loader.getExtension(name, false);
            if (actual.getClass() != expected) {
                throw new AssertionError(
                        "应用 SPI 被覆盖：" + name + "，实际类型=" + actual.getClass().getName());
            }
        }
    }

    /** 应用自行持有 receiver 扩展，不依赖 Mimir 的默认实现。 */
    public static final class ApplicationReceiver implements Filter {
        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            return new AppResponse("application-receiver");
        }
    }

    /** 应用自行持有 sender 扩展，不依赖 Mimir 的默认实现。 */
    public static final class ApplicationSender implements ClusterFilter {
        @Override
        public Result invoke(Invoker<?> invoker, Invocation invocation) {
            return new AppResponse("application-sender");
        }
    }
}
