package com.yggdrasil.labs.tracing.web;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletException;

import org.apache.catalina.AccessLog;
import org.apache.catalina.Context;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ValveBase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.embedded.tomcat.TomcatContextCustomizer;

/** Tomcat 在回收请求前调用 AccessLog，覆盖同步、异步和错误页的最终结果。 */
final class TomcatTraceCompletion implements ServletTraceCompletion, TomcatContextCustomizer {
    private final List<CompletionValve> valves = new CopyOnWriteArrayList<>();

    @Override
    public void customize(Context context) {
        var valve = new CompletionValve();
        context.getPipeline().addValve(valve);
        valves.add(valve);
    }

    @Override
    public boolean isInstalled(ServletContext servletContext) {
        return installedContext(servletContext) != null;
    }

    @Override
    public Filter registeredFilter(ServletContext servletContext, String name) {
        Context context = installedContext(servletContext);
        var definition = context == null ? null : context.findFilterDef(name);
        return definition == null ? null : definition.getFilter();
    }

    // 按当前容器 ServletContext 实例身份匹配已安装的 CompletionValve。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private Context installedContext(ServletContext servletContext) {
        for (var valve : valves) {
            if (valve.getContainer() instanceof Context context
                    && context.getServletContext() == servletContext
                    && java.util.Arrays.asList(context.getPipeline().getValves()).contains(valve)) {
                return context;
            }
        }
        return null;
    }

    private static final class CompletionValve extends ValveBase implements AccessLog {
        private static final Logger LOGGER = LoggerFactory.getLogger(CompletionValve.class);
        private static final long DIAGNOSTIC_INTERVAL =
                java.util.concurrent.TimeUnit.MINUTES.toNanos(1);
        private final AtomicLong nextDiagnostic = new AtomicLong(System.nanoTime());
        private boolean requestAttributesEnabled;

        CompletionValve() {
            super(true);
        }

        @Override
        public void invoke(Request request, Response response)
                throws IOException, ServletException {
            getNext().invoke(request, response);
        }

        @Override
        public void log(Request request, Response response, long time) {
            if (request.getAttribute(TraceRequestLifecycle.ATTRIBUTE)
                    instanceof TraceRequestLifecycle lifecycle) {
                try {
                    lifecycle.finish(request.getRequest(), response.getResponse());
                } catch (RuntimeException failure) {
                    if (shouldLogDiagnostic()) {
                        LOGGER.warn("入口观察终态处理失败，阶段=stop，异常类型={}", failure.getClass().getName());
                    }
                }
            }
        }

        private boolean shouldLogDiagnostic() {
            long now = System.nanoTime();
            long allowed = nextDiagnostic.get();
            return now - allowed >= 0
                    && nextDiagnostic.compareAndSet(allowed, now + DIAGNOSTIC_INTERVAL);
        }

        @Override
        public void setRequestAttributesEnabled(boolean enabled) {
            requestAttributesEnabled = enabled;
        }

        @Override
        public boolean getRequestAttributesEnabled() {
            return requestAttributesEnabled;
        }
    }
}
