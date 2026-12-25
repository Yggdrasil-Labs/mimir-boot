package com.yggdrasil.labs.rpc.core.tracing;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.MDC;
import org.springframework.util.StringUtils;

import com.yggdrasil.labs.common.constant.CommonConstants;
import com.yggdrasil.labs.common.constant.HttpHeaderConstants;
import com.yggdrasil.labs.common.util.MdcScope;
import com.yggdrasil.labs.rpc.core.context.RpcCallContext;

/** 基于 SLF4J MDC 的默认 RPC Trace 上下文传播实现。 */
public class MdcRpcTracerBridge implements RpcTracerBridge {

    private static final Pattern IDENTIFIER_PATTERN =
            Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");

    @Override
    public Map<String, String> inject(RpcCallContext context) {
        Map<String, String> carrier = new LinkedHashMap<>();
        putIfValid(carrier, HttpHeaderConstants.TRACE_ID_HEADER, MDC.get(CommonConstants.TRACE_ID));
        putIfValid(
                carrier,
                HttpHeaderConstants.REQUEST_ID_HEADER,
                MDC.get(CommonConstants.REQUEST_ID));
        return carrier;
    }

    /**
     * @deprecated 请使用 {@link #extractScope(RpcCallContext, Map)}；计划于下一个主版本随接口旧入口一并删除。
     */
    @Override
    @SuppressWarnings("removal")
    @Deprecated(since = "2.2.1", forRemoval = true)
    public void extract(RpcCallContext context, Map<String, String> carrier) {
        applyCarrier(carrier);
    }

    @Override
    @SuppressWarnings("PMD.CloseResource") // 返回的作用域句柄交由调用方关闭。
    public RpcTraceScope extractScope(RpcCallContext context, Map<String, String> carrier) {
        String traceId = carrierValue(carrier, HttpHeaderConstants.TRACE_ID_HEADER);
        String requestId = carrierValue(carrier, HttpHeaderConstants.REQUEST_ID_HEADER);
        String resolvedTraceId = isValidIdentifier(traceId) ? traceId : generateIdentifier();
        String resolvedRequestId = isValidIdentifier(requestId) ? requestId : null;
        MdcScope scope =
                MdcScope.put(
                        CommonConstants.TRACE_ID,
                        resolvedTraceId,
                        CommonConstants.REQUEST_ID,
                        resolvedRequestId);
        return scope::close;
    }

    // TD-013：遗留 extract 兼容入口不管理作用域，计划下一个主版本随入口删除。
    @SuppressWarnings("PMD.AvoidDirectMdcMutation")
    private void applyCarrier(Map<String, String> carrier) {
        String traceId = carrierValue(carrier, HttpHeaderConstants.TRACE_ID_HEADER);
        String requestId = carrierValue(carrier, HttpHeaderConstants.REQUEST_ID_HEADER);
        MDC.put(
                CommonConstants.TRACE_ID,
                isValidIdentifier(traceId) ? traceId : generateIdentifier());
        if (isValidIdentifier(requestId)) {
            MDC.put(CommonConstants.REQUEST_ID, requestId);
        } else {
            MDC.remove(CommonConstants.REQUEST_ID);
        }
    }

    private void putIfValid(Map<String, String> carrier, String key, String value) {
        if (isValidIdentifier(value)) {
            carrier.put(key, value);
        }
    }

    private String carrierValue(Map<String, String> carrier, String key) {
        return carrier == null ? null : carrier.get(key);
    }

    /** 检查追踪标识是否符合允许的字符集与长度。 */
    public static boolean isValidIdentifier(String value) {
        return StringUtils.hasText(value) && IDENTIFIER_PATTERN.matcher(value).matches();
    }

    private String generateIdentifier() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
