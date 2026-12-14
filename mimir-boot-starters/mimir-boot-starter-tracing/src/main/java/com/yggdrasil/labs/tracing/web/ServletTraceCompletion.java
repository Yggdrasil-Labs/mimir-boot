package com.yggdrasil.labs.tracing.web;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;

/** 以实际容器安装结果确认终态回调可用。 */
interface ServletTraceCompletion {
    boolean isInstalled(ServletContext context);

    /** Servlet 注册信息不公开代理实例，由实际安装的容器适配器提供。 */
    default Filter registeredFilter(ServletContext context, String name) {
        return null;
    }
}
