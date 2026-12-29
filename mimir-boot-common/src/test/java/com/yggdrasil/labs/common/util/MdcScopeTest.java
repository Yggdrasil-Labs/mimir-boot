package com.yggdrasil.labs.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.slf4j.MDC;

@SuppressWarnings("PMD.UnusedLocalVariable") // 作用域仅用于 try-with-resources 自动恢复。
class MdcScopeTest {

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void putRestoresPreviousValueAndSupportsIdempotentClose() {
        assertNull(MDC.get("traceId"));
        try (MdcScope outer = MdcScope.put("traceId", "outer-trace")) {
            assertEquals("outer-trace", MDC.get("traceId"));
            MdcScope inner = MdcScope.put("traceId", "inner-trace");
            assertEquals("inner-trace", MDC.get("traceId"));
            inner.close();
            inner.close();
            assertEquals("outer-trace", MDC.get("traceId"));
        }
        assertNull(MDC.get("traceId"));
    }

    @Test
    void putWithNullRemovesKeyAndRestoresPreviousValue() {
        MDC.put("requestId", "req-1");
        try (MdcScope scope = MdcScope.put("requestId", null)) {
            assertNull(MDC.get("requestId"));
        }
        assertEquals("req-1", MDC.get("requestId"));
    }

    @Test
    void removeRestoresPreviousValue() {
        MDC.put("requestId", "req-2");
        try (MdcScope scope = MdcScope.remove("requestId")) {
            assertNull(MDC.get("requestId"));
        }
        assertEquals("req-2", MDC.get("requestId"));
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
                            () -> MdcScope.put("k1", "first", "k2", "second")));
            mdc.verify(() -> MDC.put("k1", "old"));
        }
    }

    @Test
    void putTwoKeysRestoresInReverseOrderIncludingSameKey() {
        MDC.put("k1", "old-1");
        try (MdcScope scope = MdcScope.put("k1", "new-1", "k2", "new-2")) {
            assertEquals("new-1", MDC.get("k1"));
            assertEquals("new-2", MDC.get("k2"));
        }
        assertEquals("old-1", MDC.get("k1"));
        assertNull(MDC.get("k2"));

        // 同键覆盖时逆序恢复应回到进入前的原始值。
        MDC.put("k1", "initial");
        try (MdcScope scope = MdcScope.put("k1", "first", "k1", "second")) {
            assertEquals("second", MDC.get("k1"));
        }
        assertEquals("initial", MDC.get("k1"));
    }

    @Test
    void captureProtectsKeysWithoutMutatingCurrentValues() {
        MDC.put("traceId", "t-before");
        try (MdcScope guard = MdcScope.capture("traceId", "spanId")) {
            assertEquals("t-before", MDC.get("traceId"));
            assertNull(MDC.get("spanId"));
            MDC.put("traceId", "t-during");
            MDC.put("spanId", "s-during");
            MDC.put("unrelated", "keep-me");
        }
        assertEquals("t-before", MDC.get("traceId"));
        assertNull(MDC.get("spanId"));
        assertEquals("keep-me", MDC.get("unrelated"));
    }

    @Test
    void noopAndEmptyCaptureAreSharedNoopInstances() {
        assertSame(MdcScope.noop(), MdcScope.capture());
        try (MdcScope scope = MdcScope.noop()) {
            MDC.put("k", "v");
        }
        assertEquals("v", MDC.get("k"));
    }

    @Test
    void setUpdatesCapturedKeysAndRestoresOriginalValues() {
        MDC.put("traceId", "old-trace");
        try (MdcScope guard = MdcScope.capture("traceId", "spanId")) {
            guard.set("traceId", "new-trace", "spanId", "new-span");
            assertEquals("new-trace", MDC.get("traceId"));
            assertEquals("new-span", MDC.get("spanId"));
            assertThrows(
                    IllegalArgumentException.class,
                    () -> guard.set("traceId", "x", "untracked", "y"));
        }
        assertEquals("old-trace", MDC.get("traceId"));
        assertNull(MDC.get("spanId"));
        try (MdcScope noop = MdcScope.noop()) {
            assertThrows(
                    IllegalStateException.class, () -> noop.set("traceId", "x", "spanId", "y"));
        }
    }

    @Test
    void rejectsNullKeys() {
        assertThrows(IllegalArgumentException.class, () -> MdcScope.put(null, "v"));
        assertThrows(IllegalArgumentException.class, () -> MdcScope.put("k", "v", null, "v2"));
        assertThrows(IllegalArgumentException.class, () -> MdcScope.put(null, "v", "k2", "v2"));
        assertThrows(IllegalArgumentException.class, () -> MdcScope.remove(null));
        assertThrows(IllegalArgumentException.class, () -> MdcScope.capture((String[]) null));
        assertThrows(IllegalArgumentException.class, () -> MdcScope.capture("k", null));
    }

    @Test
    void closePreservesFirstFailureAndAttachesSuppressedFailuresAcrossKeys() {
        var firstFailure = new IllegalStateException("恢复 k2 失败");
        var secondFailure = new IllegalArgumentException("恢复 k1 失败");
        try (var mdc = Mockito.mockStatic(MDC.class)) {
            mdc.when(() -> MDC.get("k1")).thenReturn("old-1");
            mdc.when(() -> MDC.get("k2")).thenReturn("old-2");
            MdcScope scope = MdcScope.capture("k1", "k2");
            mdc.when(() -> MDC.put("k2", "old-2")).thenThrow(firstFailure);
            mdc.when(() -> MDC.put("k1", "old-1")).thenThrow(secondFailure);

            IllegalStateException thrown = assertThrows(IllegalStateException.class, scope::close);
            assertSame(firstFailure, thrown);
            assertEquals(1, thrown.getSuppressed().length);
            assertSame(secondFailure, thrown.getSuppressed()[0]);
        }
    }
}
