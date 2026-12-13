package com.yggdrasil.labs.rpc.feign.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;

import com.yggdrasil.labs.rpc.core.context.RpcCallContext;
import com.yggdrasil.labs.rpc.core.context.RpcCallResult;
import com.yggdrasil.labs.rpc.core.hook.RpcHook;
import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.feign.config.FeignProperties;

import feign.Capability;
import feign.Client;
import feign.Feign;
import feign.RequestLine;

class RpcFeignCapabilityTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void inactiveTracingKeepsHooksAroundFailureFromApplicationCapability(boolean strategyPresent) {
        List<String> events = new ArrayList<>();
        RpcHook hook =
                new RpcHook() {
                    @Override
                    public void before(RpcCallContext context) {
                        events.add("before");
                    }

                    @Override
                    public void onError(RpcCallContext context, RpcCallResult result) {
                        events.add("error");
                    }

                    @Override
                    public void cleanup(RpcCallContext context) {
                        events.add("cleanup");
                    }
                };
        FeignProperties properties = new FeignProperties();
        properties.setContextPropagationEnabled(!strategyPresent);
        RpcFeignCapability mimir =
                new RpcFeignCapability(
                        new RpcHookChain(List.of(hook)),
                        context -> Map.of(),
                        properties,
                        strategyPresent ? new RpcFeignTracingTest.RecordingStrategy() : null);
        List<Capability> capabilities = new ArrayList<>(List.of(mimir, new RejectingCapability()));
        AnnotationAwareOrderComparator.sort(capabilities);
        Feign.Builder builder =
                Feign.builder()
                        .client(
                                (request, options) -> {
                                    throw new AssertionError("发送前失败时不应调用传输");
                                });
        capabilities.forEach(builder::addCapability);
        Echo client = builder.target(Echo.class, "http://example.test");

        assertThatThrownBy(client::ping)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("application capability");
        assertThat(events).containsExactly("before", "error", "cleanup");
    }

    interface Echo {
        @RequestLine("GET /ping")
        void ping();
    }

    public static final class RejectingCapability implements Capability, Ordered {
        @Override
        public int getOrder() {
            return 0;
        }

        @Override
        public Client enrich(Client client) {
            return (request, options) -> {
                throw new IllegalStateException("application capability");
            };
        }
    }
}
