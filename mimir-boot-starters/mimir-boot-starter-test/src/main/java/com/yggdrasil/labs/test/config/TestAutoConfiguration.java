package com.yggdrasil.labs.test.config;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Profile;

/**
 * 历史兼容保留的空测试自动配置类。
 *
 * <p>仅在 {@code test} profile 激活时加载，当前不注册任何 Bean，保留仅为保持 2.x 二进制与源码兼容。
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 * @deprecated v2.2.1 起弃用，仅为保持 2.x 兼容保留，运行时无实际装配行为。
 */
@AutoConfiguration
@Profile("test")
@Deprecated(since = "2.2.1", forRemoval = false)
public class TestAutoConfiguration {
    // 保留空配置类以维持 2.x 向后兼容
}
