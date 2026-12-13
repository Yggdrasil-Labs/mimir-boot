package com.yggdrasil.labs.rpc.feign.client;

/** 按目标类型的加载器解析可选依赖，避免关闭追踪或自定义传输时强制链接可选实现。 */
final class RpcFeignOptionalTypes {
    // 同一传输类型只需判断一次，缺少 OkHttp 的客户端也不必每次发送都处理类加载异常。
    private static final ClassValue<Boolean> OK_HTTP =
            new ClassValue<>() {
                @Override
                protected Boolean computeValue(Class<?> type) {
                    return type == resolve("feign.okhttp.OkHttpClient", type);
                }
            };

    private RpcFeignOptionalTypes() {}

    static boolean isOkHttpClient(Object value) {
        return OK_HTTP.get(value.getClass());
    }

    static Class<?> resolve(String name, Class<?> context) {
        try {
            return Class.forName(name, false, context.getClassLoader());
        } catch (ClassNotFoundException | LinkageError absent) {
            // 可选实现及其传递依赖均可缺失；不触发类初始化，也不影响其他客户端路径。
            return null;
        }
    }
}
