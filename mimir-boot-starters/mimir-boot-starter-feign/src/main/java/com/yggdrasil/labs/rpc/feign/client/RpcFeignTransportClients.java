package com.yggdrasil.labs.rpc.feign.client;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import feign.Client;

/** 在负载均衡重试循环内装饰实际传输，保留原客户端的路由及重试配置。 */
public final class RpcFeignTransportClients {

    private static final String BLOCKING =
            "org.springframework.cloud.openfeign.loadbalancer.FeignBlockingLoadBalancerClient";
    private static final String RETRYABLE =
            "org.springframework.cloud.openfeign.loadbalancer.RetryableFeignBlockingLoadBalancerClient";

    private RpcFeignTransportClients() {}

    /** 核对旧包装自身的开关；标准负载均衡客户端继续核对其实际发送委托。 */
    public static boolean allowsTracing(Client client) {
        if (client == null) {
            return true;
        }
        if (client instanceof RpcFeignClient rpcClient) {
            return rpcClient.allowsTracing() && allowsTracing(rpcClient.delegate());
        }
        String name = client.getClass().getName();
        if (name.equals(BLOCKING) || name.equals(RETRYABLE)) {
            try {
                Field field = client.getClass().getDeclaredField("delegate");
                field.setAccessible(true);
                return allowsTracing((Client) field.get(client));
            } catch (ReflectiveOperationException | RuntimeException error) {
                throw new IllegalStateException("Mimir Feign 无法核对 LoadBalancer 实际发送委托的追踪开关", error);
            }
        }
        return true;
    }

    /** 仅适配已核对的 Spring Cloud 4.1.5 精确类型，不修改共享客户端实例。 */
    public static Client decorate(Client client, UnaryOperator<Client> decorator) {
        String name = client.getClass().getName();
        if (name.equals(BLOCKING) || name.equals(RETRYABLE)) {
            return copyLoadBalancer(client, decorator, name.equals(RETRYABLE));
        }
        for (Class<?> type = client.getClass().getSuperclass();
                type != null;
                type = type.getSuperclass()) {
            if (type.getName().equals(BLOCKING) || type.getName().equals(RETRYABLE)) {
                throw new IllegalStateException(
                        "Mimir Feign 追踪无法接管自定义 LoadBalancer 子类；请在实际发送 delegate 显式接入");
            }
        }
        return decorator.apply(client);
    }

    private static Client copyLoadBalancer(
            Client client, UnaryOperator<Client> decorator, boolean retryable) {
        List<String> names = new ArrayList<>(List.of("delegate", "loadBalancerClient"));
        if (retryable) {
            names.add("loadBalancedRetryFactory");
        }
        names.add("loadBalancerClientFactory");
        names.add("transformers");
        Class<?>[] types = new Class<?>[names.size()];
        Object[] values = new Object[names.size()];
        try {
            for (int index = 0; index < names.size(); index++) {
                Field field = client.getClass().getDeclaredField(names.get(index));
                field.setAccessible(true);
                types[index] = field.getType();
                values[index] = field.get(client);
            }
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalStateException(
                    "Mimir Feign 追踪无法定位 LoadBalancer 的实际发送 delegate；支持基线为 Spring Cloud OpenFeign"
                            + " 4.1.5",
                    error);
        }
        // 在反射保护块外装饰内层传输，避免吞掉 Client.Default / HC5 / OkHttp 配置校验的精准诊断。
        values[0] = decorate((Client) values[0], decorator);
        try {
            return (Client) client.getClass().getConstructor(types).newInstance(values);
        } catch (ReflectiveOperationException | RuntimeException error) {
            throw new IllegalStateException(
                    "Mimir Feign 追踪无法复制 LoadBalancer 客户端实例；支持基线为 Spring Cloud OpenFeign 4.1.5",
                    error);
        }
    }

    /** 格式化目标主机与端口，省略 HTTP/HTTPS 默认端口并为 IPv6 补齐方括号。 */
    static String formatAuthority(String rawHost, int port, String scheme) {
        String host = rawHost;
        if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
            host = "[" + host + "]";
        }
        if (port < 0) {
            return host;
        }
        if (("http".equalsIgnoreCase(scheme) && port == 80)
                || ("https".equalsIgnoreCase(scheme) && port == 443)) {
            return host;
        }
        return host + ":" + port;
    }

    /** 无法观察的传输重放需要应用显式关闭，不能静默改写请求选项或重试策略。 */
    static void checkTransport(Client client) {
        if (client instanceof Client.Default) {
            throw new IllegalStateException(
                    "Mimir Feign 追踪无法覆盖 Client.Default 的 HttpURLConnection 内部重放；请显式选择受支持的 OkHttp"
                            + " 传输");
        }
        for (Class<?> type = client.getClass(); type != null; type = type.getSuperclass()) {
            String name = type.getName();
            if (name.equals(BLOCKING) || name.equals(RETRYABLE)) {
                throw new IllegalStateException(
                        "Mimir Feign 追踪必须在 LoadBalancer 重试循环内部接入实际发送传输；请经 RpcFeignCapability"
                                + " 自动装配或在实际发送 delegate 显式接入");
            }
            if (name.equals("feign.okhttp.OkHttpClient")
                    || name.equals("feign.hc5.ApacheHttp5Client")
                    || name.equals("feign.httpclient.ApacheHttpClient")
                    || name.equals("feign.http2client.Http2Client")) {
                throw new IllegalStateException(
                        "Mimir Feign 追踪尚未适配该传输内部重试与重定向；请按 Feign Starter README 显式配置受支持的 OkHttp"
                                + " 传输，或在实际发送边界显式接入");
            }
        }
    }
}
