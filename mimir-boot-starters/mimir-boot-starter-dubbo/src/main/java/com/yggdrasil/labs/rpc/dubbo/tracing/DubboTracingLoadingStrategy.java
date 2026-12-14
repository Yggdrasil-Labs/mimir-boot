package com.yggdrasil.labs.rpc.dubbo.tracing;

import org.apache.dubbo.common.extension.LoadingStrategy;

/** 在 Dubbo 内部扩展之后、应用标准 SPI 之前加载 Mimir 的两个原生观察默认映射。 */
public final class DubboTracingLoadingStrategy implements LoadingStrategy {
    @Override
    public String directory() {
        return "META-INF/mimir/dubbo/";
    }

    @Override
    public boolean overridden() {
        return true;
    }

    @Override
    public int getPriority() {
        return -100;
    }
}
