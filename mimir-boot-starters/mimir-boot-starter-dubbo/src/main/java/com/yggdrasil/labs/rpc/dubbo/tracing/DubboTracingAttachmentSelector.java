package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.PenetrateAttachmentSelector;
import org.apache.dubbo.rpc.RpcContextAttachment;
import org.apache.dubbo.rpc.model.ApplicationModel;

import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

/** 只替代没有应用选择器时的默认复制；显式出站附件仍由 Dubbo 随后合并。 */
public final class DubboTracingAttachmentSelector implements PenetrateAttachmentSelector {
    private static final String EXTENSION_NAME = "mimirTracing";
    private final ApplicationModel applicationModel;

    public DubboTracingAttachmentSelector(ApplicationModel applicationModel) {
        this.applicationModel = applicationModel;
    }

    private boolean hasApplicationSelector() {
        Set<String> supported =
                applicationModel
                        .getExtensionLoader(PenetrateAttachmentSelector.class)
                        .getSupportedExtensions();
        for (String name : supported) {
            if (!EXTENSION_NAME.equals(name)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Map<String, Object> select(
            Invocation invocation, RpcContextAttachment client, RpcContextAttachment server) {
        if (hasApplicationSelector() || server == null) {
            return Map.of();
        }
        Map<String, Object> attachments = server.getObjectAttachments();
        if (attachments == null || attachments.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> selected = new LinkedHashMap<>(attachments);
        if (RpcDubboSupportHolder.current().tracingEnabled()) {
            selected.keySet().removeIf(key -> "baggage".equalsIgnoreCase(key));
        }
        return selected;
    }

    @Override
    public Map<String, Object> selectReverse(
            Invocation invocation, RpcContextAttachment client, RpcContextAttachment server) {
        if (hasApplicationSelector() || client == null) {
            return Map.of();
        }
        Map<String, Object> attachments = client.getObjectAttachments();
        return attachments == null || attachments.isEmpty()
                ? Map.of()
                : new LinkedHashMap<>(attachments);
    }
}
