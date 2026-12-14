package com.yggdrasil.labs.rpc.core.tracing;

import java.util.function.BiConsumer;
import java.util.function.Function;

import com.yggdrasil.labs.rpc.core.context.RpcCallMetadata;

/** 协议追踪的可选策略；未安装策略时继续使用既有追踪桥。 */
public interface RpcTracingStrategy {

    /**
     * 开始一次客户端调用并写入出站载体字段。
     *
     * <p>参数和返回值均不得为 {@code null}。写入器必须接受 {@code null} 值以表示移除对应字段，并建议按大小写不敏感方式覆写或移除同名标准头。
     *
     * @param call 非空的调用元数据
     * @param writeHeader 非空的出站载体写入器（value 为 {@code null} 时移除对应键）
     * @return 非空的调用句柄（降级或无追踪时返回 {@link RpcTraceCall#noop()}）
     */
    RpcTraceCall startClient(RpcCallMetadata call, BiConsumer<String, String> writeHeader);

    /**
     * 提取入站载体并开始一次服务端调用。
     *
     * <p>参数和返回值均不得为 {@code null}。读取器查无对应键时返回 {@code null}，建议支持大小写不敏感查找以兼容异构上游。
     *
     * @param call 非空的调用元数据
     * @param readHeader 非空的入站载体读取器
     * @return 非空的调用句柄（降级或无追踪时返回 {@link RpcTraceCall#noop()}）
     */
    RpcTraceCall startServer(RpcCallMetadata call, Function<String, String> readHeader);
}
