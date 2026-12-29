package com.yggdrasil.labs.rpc.dubbo.filter;

import static com.yggdrasil.labs.common.constant.CommonConstants.REQUEST_ID;
import static com.yggdrasil.labs.common.constant.CommonConstants.TRACE_ID;
import static com.yggdrasil.labs.common.constant.HttpHeaderConstants.REQUEST_ID_HEADER;
import static com.yggdrasil.labs.common.constant.HttpHeaderConstants.TRACE_ID_HEADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.FutureContext;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.slf4j.MDC;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.core.tracing.RpcTraceScope;
import com.yggdrasil.labs.rpc.core.tracing.RpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

class RpcDubboFilterTest {

    private final RpcHook hook = mock(RpcHook.class);
    private final RpcHookChain hookChain = new RpcHookChain(List.of(hook));
    private final RpcTracerBridge tracerBridge = mock(RpcTracerBridge.class);
    private final DubboProperties properties = new DubboProperties();
    private final RpcDubboFilter filter = new RpcDubboFilter();

    @BeforeEach
    void setUp() {
        properties.setEnabled(true);
        properties.setContextPropagationEnabled(true);
        RpcDubboSupportHolder.set(hookChain, tracerBridge, properties);
    }

    @ParameterizedTest
    @CsvSource({
        "-3600, success",
        "3600, success",
        "-3600, thrownFailure",
        "3600, thrownFailure",
        "-3600, resultFailure",
        "3600, resultFailure"
    })
    void shouldMeasureSynchronousElapsedTimeIndependentlyOfWallClock(
            long clockShiftSeconds, String outcome) {
        Instant startTime = Instant.parse("2026-01-01T00:00:00Z");
        Instant shiftedTime = startTime.plusSeconds(clockShiftSeconds);
        AtomicReference<Instant> wallClock = new AtomicReference<>(startTime);
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("clockShift");
        Invoker<?> invoker = mockInvoker();
        RuntimeException primary = new RuntimeException("business failure");
        AppResponse response =
                "resultFailure".equals(outcome) ? new AppResponse(primary) : new AppResponse("ok");
        when(invoker.invoke(invocation))
                .thenAnswer(
                        ignored -> {
                            wallClock.set(shiftedTime);
                            if ("thrownFailure".equals(outcome)) {
                                throw primary;
                            }
                            return response;
                        });

        try (MockedStatic<Instant> instant = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
            instant.when(Instant::now).thenAnswer(ignored -> wallClock.get());
            long before = System.nanoTime();
            if ("thrownFailure".equals(outcome)) {
                assertSame(
                        primary,
                        assertThrows(
                                RuntimeException.class, () -> filter.invoke(invoker, invocation)));
            } else {
                assertSame(response, filter.invoke(invoker, invocation));
            }
            Duration enclosingDuration = Duration.ofNanos(System.nanoTime() - before);

            assertElapsedWithinInvocation(
                    captureTerminalResult("success".equals(outcome), primary), enclosingDuration);
        }
        assertContextStartTime(startTime);
    }

    @ParameterizedTest
    @CsvSource({
        "-3600, success",
        "3600, success",
        "-3600, exceptionalCompletion",
        "3600, exceptionalCompletion",
        "-3600, resultFailure",
        "3600, resultFailure"
    })
    void shouldMeasureAsyncElapsedTimeIndependentlyOfWallClock(
            long clockShiftSeconds, String outcome) throws Exception {
        Instant startTime = Instant.parse("2026-01-01T00:00:00Z");
        Instant shiftedTime = startTime.plusSeconds(clockShiftSeconds);
        AtomicReference<Instant> wallClock = new AtomicReference<>(startTime);
        RpcContext.RestoreContext previousRpcContext = new RpcContext.RestoreContext();
        var previousCancellationContext = RpcContext.getCancellationContext();
        CompletableFuture<?> previousFuture = FutureContext.getContext().getCompletableFuture();
        try {
            RpcInvocation invocation = new RpcInvocation();
            invocation.setMethodName("asyncClockShift");
            Invoker<?> invoker = mockInvoker();
            CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
            Result result = new AsyncRpcResult(responseFuture, invocation);
            RuntimeException primary = new RuntimeException("async business failure");
            AppResponse response =
                    "resultFailure".equals(outcome)
                            ? new AppResponse(primary)
                            : new AppResponse("ok");
            when(invoker.invoke(invocation)).thenReturn(result);

            try (MockedStatic<Instant> instant = mockStatic(Instant.class, CALLS_REAL_METHODS)) {
                instant.when(Instant::now).thenAnswer(ignored -> wallClock.get());
                long before = System.nanoTime();
                Result actual = filter.invoke(invoker, invocation);

                assertSame(result, actual);
                verify(hook, never()).after(any(), any());
                verify(hook, never()).onError(any(), any());
                verify(hook, never()).cleanup(any());
                wallClock.set(shiftedTime);
                if ("exceptionalCompletion".equals(outcome)) {
                    responseFuture.completeExceptionally(primary);
                } else {
                    responseFuture.complete(response);
                }
                Duration enclosingDuration = Duration.ofNanos(System.nanoTime() - before);

                if ("exceptionalCompletion".equals(outcome)) {
                    assertSame(
                            primary,
                            assertThrows(ExecutionException.class, actual::get).getCause());
                } else {
                    assertSame(response, actual.get());
                }
                assertElapsedWithinInvocation(
                        captureTerminalResult("success".equals(outcome), primary),
                        enclosingDuration);
            }
            assertContextStartTime(startTime);
        } finally {
            previousRpcContext.restore();
            RpcContext.restoreCancellationContext(previousCancellationContext);
            FutureContext.getContext().setFuture(previousFuture);
        }
    }

    @Test
    void shouldInvokeHooksAndTracer() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(tracerBridge.inject(any())).thenReturn(Map.of("x-trace-id", "t1"));
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verify(hook).before(any());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
        verify(tracerBridge).inject(any());
        verify(invocation).setAttachment("x-trace-id", "t1");
    }

    @Test
    void shouldExtractProviderContextBeforeHooksWithoutInjectingAttachments() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        Result result = mock(Result.class);
        Map<String, Object> attachments = Map.of("x-trace-id", "upstream-trace");
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(attachments);

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        ArgumentCaptor<RpcCallContext> contextCaptor =
                ArgumentCaptor.forClass(RpcCallContext.class);
        InOrder inOrder = inOrder(tracerBridge, hook, invoker);
        inOrder.verify(tracerBridge)
                .extractScope(contextCaptor.capture(), eq(Map.of("x-trace-id", "upstream-trace")));
        inOrder.verify(hook).before(contextCaptor.getValue());
        inOrder.verify(invoker).invoke(invocation);
        verify(tracerBridge, never()).inject(any());
        verify(invocation, never()).setAttachment(anyString(), anyString());
    }

    @Test
    void shouldCloseProviderTraceScopeBeforeReturningToCaller() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        Result result = mock(Result.class);
        RpcTraceScope scope = mock(RpcTraceScope.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of("x-trace-id", "upstream-trace"));
        when(tracerBridge.extractScope(any(), any())).thenReturn(scope);

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        InOrder inOrder = inOrder(tracerBridge, hook, invoker, scope);
        inOrder.verify(tracerBridge)
                .extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace")));
        inOrder.verify(hook).before(any());
        inOrder.verify(invoker).invoke(invocation);
        inOrder.verify(scope).close();
    }

    @Test
    void shouldBypassWhenDisabled() {
        properties.setEnabled(false);
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verifyNoInteractions(hook);
    }

    @Test
    void shouldBypassWhenSpringNotInitialized() {
        RpcDubboSupportHolder.set(null, null, null);
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verifyNoInteractions(hook, tracerBridge);
    }

    @Test
    void shouldConvertAttachmentsAndCallOnError() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        when(invocation.getMethodName()).thenReturn("m1");
        Map<String, Object> attachments = new HashMap<>();
        attachments.put("k1", 123);
        when(invocation.getObjectAttachments()).thenReturn(attachments);
        RuntimeException ex = new RuntimeException("boom");
        when(invoker.invoke(invocation)).thenThrow(ex);

        RuntimeException thrown =
                org.junit.jupiter.api.Assertions.assertThrows(
                        RuntimeException.class, () -> filter.invoke(invoker, invocation));

        assertSame(ex, thrown);
        ArgumentCaptor<RpcCallContext> ctxCaptor = ArgumentCaptor.forClass(RpcCallContext.class);
        verify(hook).before(ctxCaptor.capture());
        verify(hook).onError(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
        verify(tracerBridge).inject(any());
        org.junit.jupiter.api.Assertions.assertEquals(
                "123", ctxCaptor.getValue().getMetadata().getAttachments().get("k1"));
    }

    @Test
    void shouldPreserveNullAttachmentValuesAndCompleteLifecycleOnce() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        Map<String, Object> attachments = new HashMap<>();
        attachments.put("nullable", null);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("nullableAttachment");
        when(invocation.getObjectAttachments()).thenReturn(attachments);
        when(tracerBridge.inject(any())).thenReturn(Map.of());

        assertSame(result, filter.invoke(invoker, invocation));

        ArgumentCaptor<RpcCallContext> contextCaptor =
                ArgumentCaptor.forClass(RpcCallContext.class);
        verify(hook).before(contextCaptor.capture());
        verify(hook, times(1)).after(any(), any(RpcCallResult.class));
        verify(hook, never()).onError(any(), any());
        verify(hook, times(1)).cleanup(any());
        org.junit.jupiter.api.Assertions.assertTrue(
                contextCaptor.getValue().getMetadata().getAttachments().containsKey("nullable"));
        org.junit.jupiter.api.Assertions.assertNull(
                contextCaptor.getValue().getMetadata().getAttachments().get("nullable"));
    }

    @Test
    void shouldCompleteFailureLifecycleWhenInvokerThrowsError() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        AssertionError primary = new AssertionError("fatal");
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());
        when(invoker.invoke(invocation)).thenThrow(primary);
        when(tracerBridge.inject(any())).thenReturn(Map.of());

        AssertionError thrown =
                org.junit.jupiter.api.Assertions.assertThrows(
                        AssertionError.class, () -> filter.invoke(invoker, invocation));

        assertSame(primary, thrown);
        verify(hook).before(any());
        verify(hook).onError(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
    }

    @Test
    void shouldExtractProviderContextAndCleanUpWhenInvocationFails() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RuntimeException ex = new RuntimeException("boom");
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of("x-trace-id", "upstream-trace"));
        when(invoker.invoke(invocation)).thenThrow(ex);

        RuntimeException thrown =
                org.junit.jupiter.api.Assertions.assertThrows(
                        RuntimeException.class, () -> filter.invoke(invoker, invocation));

        assertSame(ex, thrown);
        InOrder inOrder = inOrder(tracerBridge, hook, invoker);
        inOrder.verify(tracerBridge)
                .extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace")));
        inOrder.verify(hook).before(any());
        inOrder.verify(invoker).invoke(invocation);
        inOrder.verify(hook).onError(any(), any(RpcCallResult.class));
        inOrder.verify(hook).cleanup(any());
        verify(tracerBridge, never()).inject(any());
        verify(invocation, never()).setAttachment(anyString(), anyString());
    }

    @Test
    void shouldReportResultContainedExceptionAsFailure() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        RuntimeException ex = new RuntimeException("business failure");
        Result result = new AppResponse(ex);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        assertFailureHooks(ex);
    }

    @Test
    void shouldCompleteHooksOnlyAfterAsyncResultCompletes() {
        Invocation invocation = new RpcInvocation();
        ((RpcInvocation) invocation).setMethodName("m1");
        Invoker<?> invoker = mockInvoker();
        CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
        Result result = new AsyncRpcResult(responseFuture, invocation);
        when(invoker.invoke(invocation)).thenReturn(result);

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verify(hook).before(any());
        verify(hook, never()).after(any(), any());
        verify(hook, never()).onError(any(), any());
        verify(hook, never()).cleanup(any());

        responseFuture.complete(new AppResponse("ok"));

        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
        verify(hook, never()).onError(any(), any());
    }

    @Test
    void shouldCloseProviderTraceScopeBeforeAsyncResultCompletes() {
        Invocation invocation = new RpcInvocation();
        ((RpcInvocation) invocation).setMethodName("m1");
        ((RpcInvocation) invocation).setObjectAttachments(Map.of("x-trace-id", "upstream-trace"));
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RpcTraceScope scope = mock(RpcTraceScope.class);
        CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
        Result result = new AsyncRpcResult(responseFuture, invocation);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(tracerBridge.extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace"))))
                .thenReturn(scope);

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verify(scope, times(1)).close();
        verify(hook).before(any());
        verify(hook, never()).after(any(), any());
        verify(hook, never()).onError(any(), any());
        verify(hook, never()).cleanup(any());

        responseFuture.complete(new AppResponse("ok"));

        verify(tracerBridge, times(2))
                .extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace")));
        verify(scope, times(2)).close();
        verify(hook, times(1)).after(any(), any(RpcCallResult.class));
        verify(hook, never()).onError(any(), any());
        verify(hook, times(1)).cleanup(any());
    }

    @Test
    void shouldKeepAsyncBusinessResultWhenCompletionContextExtractionFails() throws Exception {
        Invocation invocation = new RpcInvocation();
        ((RpcInvocation) invocation).setMethodName("completionExtractFailure");
        ((RpcInvocation) invocation).setObjectAttachments(Map.of("x-trace-id", "upstream-trace"));
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RpcTraceScope scope = mock(RpcTraceScope.class);
        RuntimeException extractionFailure = new RuntimeException("completion extract failure");
        CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
        AppResponse response = new AppResponse("ok");
        Result result = new AsyncRpcResult(responseFuture, invocation);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(tracerBridge.extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace"))))
                .thenReturn(scope)
                .thenThrow(extractionFailure);

        Result actual = filter.invoke(invoker, invocation);
        responseFuture.complete(response);

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> actual.get());
        assertSame(response, actual.get());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook, never()).onError(any(), any());
        verify(hook).cleanup(any());
        verify(scope).close();
    }

    @Test
    void shouldKeepAsyncBusinessFailureWhenCompletionContextExtractionFails() throws Exception {
        Invocation invocation = new RpcInvocation();
        ((RpcInvocation) invocation).setMethodName("completionExtractFailureWithBusinessError");
        ((RpcInvocation) invocation).setObjectAttachments(Map.of("x-trace-id", "upstream-trace"));
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RpcTraceScope scope = mock(RpcTraceScope.class);
        RuntimeException extractionFailure = new RuntimeException("completion extract failure");
        RuntimeException businessFailure = new IllegalStateException("business failure");
        CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
        AppResponse response = new AppResponse(businessFailure);
        Result result = new AsyncRpcResult(responseFuture, invocation);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(tracerBridge.extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace"))))
                .thenReturn(scope)
                .thenThrow(extractionFailure);

        Result actual = filter.invoke(invoker, invocation);
        responseFuture.complete(response);

        assertSame(response, actual.get());
        ArgumentCaptor<RpcCallResult> resultCaptor = ArgumentCaptor.forClass(RpcCallResult.class);
        verify(hook, times(1)).onError(any(), resultCaptor.capture());
        verify(hook, never()).after(any(), any());
        verify(hook, times(1)).cleanup(any());
        assertSame(businessFailure, resultCaptor.getValue().getError().orElseThrow());
        verify(scope, times(1)).close();
    }

    @Test
    void shouldKeepAsyncBusinessResultWhenCompletionScopeCloseFails() throws Exception {
        Invocation invocation = new RpcInvocation();
        ((RpcInvocation) invocation).setMethodName("completionScopeCloseFailure");
        ((RpcInvocation) invocation).setObjectAttachments(Map.of("x-trace-id", "upstream-trace"));
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RpcTraceScope initialScope = mock(RpcTraceScope.class);
        RpcTraceScope completionScope = mock(RpcTraceScope.class);
        RuntimeException closeFailure = new IllegalStateException("completion scope close failure");
        CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
        AppResponse response = new AppResponse("ok");
        Result result = new AsyncRpcResult(responseFuture, invocation);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(tracerBridge.extractScope(any(), eq(Map.of("x-trace-id", "upstream-trace"))))
                .thenReturn(initialScope, completionScope);
        doThrow(closeFailure).when(completionScope).close();

        Result actual = filter.invoke(invoker, invocation);
        responseFuture.complete(response);

        assertSame(response, actual.get());
        verify(hook, times(1)).after(any(), any(RpcCallResult.class));
        verify(hook, never()).onError(any(), any());
        verify(hook, times(1)).cleanup(any());
        verify(initialScope, times(1)).close();
        verify(completionScope, times(1)).close();
    }

    @Test
    void shouldKeepSynchronousResultWhenProviderScopeCloseFails() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        Result result = mock(Result.class);
        RpcTraceScope scope = mock(RpcTraceScope.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("scopeCloseFailure");
        when(invocation.getObjectAttachments()).thenReturn(Map.of("x-trace-id", "upstream-trace"));
        when(tracerBridge.extractScope(any(), any())).thenReturn(scope);
        doThrow(new IllegalStateException("scope close failure")).when(scope).close();

        assertSame(result, filter.invoke(invoker, invocation));

        verify(hook, times(1)).after(any(), any(RpcCallResult.class));
        verify(hook, times(1)).cleanup(any());
    }

    @Test
    void shouldAttachScopeCloseFailureToSynchronousResultBusinessFailure() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RuntimeException primary = new RuntimeException("business failure");
        Result result = new AppResponse(primary);
        RpcTraceScope scope = mock(RpcTraceScope.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("resultBusinessFailure");
        when(invocation.getObjectAttachments()).thenReturn(Map.of("x-trace-id", "upstream-trace"));
        when(tracerBridge.extractScope(any(), any())).thenReturn(scope);
        doThrow(new IllegalStateException("scope close failure")).when(scope).close();

        assertSame(result, filter.invoke(invoker, invocation));

        org.junit.jupiter.api.Assertions.assertEquals(1, primary.getSuppressed().length);
        org.junit.jupiter.api.Assertions.assertEquals(
                "scope close failure", primary.getSuppressed()[0].getMessage());
    }

    @Test
    void shouldReportAsyncResultContainedExceptionAfterCompletion() {
        Invocation invocation = new RpcInvocation();
        ((RpcInvocation) invocation).setMethodName("m1");
        Invoker<?> invoker = mockInvoker();
        CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
        Result result = new AsyncRpcResult(responseFuture, invocation);
        RuntimeException ex = new RuntimeException("async business failure");
        when(invoker.invoke(invocation)).thenReturn(result);

        filter.invoke(invoker, invocation);

        verify(hook, never()).onError(any(), any());
        verify(hook, never()).cleanup(any());

        responseFuture.complete(new AppResponse(ex));

        assertFailureHooks(ex);
    }

    @Test
    void shouldCompleteFailureLifecycleWhenAsyncFutureCompletesExceptionally() throws Exception {
        RuntimeException primary = new IllegalStateException("async future failure");

        Throwable error =
                assertProviderAsyncFailureLifecycle(
                        future -> future.completeExceptionally(primary));

        assertSame(primary, error);
    }

    @Test
    void shouldCompleteFailureLifecycleWhenAsyncFutureIsCancelled() throws Exception {
        Throwable error = assertProviderAsyncFailureLifecycle(future -> future.cancel(false));

        assertInstanceOf(CancellationException.class, error);
    }

    @Test
    void shouldNotInvokeHooksWhenProviderExtractionFailsBeforeInvocationOpens() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
        RuntimeException ex = new RuntimeException("extract failure");
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of("x-trace-id", "upstream-trace"));
        doThrow(ex).when(tracerBridge).extractScope(any(), any());

        RuntimeException thrown =
                org.junit.jupiter.api.Assertions.assertThrows(
                        RuntimeException.class, () -> filter.invoke(invoker, invocation));

        assertSame(ex, thrown);
        verifyNoInteractions(hook);
        verify(invoker, never()).invoke(any());
    }

    @Test
    void shouldNotInjectWhenContextPropagationDisabled() {
        properties.setContextPropagationEnabled(false);
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());

        filter.invoke(invoker, invocation);

        verifyNoInteractions(tracerBridge);
        verify(hook).before(any());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
    }

    @Test
    void shouldHandleNullAttachments() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(null);
        when(tracerBridge.inject(any())).thenReturn(Map.of("x-trace-id", "t1"));

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verify(hook).before(any());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
    }

    @Test
    void shouldHandleEmptyTracerInjectResult() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());
        when(tracerBridge.inject(any())).thenReturn(null);

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verify(hook).before(any());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
        verify(tracerBridge).inject(any());
        verify(invocation, never()).setAttachment(anyString(), anyString());
    }

    @Test
    void shouldHandleEmptyMapTracerInjectResult() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());
        when(tracerBridge.inject(any())).thenReturn(Map.of());

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verify(hook).before(any());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
        verify(tracerBridge).inject(any());
        verify(invocation, never()).setAttachment(anyString(), anyString());
    }

    @Test
    void shouldHandlePartialNullInSupportHolder() {
        RpcDubboSupportHolder.set(hookChain, null, properties);
        assertBypassedWithReadyInvocation();
    }

    @Test
    void shouldHandleNullPropertiesInSupportHolder() {
        RpcDubboSupportHolder.set(hookChain, tracerBridge, null);
        assertBypassedWithReadyInvocation();
    }

    @Test
    void shouldHandleNullHookChainInSupportHolder() {
        RpcDubboSupportHolder.set(null, tracerBridge, properties);
        assertBypassedWithReadyInvocation();
    }

    private void assertBypassedWithReadyInvocation() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        verifyNoInteractions(hook, tracerBridge);
    }

    private static void assertElapsedWithinInvocation(
            RpcCallResult result, Duration enclosingDuration) {
        assertFalse(result.getDuration().isNegative(), "墙钟回拨不应使调用耗时为负");
        assertTrue(result.getDuration().compareTo(enclosingDuration) <= 0, "调用耗时应位于外层单调计时区间内");
    }

    private RpcCallResult captureTerminalResult(boolean success, Throwable primary) {
        ArgumentCaptor<RpcCallResult> resultCaptor = ArgumentCaptor.forClass(RpcCallResult.class);
        InOrder order = inOrder(hook);
        order.verify(hook).before(any());
        if (success) {
            order.verify(hook).after(any(), resultCaptor.capture());
            verify(hook, never()).onError(any(), any());
        } else {
            order.verify(hook).onError(any(), resultCaptor.capture());
            verify(hook, never()).after(any(), any());
            assertSame(primary, resultCaptor.getValue().getError().orElseThrow());
        }
        order.verify(hook).cleanup(any());
        assertEquals(success, resultCaptor.getValue().isSuccess());
        return resultCaptor.getValue();
    }

    private void assertContextStartTime(Instant startTime) {
        ArgumentCaptor<RpcCallContext> contextCaptor =
                ArgumentCaptor.forClass(RpcCallContext.class);
        verify(hook).before(contextCaptor.capture());
        assertEquals(startTime, contextCaptor.getValue().getStartTime());
    }

    private void assertFailureHooks(Throwable expectedError) {
        ArgumentCaptor<RpcCallResult> resultCaptor = ArgumentCaptor.forClass(RpcCallResult.class);
        verify(hook).onError(any(), resultCaptor.capture());
        verify(hook).cleanup(any());
        verify(hook, never()).after(any(), any());
        assertFalse(resultCaptor.getValue().isSuccess());
        assertSame(expectedError, resultCaptor.getValue().getError().orElseThrow());
    }

    @Test
    void shouldConvertStringNumericAndBooleanAttachmentsToMetadata() {
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        Result result = mock(Result.class);
        when(invoker.invoke(invocation)).thenReturn(result);
        when(invocation.getMethodName()).thenReturn("m1");
        Map<String, Object> attachments = new HashMap<>();
        attachments.put("k1", "v1");
        attachments.put("k2", 123);
        attachments.put("k3", true);
        when(invocation.getObjectAttachments()).thenReturn(attachments);
        when(tracerBridge.inject(any())).thenReturn(Map.of("x-trace-id", "t1"));

        Result actual = filter.invoke(invoker, invocation);

        assertSame(result, actual);
        ArgumentCaptor<RpcCallContext> ctxCaptor = ArgumentCaptor.forClass(RpcCallContext.class);
        verify(hook).before(ctxCaptor.capture());
        verify(hook).after(any(), any(RpcCallResult.class));
        verify(hook).cleanup(any());
        Map<String, String> metadataAttachments =
                ctxCaptor.getValue().getMetadata().getAttachments();
        org.junit.jupiter.api.Assertions.assertEquals("v1", metadataAttachments.get("k1"));
        org.junit.jupiter.api.Assertions.assertEquals("123", metadataAttachments.get("k2"));
        org.junit.jupiter.api.Assertions.assertEquals("true", metadataAttachments.get("k3"));
    }

    @Test
    void shouldNotInvokeBusinessWhenBeforeFailsAndShouldCleanUp() {
        RuntimeException beforeFailure = new RuntimeException("before failure");
        java.util.concurrent.atomic.AtomicInteger cleanupCalls =
                new java.util.concurrent.atomic.AtomicInteger();
        RpcHook failingHook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        throw beforeFailure;
                    }

                    @Override
                    public void cleanup(RpcCallContext context) {
                        cleanupCalls.incrementAndGet();
                    }
                };
        RpcDubboSupportHolder.set(new RpcHookChain(List.of(failingHook)), tracerBridge, properties);
        Invocation invocation = mock(Invocation.class);
        Invoker<?> invoker = mockInvoker();
        when(invocation.getMethodName()).thenReturn("m1");
        when(invocation.getObjectAttachments()).thenReturn(Map.of());
        when(tracerBridge.inject(any())).thenReturn(Map.of());

        RuntimeException thrown =
                org.junit.jupiter.api.Assertions.assertThrows(
                        RuntimeException.class, () -> filter.invoke(invoker, invocation));

        assertSame(beforeFailure, thrown);
        verify(invoker, never()).invoke(any());
        org.junit.jupiter.api.Assertions.assertEquals(1, cleanupCalls.get());
    }

    private Throwable assertProviderAsyncFailureLifecycle(
            Consumer<CompletableFuture<AppResponse>> completion) throws Exception {
        // AsyncRpcResult 会迁移调用线程上下文并登记 Future，测试结束时一并恢复。
        RpcContext.RestoreContext previousRpcContext = new RpcContext.RestoreContext();
        var previousCancellationContext = RpcContext.getCancellationContext();
        CompletableFuture<?> previousFuture = FutureContext.getContext().getCompletableFuture();
        Map<String, String> previousMdc = MDC.getCopyOfContextMap();
        ExecutorService completionWorker = Executors.newSingleThreadExecutor();
        try {
            RpcInvocation invocation = new RpcInvocation();
            invocation.setMethodName("asyncFailure");
            invocation.setObjectAttachments(
                    Map.of(
                            TRACE_ID_HEADER,
                            "upstream-trace",
                            REQUEST_ID_HEADER,
                            "upstream-request"));
            Invoker<?> invoker = mockInvoker(CommonConstants.PROVIDER_SIDE);
            CompletableFuture<AppResponse> responseFuture = new CompletableFuture<>();
            Result result = new AsyncRpcResult(responseFuture, invocation);
            when(invoker.invoke(invocation)).thenReturn(result);
            RpcDubboSupportHolder.set(hookChain, new MdcRpcTracerBridge(), properties);
            List<Map<String, String>> terminalHookMdc = new ArrayList<>();
            doAnswer(
                            call -> {
                                terminalHookMdc.add(MDC.getCopyOfContextMap());
                                return null;
                            })
                    .when(hook)
                    .onError(any(), any());
            doAnswer(
                            call -> {
                                terminalHookMdc.add(MDC.getCopyOfContextMap());
                                return null;
                            })
                    .when(hook)
                    .cleanup(any());
            Map<String, String> callerMdc =
                    Map.of(
                            TRACE_ID,
                            "caller-trace",
                            REQUEST_ID,
                            "caller-request",
                            "marker",
                            "caller");
            Map<String, String> workerMdc =
                    Map.of(
                            TRACE_ID,
                            "worker-trace",
                            REQUEST_ID,
                            "worker-request",
                            "marker",
                            "worker");
            MDC.setContextMap(callerMdc);

            Result actual = filter.invoke(invoker, invocation);

            assertSame(result, actual);
            assertEquals(callerMdc, MDC.getCopyOfContextMap());
            verify(hook, times(1)).before(any());
            verify(hook, never()).after(any(), any());
            verify(hook, never()).onError(any(), any());
            verify(hook, never()).cleanup(any());

            Map<String, String> restoredWorkerMdc =
                    completionWorker
                            .submit(
                                    () -> {
                                        MDC.setContextMap(workerMdc);
                                        completion.accept(responseFuture);
                                        return MDC.getCopyOfContextMap();
                                    })
                            .get(5, TimeUnit.SECONDS);

            assertEquals(workerMdc, restoredWorkerMdc);
            assertEquals(callerMdc, MDC.getCopyOfContextMap());
            ArgumentCaptor<RpcCallResult> resultCaptor =
                    ArgumentCaptor.forClass(RpcCallResult.class);
            verify(hook, times(1)).onError(any(), resultCaptor.capture());
            verify(hook, times(1)).cleanup(any());
            verify(hook, never()).after(any(), any());
            assertFalse(resultCaptor.getValue().isSuccess());
            Throwable error = resultCaptor.getValue().getError().orElseThrow();
            // Dubbo 的完成回调返回依赖阶段，取消也经 ExecutionException 保留原始异常。
            ExecutionException thrown = assertThrows(ExecutionException.class, actual::get);
            assertSame(error, thrown.getCause());
            Map<String, String> expectedHookMdc = new HashMap<>(workerMdc);
            expectedHookMdc.put(TRACE_ID, "upstream-trace");
            expectedHookMdc.put(REQUEST_ID, "upstream-request");
            assertEquals(List.of(expectedHookMdc, expectedHookMdc), terminalHookMdc);
            return error;
        } finally {
            previousRpcContext.restore();
            RpcContext.restoreCancellationContext(previousCancellationContext);
            FutureContext.getContext().setFuture(previousFuture);
            if (previousMdc == null) {
                MDC.clear();
            } else {
                MDC.setContextMap(previousMdc);
            }
            RpcDubboSupportHolder.set(hookChain, tracerBridge, properties);
            completionWorker.shutdownNow();
            assertTrue(completionWorker.awaitTermination(5, TimeUnit.SECONDS), "异步完成线程未及时结束");
        }
    }

    @Test
    void shouldHandleNullKeysNullValuesAndCaseInsensitiveOverwriteDuringBridgeInjection() {
        RpcInvocation invocation = new RpcInvocation();
        invocation.setMethodName("injectCase");
        invocation.setAttachment("X-Remove", "stale");
        invocation.setAttachment("X-Trace-Id", "old-trace");
        Invoker<?> invoker = mockInvoker();
        Result result = new AppResponse("ok");
        when(invoker.invoke(invocation)).thenReturn(result);
        Map<String, String> injected = new HashMap<>();
        injected.put(null, "ignored");
        injected.put("x-remove", null);
        injected.put("x-trace-id", "new-trace");
        when(tracerBridge.inject(any())).thenReturn(injected);

        assertSame(result, filter.invoke(invoker, invocation));
        Map<String, Object> finalAttachments = invocation.getObjectAttachments();
        assertFalse(finalAttachments.containsKey("X-Remove"));
        assertFalse(finalAttachments.containsKey("x-remove"));
        assertFalse(finalAttachments.containsKey("X-Trace-Id"));
        assertEquals("new-trace", finalAttachments.get("x-trace-id"));
        assertFalse(finalAttachments.containsKey(null));
    }

    private Invoker<?> mockInvoker() {
        return mockInvoker(CommonConstants.CONSUMER_SIDE);
    }

    private Invoker<?> mockInvoker(String side) {
        Invoker<?> invoker = mock(Invoker.class);
        URL url = URL.valueOf("dubbo://localhost:20880/com.foo.BarService?side=" + side);
        when(invoker.getUrl()).thenReturn(url);
        when(invoker.getInterface()).thenReturn((Class) Object.class);
        return invoker;
    }
}
