package com.yggdrasil.labs.tracing.tracing;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.Set;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;

/** 无原生追踪桥时，将 Micrometer Observation 接入当前 OTel provider。 */
public final class TraceObservationHandler implements ObservationHandler<Observation.Context> {
    private static final String HTTP_METHOD_KEY = "http.method";
    private static final String HTTP_REQUEST_METHOD_KEY = "http.request.method";
    private static final String HTTP_ROUTE_KEY = "http.route";
    private static final Set<String> RPC_CONTEXTS =
            Set.of(
                    "feign.micrometer.FeignContext",
                    "org.apache.dubbo.tracing.context.DubboClientContext",
                    "org.apache.dubbo.tracing.context.DubboServerContext");

    private final Tracer tracer;
    private final ThreadLocal<ScopeEntry> scopes = new ThreadLocal<>();

    public TraceObservationHandler(Tracer tracer) {
        this.tracer = Objects.requireNonNull(tracer, "tracer must not be null");
    }

    @Override
    public boolean supportsContext(Observation.Context context) {
        // RPC Span 仅由协议适配器创建。关闭协议传播时，原生观察仍可计量，不能再由兜底处理器建 Span。
        // 按类型继承链识别自定义上下文，避免引入可选协议依赖或依赖可定制的观察名。
        for (Class<?> type = context.getClass();
                type != Observation.Context.class;
                type = type.getSuperclass()) {
            if (RPC_CONTEXTS.contains(type.getName())) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onStart(Observation.Context context) {
        Context parent = context.get(Context.class);
        if (parent == null) {
            parent = currentParent(context);
        }
        SpanKind kind = context.getOrDefault(SpanKind.class, SpanKind.INTERNAL);
        context.put(
                Span.class,
                tracer.spanBuilder(context.getName())
                        .setParent(parent)
                        .setSpanKind(kind)
                        .startSpan());
    }

    private static Context currentParent(Observation.Context context) {
        Context parent = Context.current();
        var parentObservation = context.getParentObservation();
        if (parentObservation != null) {
            Span parentSpan = parentObservation.getContextView().get(Span.class);
            if (parentSpan != null) {
                parent = parent.with(parentSpan);
            }
        }
        return parent;
    }

    @Override
    public void onScopeOpened(Observation.Context context) {
        var span = context.<Span>getRequired(Span.class);
        var entry =
                new ScopeEntry(
                        context, span, new TraceScope(Context.current().with(span)), scopes.get());
        scopes.set(entry);
    }

    @Override
    public void onScopeClosed(Observation.Context context) {
        closeScopeFor(context);
    }

    @Override
    public void onScopeReset(Observation.Context context) {
        // Micrometer 1.13 SimpleScope.reset() 在嵌套栈上循环传入栈顶 context，须按 LIFO 逐层弹出。
        popTop();
    }

    private void popTop() {
        var entry = scopes.get();
        if (entry == null) {
            return;
        }
        try {
            entry.scope().close();
        } finally {
            setTop(entry.previous());
        }
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按观察上下文实例身份匹配，防止 reset 后误关新作用域。
    private void closeScopeFor(Observation.Context context) {
        var top = scopes.get();
        if (top == null) {
            return;
        }
        if (top.context() == context) {
            popTop();
            return;
        }
        if (!containsContext(top.previous(), context)) {
            return;
        }
        closeOutOfOrder(context);
    }

    // 按观察上下文实例身份遍历作用域栈，避免误匹配同名上下文。
    @SuppressWarnings("PMD.CompareObjectsWithEquals")
    private static boolean containsContext(ScopeEntry start, Observation.Context target) {
        for (ScopeEntry cursor = start; cursor != null; cursor = cursor.previous()) {
            if (cursor.context() == target) {
                return true;
            }
        }
        return false;
    }

    // 按观察上下文实例身份退栈，并将重建后的 TraceScope 交回栈顶管理生命周期。
    @SuppressWarnings({"PMD.CompareObjectsWithEquals", "PMD.CloseResource"})
    private void closeOutOfOrder(Observation.Context target) {
        // 先按 LIFO 逆序卸载至目标层，再基于最新线程上下文重建上方仍活跃的作用域，防止恢复链指向已关闭节点。
        Deque<ScopeEntry> activeAbove = new ArrayDeque<>();
        while (true) {
            var current = scopes.get();
            if (current == null) {
                break;
            }
            popTop();
            if (current.context() == target) {
                break;
            }
            activeAbove.push(current);
        }
        while (!activeAbove.isEmpty()) {
            ScopeEntry surviving = activeAbove.pop();
            TraceScope reopened = new TraceScope(Context.current().with(surviving.span()));
            scopes.set(
                    new ScopeEntry(surviving.context(), surviving.span(), reopened, scopes.get()));
        }
    }

    private void setTop(ScopeEntry entry) {
        if (entry == null) {
            scopes.remove();
        } else {
            scopes.set(entry);
        }
    }

    @Override
    public void onStop(Observation.Context context) {
        Span span = context.get(Span.class);
        if (span == null) {
            return;
        }
        try {
            if (context.getContextualName() != null) {
                span.updateName(context.getContextualName());
            }
            context.getAllKeyValues()
                    .forEach(value -> span.setAttribute(value.getKey(), value.getValue()));
            if (isHttpObservation(context)) {
                recordHttpAttributes(context, span);
            }
            if (context.getError() != null) {
                span.setStatus(StatusCode.ERROR);
                span.addEvent(
                        "exception",
                        io.opentelemetry.api.common.Attributes.of(
                                io.opentelemetry.api.common.AttributeKey.stringKey(
                                        "exception.type"),
                                context.getError().getClass().getName()));
            }
        } finally {
            span.end();
        }
    }

    private static void recordHttpAttributes(Observation.Context context, Span span) {
        recordHttpMethod(context, span);
        recordHttpRoute(context, span);
        recordHttpStatus(context, span);
    }

    private static void recordHttpMethod(Observation.Context context, Span span) {
        String method =
                firstLowCardinalityValue(
                        context, HTTP_REQUEST_METHOD_KEY, HTTP_METHOD_KEY, "method");
        if (method != null && !method.isBlank() && !"UNKNOWN".equalsIgnoreCase(method)) {
            span.setAttribute(HTTP_METHOD_KEY, method);
        }
    }

    private static void recordHttpRoute(Observation.Context context, Span span) {
        String route = firstLowCardinalityValue(context, HTTP_ROUTE_KEY, "uri");
        if (route != null && route.startsWith("/")) {
            span.setAttribute(HTTP_ROUTE_KEY, route);
        }
    }

    private static void recordHttpStatus(Observation.Context context, Span span) {
        String status = firstLowCardinalityValue(context, "status");
        if (isHttpStatusCode(status)) {
            span.setAttribute("http.status_code", Long.parseLong(status));
            if (status.charAt(0) == '5') {
                span.setStatus(StatusCode.ERROR);
            }
        }
    }

    private static String firstLowCardinalityValue(Observation.Context context, String... keys) {
        for (String key : keys) {
            var kv = context.getLowCardinalityKeyValue(key);
            if (kv != null) {
                return kv.getValue();
            }
        }
        return null;
    }

    private static boolean isHttpObservation(Observation.Context context) {
        String typeName = context.getClass().getName();
        return typeName.endsWith("ServerRequestObservationContext")
                || typeName.endsWith("ClientRequestObservationContext")
                || typeName.startsWith("org.springframework.http.")
                || context.getLowCardinalityKeyValue(HTTP_METHOD_KEY) != null
                || context.getLowCardinalityKeyValue(HTTP_REQUEST_METHOD_KEY) != null;
    }

    private static boolean isHttpStatusCode(String value) {
        return value != null
                && value.length() == 3
                && value.charAt(0) >= '1'
                && value.charAt(0) <= '5'
                && Character.isDigit(value.charAt(1))
                && Character.isDigit(value.charAt(2));
    }

    private record ScopeEntry(
            Observation.Context context, Span span, TraceScope scope, ScopeEntry previous) {}
}
