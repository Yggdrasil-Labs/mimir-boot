package com.yggdrasil.labs.rpc.dubbo.tracing;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

import org.apache.dubbo.common.URL;
import org.apache.dubbo.common.extension.Wrapper;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.ProxyFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.ClassUtils;

import com.yggdrasil.labs.rpc.dubbo.support.RpcDubboSupportHolder;

/**
 * 观察引用代理实际返回的业务 Future，始终返回原对象；置于本地 Stub 包装器内层且跳过 nativestub。
 *
 * <p>Dubbo {@code ExtensionLoader} 对 {@code @Wrapper} 按 {@code order} 升序后反转包装，正数 {@code order} 位于默认
 * {@code order = 0} 的 {@code StubProxyFactoryWrapper} 内层。
 */
@Wrapper(mismatches = "nativestub", order = 100)
public final class RpcDubboProxyFactory implements ProxyFactory {
    private static final Logger LOGGER = LoggerFactory.getLogger(RpcDubboProxyFactory.class);
    private final ProxyFactory delegate;

    public RpcDubboProxyFactory(ProxyFactory delegate) {
        this.delegate = delegate;
    }

    @Override
    public <T> T getProxy(Invoker<T> invoker) {
        return wrap(invoker, delegate.getProxy(invoker));
    }

    @Override
    public <T> T getProxy(Invoker<T> invoker, boolean generic) {
        return wrap(invoker, delegate.getProxy(invoker, generic));
    }

    @SuppressWarnings("unchecked")
    private <T> T wrap(Invoker<T> invoker, T proxy) {
        if (proxy == null || invoker == null || invoker.getInterface() == null) {
            return proxy;
        }
        if (!invoker.getInterface().isInterface()) {
            return proxy;
        }
        RpcDubboSupportHolder.Snapshot snapshot = RpcDubboSupportHolder.current();
        // Spring 已发布明确配置且关闭追踪时直接返回原代理，避免无谓的反射开销；
        // 尚未发布快照（properties == null）时允许延迟包装，防止早初始化引用永久失效。
        if (snapshot.properties() != null && !snapshot.tracingEnabled()) {
            return proxy;
        }
        Class<?>[] allInterfaces = ClassUtils.getAllInterfacesForClass(proxy.getClass());
        boolean hasFuture =
                Arrays.stream(allInterfaces)
                        .flatMap(type -> Arrays.stream(type.getMethods()))
                        .anyMatch(
                                method ->
                                        CompletableFuture.class.isAssignableFrom(
                                                method.getReturnType()));
        if (!hasFuture) {
            return proxy;
        }
        ClassLoader classLoader = resolveClassLoader(invoker, proxy);
        Class<?>[] proxyInterfaces =
                Arrays.stream(allInterfaces)
                        .filter(type -> isVisibleInterface(type, classLoader))
                        .toArray(Class<?>[]::new);
        if (proxyInterfaces.length == 0
                || !Arrays.asList(proxyInterfaces).contains(invoker.getInterface())) {
            return proxy;
        }
        String serviceName = invoker.getInterface().getName();
        try {
            return invoker.getInterface()
                    .cast(
                            Proxy.newProxyInstance(
                                    classLoader,
                                    proxyInterfaces,
                                    (self, method, arguments) ->
                                            invokeProxy(
                                                    serviceName, self, proxy, method, arguments)));
        } catch (IllegalArgumentException | ClassCastException failure) {
            LOGGER.debug(
                    "跳过 Dubbo 引用代理包装并回退原代理，interface={}，异常类型={}",
                    serviceName,
                    failure.getClass().getSimpleName());
            return proxy;
        }
    }

    @SuppressWarnings({"java:S1181", "PMD.UnusedLocalVariable"}) // 必须记录所有 Throwable 并原样重抛。
    private Object invokeProxy(
            String serviceName,
            Object self,
            Object proxy,
            java.lang.reflect.Method method,
            Object[] arguments)
            throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return invokeObjectMethod(self, proxy, method, arguments);
        }
        if (!RpcDubboSupportHolder.current().tracingEnabled()) {
            return invoke(proxy, method, arguments);
        }
        if (!CompletableFuture.class.isAssignableFrom(method.getReturnType())) {
            try (DubboFutureTrace barrier = DubboFutureTrace.enterBarrier()) {
                return invoke(proxy, method, arguments);
            }
        }
        try (DubboFutureTrace slot =
                DubboFutureTrace.enter(serviceName, method.getName(), method.getParameterTypes())) {
            try {
                Object returned = invoke(proxy, method, arguments);
                if (returned instanceof CompletableFuture<?> future) {
                    future.whenComplete((value, error) -> slot.finish(error));
                } else {
                    slot.finish(null);
                }
                return returned;
            } catch (Throwable failure) {
                slot.finish(failure);
                throw failure;
            }
        }
    }

    @SuppressWarnings("PMD.CompareObjectsWithEquals") // 按外层代理实例身份识别自反比较，还原为内层原代理比较。
    private Object invokeObjectMethod(
            Object self, Object proxy, java.lang.reflect.Method method, Object[] arguments)
            throws Throwable {
        if ("equals".equals(method.getName())
                && method.getParameterCount() == 1
                && arguments != null
                && arguments[0] == self) {
            return invoke(proxy, method, new Object[] {proxy});
        }
        return invoke(proxy, method, arguments);
    }

    private static ClassLoader resolveClassLoader(Invoker<?> invoker, Object proxy) {
        ClassLoader proxyLoader = proxy.getClass().getClassLoader();
        if (proxyLoader != null) {
            return proxyLoader;
        }
        ClassLoader interfaceLoader = invoker.getInterface().getClassLoader();
        return interfaceLoader != null
                ? interfaceLoader
                : Thread.currentThread().getContextClassLoader();
    }

    private static boolean isVisibleInterface(Class<?> candidate, ClassLoader classLoader) {
        if (!candidate.isInterface()) {
            return false;
        }
        try {
            return Class.forName(candidate.getName(), false, classLoader) == candidate;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    private Object invoke(Object proxy, java.lang.reflect.Method method, Object[] arguments)
            throws Throwable {
        try {
            if (!method.canAccess(proxy)) {
                method.trySetAccessible();
            }
            return method.invoke(proxy, arguments);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            throw cause != null ? cause : failure;
        }
    }

    @Override
    public <T> Invoker<T> getInvoker(T proxy, Class<T> type, URL url) {
        return delegate.getInvoker(proxy, type, url);
    }
}
