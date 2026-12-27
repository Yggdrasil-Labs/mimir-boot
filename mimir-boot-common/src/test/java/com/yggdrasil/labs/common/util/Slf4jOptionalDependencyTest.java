package com.yggdrasil.labs.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.yggdrasil.labs.common.response.R;

class Slf4jOptionalDependencyTest {

    @Test
    void commonModelsWorkWithoutSlf4jApiOnClasspath() throws Exception {
        List<URL> urls = new ArrayList<>();
        int removed = 0;
        for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            if (Path.of(entry).getFileName().toString().startsWith("slf4j-api-")) {
                removed++;
                continue;
            }
            urls.add(Path.of(entry).toUri().toURL());
        }
        assertTrue(removed >= 1, "测试类路径应包含 slf4j-api 制品，便于隔离验证");

        try (URLClassLoader isolated =
                new URLClassLoader(
                        urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader())) {
            Class<?> probe = Class.forName(Slf4jFreeProbe.class.getName(), true, isolated);
            assertSame(isolated, probe.getClassLoader());
            String result = (String) probe.getMethod("run").invoke(null);
            assertEquals("00000:ok", result);
            assertThrows(
                    ClassNotFoundException.class,
                    () -> Class.forName("org.slf4j.MDC", false, isolated));
        }
    }

    /** 隔离类加载器下仅访问不依赖 SLF4J 的 Common 核心模型。 */
    public static final class Slf4jFreeProbe {
        private Slf4jFreeProbe() {}

        public static String run() {
            R<String> response = R.success("ok");
            return response.getCode() + ":" + response.getData();
        }
    }
}
