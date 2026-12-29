package com.yggdrasil.labs.tracing.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;

@SuppressWarnings("PMD.UnusedLocalVariable") // 作用域仅用于 try-with-resources 自动恢复。
class TraceMdcScopeTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void putRestoresPreviousValueAndSupportsIdempotentClose() {
        try (TraceMdcScope outer = TraceMdcScope.put("traceId", "outer-trace")) {
            assertEquals("outer-trace", MDC.get("traceId"));
            TraceMdcScope inner = TraceMdcScope.put("traceId", "inner-trace");
            assertEquals("inner-trace", MDC.get("traceId"));
            inner.close();
            inner.close();
            assertEquals("outer-trace", MDC.get("traceId"));
        }
        assertNull(MDC.get("traceId"));
    }

    @Test
    void restoresFirstKeyWhenSecondWriteFails() {
        var failure = new IllegalStateException("写入失败");
        try (var mdc = Mockito.mockStatic(MDC.class)) {
            mdc.when(() -> MDC.get("k1")).thenReturn("old");
            mdc.when(() -> MDC.put("k2", "second")).thenThrow(failure);

            assertSame(
                    failure,
                    assertThrows(
                            IllegalStateException.class,
                            () -> TraceMdcScope.put("k1", "first", "k2", "second")));
            mdc.verify(() -> MDC.put("k1", "old"));
        }
    }

    @Test
    void putTwoKeysAndSetRestoreOriginalValues() {
        MDC.put("traceId", "old-trace");
        try (TraceMdcScope scope = TraceMdcScope.put("traceId", "new-trace", "spanId", null)) {
            assertEquals("new-trace", MDC.get("traceId"));
            assertNull(MDC.get("spanId"));
        }
        assertEquals("old-trace", MDC.get("traceId"));

        try (TraceMdcScope guard = TraceMdcScope.capture("traceId", "spanId")) {
            guard.set("traceId", "updated-trace", "spanId", "updated-span");
            assertEquals("updated-trace", MDC.get("traceId"));
            assertEquals("updated-span", MDC.get("spanId"));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> guard.set("traceId", "x", "untracked", "y"));
        }
        assertEquals("old-trace", MDC.get("traceId"));
        assertNull(MDC.get("spanId"));
    }

    @Test
    void noopAndValidationWorkAsExpected() {
        assertSame(TraceMdcScope.noop(), TraceMdcScope.capture());
        try (TraceMdcScope noop = TraceMdcScope.noop()) {
            assertThrows(
                    IllegalStateException.class, () -> noop.set("traceId", "a", "spanId", "b"));
        }
        assertThrows(IllegalArgumentException.class, () -> TraceMdcScope.put(null, "v"));
        assertThrows(IllegalArgumentException.class, () -> TraceMdcScope.capture((String[]) null));
        assertThrows(IllegalArgumentException.class, () -> TraceMdcScope.capture("k", null));
    }

    @Test
    void closePreservesFirstFailureAndAttachesSubsequentFailuresAsSuppressed() {
        IllegalStateException first = new IllegalStateException("恢复 k2 失败");
        IllegalArgumentException second = new IllegalArgumentException("恢复 k1 失败");
        try (var mdc = Mockito.mockStatic(MDC.class)) {
            mdc.when(() -> MDC.get("k1")).thenReturn("old-1");
            mdc.when(() -> MDC.get("k2")).thenReturn("old-2");
            TraceMdcScope scope = TraceMdcScope.capture("k1", "k2");
            mdc.when(() -> MDC.put("k2", "old-2")).thenThrow(first);
            mdc.when(() -> MDC.put("k1", "old-1")).thenThrow(second);

            IllegalStateException thrown = assertThrows(IllegalStateException.class, scope::close);
            assertSame(first, thrown);
            assertEquals(1, thrown.getSuppressed().length);
            assertSame(second, thrown.getSuppressed()[0]);
        }
    }
}
