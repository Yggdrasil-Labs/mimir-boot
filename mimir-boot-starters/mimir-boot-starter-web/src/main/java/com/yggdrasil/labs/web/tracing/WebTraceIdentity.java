package com.yggdrasil.labs.web.tracing;

import java.util.Optional;

/** 由可选追踪模块提供真实的当前请求身份；未安装时沿用旧拦截器。 */
@FunctionalInterface
public interface WebTraceIdentity {
    /** 当前作用域没有实际追踪身份时返回空。 */
    Optional<String> currentTraceId();
}
