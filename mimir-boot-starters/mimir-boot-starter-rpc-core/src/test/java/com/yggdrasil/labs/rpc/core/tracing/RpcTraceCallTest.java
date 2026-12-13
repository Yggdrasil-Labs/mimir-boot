package com.yggdrasil.labs.rpc.core.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.yggdrasil.labs.rpc.core.context.RpcCallResult;

class RpcTraceCallTest {

    @Test
    void noopCallAndScopeReuseSingletonsAndSupportDefaultFinish() {
        RpcTraceCall first = RpcTraceCall.noop();
        RpcTraceCall second = RpcTraceCall.noop();
        assertThat(first).isSameAs(second);

        RpcTraceScope scope = first.openScope();
        assertThat(scope).isSameAs(RpcTraceScope.noop());
        scope.close();
        first.finish(RpcCallResult.success(Duration.ZERO));
        first.finish(RpcCallResult.success(Duration.ZERO), OptionalInt.of(200));
    }

    @Test
    void defaultFinishDelegatesWithEmptyHttpStatus() {
        AtomicReference<OptionalInt> capturedStatus = new AtomicReference<>();
        RpcTraceCall call =
                new RpcTraceCall() {
                    @Override
                    public RpcTraceScope openScope() {
                        return RpcTraceScope.noop();
                    }

                    @Override
                    public void finish(RpcCallResult result, OptionalInt httpStatus) {
                        capturedStatus.set(httpStatus);
                    }
                };
        call.finish(RpcCallResult.success(Duration.ZERO));
        assertThat(capturedStatus.get()).isEmpty();
    }
}
