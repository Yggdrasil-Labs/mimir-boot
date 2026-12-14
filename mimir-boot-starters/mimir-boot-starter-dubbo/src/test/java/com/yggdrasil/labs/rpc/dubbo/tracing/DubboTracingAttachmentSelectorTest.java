package com.yggdrasil.labs.rpc.dubbo.tracing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.PenetrateAttachmentSelector;
import org.apache.dubbo.rpc.RpcContextAttachment;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.yggdrasil.labs.rpc.core.hook.RpcHookChain;
import com.yggdrasil.labs.rpc.core.tracing.MdcRpcTracerBridge;
import com.yggdrasil.labs.rpc.dubbo.config.DubboProperties;
import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

class DubboTracingAttachmentSelectorTest {
    private final ApplicationModel model =
            org.apache.dubbo.rpc.model.FrameworkModel.defaultModel().newApplication();

    @AfterEach
    void clear() {
        model.destroy();
        RpcDubboSupportHolder.set(null, null, null);
    }

    @Test
    void removesOnlyDefaultInheritedBaggageAndPreservesReverseAttachments() {
        RpcDubboSupportHolder.set(
                new RpcHookChain(List.of()),
                new MdcRpcTracerBridge(),
                new DubboProperties(),
                new RpcDubboTracingTest.RecordingStrategy());
        var selector = new DubboTracingAttachmentSelector(model);
        var client = new TestAttachment();
        client.setAttachment("baggage", "explicit");
        var server = new TestAttachment();
        server.setAttachment("baggage", "inbound");
        server.setAttachment("Baggage", "uppercase-inbound");
        server.setAttachment("tracestate", "state=valid");
        server.setAttachment("business", "kept");
        var selected = selector.select(new RpcInvocation(), client, server);
        assertThat(selected)
                .containsEntry("tracestate", "state=valid")
                .containsEntry("business", "kept")
                .doesNotContainKeys("baggage", "Baggage");
        assertThat(server.getAttachment("baggage")).isEqualTo("inbound");
        assertThat(client.getAttachment("baggage")).isEqualTo("explicit");
        assertThat(selector.selectReverse(new RpcInvocation(), client, server))
                .isEqualTo(client.getObjectAttachments());
        RpcDubboSupportHolder.current().properties().setContextPropagationEnabled(false);
        assertThat(selector.select(new RpcInvocation(), client, server))
                .containsEntry("baggage", "inbound");
    }

    @Test
    void existingApplicationSelectorOwnsForwardAndReverseSelection() {
        model.getExtensionLoader(PenetrateAttachmentSelector.class)
                .addExtension("application", ApplicationSelector.class);
        var selector = new DubboTracingAttachmentSelector(model);
        var client = new TestAttachment();
        var server = new TestAttachment();
        server.setAttachment("business", "must-not-expand");
        client.setAttachment("extra", "must-not-expand");
        assertThat(selector.select(new RpcInvocation(), client, server)).isEmpty();
        assertThat(selector.selectReverse(new RpcInvocation(), client, server)).isEmpty();
    }

    private static final class TestAttachment extends RpcContextAttachment {}

    public static class ApplicationSelector implements PenetrateAttachmentSelector {
        @Override
        public Map<String, Object> select(
                Invocation invocation, RpcContextAttachment client, RpcContextAttachment server) {
            String business = server.getAttachment("business");
            return business == null ? Map.of() : Map.of("business", business);
        }

        @Override
        public Map<String, Object> selectReverse(
                Invocation invocation, RpcContextAttachment client, RpcContextAttachment server) {
            String marker = client.getAttachment("reply-marker");
            return marker == null ? Map.of() : Map.of("reply-marker", marker);
        }
    }
}
