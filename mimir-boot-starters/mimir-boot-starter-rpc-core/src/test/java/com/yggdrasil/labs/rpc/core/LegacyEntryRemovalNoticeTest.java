package com.yggdrasil.labs.rpc.core;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.NoopRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;

/** 旧入口删除预告：注解、默认/严格编译告警、外部 Bridge 覆盖抑制及 README 迁移示例。 */
class LegacyEntryRemovalNoticeTest {

    private static final String REMOVAL_WARNING = "compiler.warn.has.been.deprecated.for.removal";

    @Test
    void legacy_entries_are_marked_for_removal_since_2_2_1() throws Exception {
        List<Method> legacy =
                List.of(
                        RpcTracerBridge.class.getMethod("extract", RpcCallContext.class, Map.class),
                        MdcRpcTracerBridge.class.getMethod(
                                "extract", RpcCallContext.class, Map.class),
                        NoopRpcTracerBridge.class.getMethod(
                                "extract", RpcCallContext.class, Map.class),
                        RpcHookChain.class.getMethod("before", RpcCallContext.class),
                        RpcHookChain.class.getMethod(
                                "after", RpcCallContext.class, RpcCallResult.class),
                        RpcHookChain.class.getMethod(
                                "onError", RpcCallContext.class, RpcCallResult.class),
                        RpcHookChain.class.getMethod("cleanup", RpcCallContext.class));

        for (Method method : legacy) {
            Deprecated deprecated = method.getAnnotation(Deprecated.class);
            assertNotNull(deprecated, method.toString());
            assertEquals("2.2.1", deprecated.since(), method.toString());
            assertTrue(deprecated.forRemoval(), method.toString());
        }
    }

    @Test
    void legacy_caller_compiles_with_removal_warning_and_fails_under_werror() throws Exception {
        String source =
                """
package example;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import java.time.Duration;
import java.util.Map;

final class LegacyCaller {
    void call(RpcHookChain chain, RpcTracerBridge bridge, RpcCallContext context) {
        bridge.extract(context, Map.of());
        chain.before(context);
        chain.after(context, RpcCallResult.success(Duration.ZERO));
        chain.onError(context, RpcCallResult.failure(Duration.ZERO, new RuntimeException()));
        chain.cleanup(context);
    }
}
""";

        Result normal = compile("example.LegacyCaller", source, List.of());
        assertTrue(normal.success(), normal.diagnostics());
        assertEquals(5, normal.removalWarnings(), normal.diagnostics());

        Result strict = compile("example.LegacyCaller", source, List.of("-Werror"));
        assertFalse(strict.success(), "-Werror 下 removal 告警应导致编译失败");
    }

    @Test
    void external_bridge_override_needs_suppression_to_pass_werror() throws Exception {
        String unsuppressed = bridgeSource("UnsuppressedBridge", "");
        Result warned = compile("example.UnsuppressedBridge", unsuppressed, List.of());
        assertTrue(warned.success(), warned.diagnostics());
        assertEquals(1, warned.removalWarnings(), "仅迁移 extractScope 不能消除覆盖 extract 的告警");

        String deprecatedOnly =
                bridgeSource(
                        "DeprecatedOnlyBridge",
                        "    @Deprecated(since = \"2.2.1\", forRemoval = true)\n");
        assertFalse(
                compile("example.DeprecatedOnlyBridge", deprecatedOnly, List.of("-Werror"))
                        .success(),
                "仅标 @Deprecated 不豁免 removal 告警");

        String suppressed =
                bridgeSource(
                        "SuppressedBridge",
                        "    @SuppressWarnings(\"removal\")\n"
                                + "    @Deprecated(since = \"2.2.1\", forRemoval = true)\n");
        Result strict = compile("example.SuppressedBridge", suppressed, List.of("-Werror"));
        assertTrue(strict.success(), strict.diagnostics());
        assertEquals(0, strict.removalWarnings());
    }

    @Test
    void migrated_bridge_without_extract_override_passes_werror() throws Exception {
        String source =
                """
package example;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import java.util.Map;

final class ScopeOnlyBridge implements RpcTracerBridge {
    @Override
    public Map<String, String> inject(RpcCallContext context) {
        return Map.of();
    }

    @Override
    public RpcTraceScope extractScope(RpcCallContext context, Map<String, String> carrier) {
        return RpcTraceScope.noop();
    }
}
""";
        Result strict = compile("example.ScopeOnlyBridge", source, List.of("-Werror"));
        assertTrue(strict.success(), strict.diagnostics());
        assertEquals(0, strict.removalWarnings());
    }

    @Test
    void readme_migration_examples_compile_strictly_and_clean_up() throws Exception {
        List<String> events = new ArrayList<>();
        AtomicReference<Throwable> observedError = new AtomicReference<>();
        RpcHook hook = recordingHook(events, observedError, null, "");
        assertEquals("ok", invokeExample("callSync", hook, () -> "ok"));
        assertEquals(List.of("before", "after", "cleanup"), events);

        events.clear();
        IllegalStateException boom = new IllegalStateException("boom");
        InvocationTargetException failure =
                assertThrows(
                        InvocationTargetException.class,
                        () ->
                                invokeExample(
                                        "callSync",
                                        hook,
                                        () -> {
                                            throw boom;
                                        }));
        assertSame(boom, failure.getCause());
        assertSame(boom, observedError.get());
        assertEquals(List.of("before", "onError", "cleanup"), events);

        events.clear();
        CompletableFuture<String> pending = new CompletableFuture<>();
        var result = (CompletableFuture<?>) invokeExample("callAsync", hook, () -> pending);
        assertEquals(List.of("before"), events);
        pending.complete("ok");
        assertEquals("ok", result.join());
        assertEquals(List.of("before", "after", "cleanup"), events);

        events.clear();
        observedError.set(null);
        CompletableFuture<String> failing = new CompletableFuture<>();
        var failed = (CompletableFuture<?>) invokeExample("callAsync", hook, () -> failing);
        failing.completeExceptionally(boom);
        assertTrue(failed.isCompletedExceptionally());
        assertSame(boom, observedError.get());
        assertEquals(List.of("before", "onError", "cleanup"), events);
    }

    @ParameterizedTest
    @CsvSource({
        "callSync,before",
        "callSync,remoteCall",
        "callAsync,before",
        "callAsync,remoteCall",
        "callAsync,whenComplete"
    })
    void readme_examples_preserve_error_and_complete_failure_once(
            String method, String failureStage) throws Exception {
        AssertionError primary = new AssertionError(failureStage);
        List<String> events = new ArrayList<>();
        AtomicReference<Throwable> observedError = new AtomicReference<>();
        RpcHook hook = recordingHook(events, observedError, primary, failureStage);
        Supplier<Object> remoteCall =
                () -> {
                    events.add("remoteCall");
                    if ("remoteCall".equals(failureStage)) {
                        throw primary;
                    }
                    return new CompletableFuture<String>() {
                        @Override
                        public CompletableFuture<String> whenComplete(
                                BiConsumer<? super String, ? super Throwable> action) {
                            events.add("whenComplete");
                            throw primary;
                        }
                    };
                };

        InvocationTargetException failure =
                assertThrows(
                        InvocationTargetException.class,
                        () -> invokeExample(method, hook, remoteCall));
        assertSame(primary, failure.getCause(), "示例必须重抛同一个 Error");
        assertSame(primary, observedError.get(), "onError 必须接收原始 Error");
        List<String> expected = new ArrayList<>(List.of("before"));
        if (!"before".equals(failureStage)) {
            expected.add("remoteCall");
        }
        if ("whenComplete".equals(failureStage)) {
            expected.add("whenComplete");
        }
        expected.addAll(List.of("onError", "cleanup"));
        assertEquals(expected, events, "失败阶段：" + failureStage);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void readme_async_registration_error_after_callback_keeps_one_terminal(boolean success)
            throws Exception {
        List<String> events = new ArrayList<>();
        AtomicReference<Throwable> observedError = new AtomicReference<>();
        AssertionError callbackError = new AssertionError("callback");
        AssertionError registrationError = new AssertionError("registration");
        RpcHook hook = recordingHook(events, observedError, null, "");
        CompletableFuture<String> future =
                new CompletableFuture<>() {
                    @Override
                    public CompletableFuture<String> whenComplete(
                            BiConsumer<? super String, ? super Throwable> action) {
                        events.add("whenComplete");
                        action.accept(success ? "ok" : null, success ? null : callbackError);
                        throw registrationError;
                    }
                };

        InvocationTargetException failure =
                assertThrows(
                        InvocationTargetException.class,
                        () -> invokeExample("callAsync", hook, () -> future));
        assertSame(registrationError, failure.getCause());
        assertEquals(
                List.of("before", "whenComplete", success ? "after" : "onError", "cleanup"),
                events,
                "注册失败不得重复完成或清理已经结束的调用");
        if (success) {
            assertNull(observedError.get());
        } else {
            assertSame(callbackError, observedError.get());
        }
    }

    private static RpcHook recordingHook(
            List<String> events,
            AtomicReference<Throwable> observedError,
            AssertionError primary,
            String failureStage) {
        return new RpcHook() {
            @Override
            public void before(RpcCallContext context) {
                events.add("before");
                if ("before".equals(failureStage)) {
                    throw primary;
                }
            }

            @Override
            public void after(RpcCallContext context, RpcCallResult result) {
                events.add("after");
            }

            @Override
            public void onError(RpcCallContext context, RpcCallResult result) {
                events.add("onError");
                observedError.set(result.getError().orElseThrow());
            }

            @Override
            public void cleanup(RpcCallContext context) {
                events.add("cleanup");
            }
        };
    }

    private static Object invokeExample(String method, RpcHook hook, Supplier<?> remoteCall)
            throws Exception {
        RpcCallContext context =
                RpcCallContext.create(RpcCallMetadata.builder().service("s").method("m").build());
        return examples.getMethod(method, RpcHookChain.class, RpcCallContext.class, Supplier.class)
                .invoke(null, new RpcHookChain(List.of(hook)), context, remoteCall);
    }

    private static URLClassLoader exampleLoader;
    private static Class<?> examples;

    @BeforeAll
    static void compileReadmeExamples(@TempDir Path output) throws Exception {
        // 只编译一次，示例正文由模块 README 持有，测试仅提供方法签名与依赖。
        Path module = Path.of("mimir-boot-starters", "mimir-boot-starter-rpc-core");
        Path readme =
                Files.isDirectory(module) ? module.resolve("README.md") : Path.of("README.md");
        String markdown = Files.readString(readme);
        String source =
                """
package example;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcAsyncHookInvocation;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.hook.RpcHookInvocation;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public final class MigrationExamples {

    public static <T> T callSync(
            RpcHookChain hookChain, RpcCallContext context, Supplier<T> remoteCall) {
%s
    }

    public static <T> CompletableFuture<T> callAsync(
            RpcHookChain hookChain,
            RpcCallContext context,
            Supplier<CompletableFuture<T>> remoteCall) {
%s
    }

}
"""
                        .formatted(
                                readmeExample(markdown, "sync"), readmeExample(markdown, "async"));
        Result strict = compile("example.MigrationExamples", source, List.of("-Werror"), output);
        assertTrue(strict.success(), strict.diagnostics());
        assertEquals(0, strict.removalWarnings(), strict.diagnostics());
        exampleLoader =
                new URLClassLoader(
                        new URL[] {output.toUri().toURL()},
                        LegacyEntryRemovalNoticeTest.class.getClassLoader());
        examples = Class.forName("example.MigrationExamples", true, exampleLoader);
    }

    @AfterAll
    static void closeExamples() throws IOException {
        if (exampleLoader != null) exampleLoader.close();
    }

    private static String readmeExample(String readme, String name) {
        String marker = "<!-- rpc-migration-" + name + " -->";
        int offset = readme.indexOf(marker);
        assertTrue(offset >= 0, "README 缺少迁移示例标识：" + marker);
        assertEquals(offset, readme.lastIndexOf(marker), "README 迁移示例标识必须唯一：" + marker);
        Matcher fence =
                Pattern.compile("\\A\\s*```java\\R(.*?)\\R```(?=\\R|\\z)", Pattern.DOTALL)
                        .matcher(readme.substring(offset + marker.length()));
        assertTrue(fence.find(), "README 标识后必须紧跟完整 Java fenced code：" + marker);
        assertFalse(fence.group(1).isBlank(), "README 迁移示例不能为空：" + marker);
        return fence.group(1);
    }

    private static String bridgeSource(String name, String annotations) {
        return """
package example;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import java.util.Map;

final class %s implements RpcTracerBridge {
    @Override
    public Map<String, String> inject(RpcCallContext context) {
        return Map.of();
    }

    @Override
%s    public void extract(RpcCallContext context, Map<String, String> carrier) {
        extractScope(context, carrier).close();
    }

    @Override
    public RpcTraceScope extractScope(RpcCallContext context, Map<String, String> carrier) {
        return RpcTraceScope.noop();
    }
}
"""
                .formatted(name, annotations);
    }

    private Result compile(String className, String source, List<String> options) throws Exception {
        return compile(className, source, options, Files.createTempDirectory("rpc-removal-"));
    }

    private static Result compile(
            String className, String source, List<String> options, Path output) throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "tests must run on a JDK");
        List<String> args = new ArrayList<>(options);
        args.addAll(
                List.of(
                        "-proc:none",
                        "-classpath",
                        System.getProperty("java.class.path"),
                        "-d",
                        output.toString()));

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager =
                compiler.getStandardFileManager(diagnostics, null, null)) {
            boolean success =
                    compiler.getTask(
                                    null,
                                    fileManager,
                                    diagnostics,
                                    args,
                                    null,
                                    List.of(new SourceFile(className, source)))
                            .call();
            long removal =
                    diagnostics.getDiagnostics().stream()
                            .filter(
                                    d ->
                                            d.getKind() == Diagnostic.Kind.WARNING
                                                    || d.getKind()
                                                            == Diagnostic.Kind.MANDATORY_WARNING)
                            .filter(d -> REMOVAL_WARNING.equals(d.getCode()))
                            .count();
            return new Result(success, (int) removal, diagnostics.getDiagnostics().toString());
        }
    }

    private record Result(boolean success, int removalWarnings, String diagnostics) {}

    private static final class SourceFile extends SimpleJavaFileObject {

        private final String source;

        private SourceFile(String className, String source) {
            super(
                    URI.create("string:///" + className.replace('.', '/') + Kind.SOURCE.extension),
                    Kind.SOURCE);
            this.source = source;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }
}
