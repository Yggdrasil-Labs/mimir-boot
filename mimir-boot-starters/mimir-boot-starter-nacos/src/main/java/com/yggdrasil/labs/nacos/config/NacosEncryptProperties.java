package com.yggdrasil.labs.nacos.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.DeprecatedConfigurationProperty;

/**
 * Nacos 配置加密属性
 *
 * <p>功能说明：
 *
 * <ul>
 *   <li>支持配置加密密钥
 *   <li>新密文固定使用 AES-GCM；旧 AES 密文仅支持通过显式的迁移 API 离线读取
 *   <li>支持启用/禁用配置解密功能
 * </ul>
 *
 * @author Yggdrasil Labs
 * @since 1.0.0
 */
@ConfigurationProperties(prefix = NacosEncryptProperties.PREFIX)
public class NacosEncryptProperties {

    public static final String PREFIX = "mimir.boot.nacos.encrypt";
    public static final String LEGACY_PREFIX = "mimir.nacos.encrypt";

    /** 是否启用配置加密脱敏功能 */
    private Boolean enabled = true;

    /** 加密密钥（Base64编码），用于解密配置值 */
    private String key;

    /**
     * 已弃用的加密算法配置（应用配置固定为 AES/GCM/NoPadding）。
     *
     * @deprecated 应用配置固定使用 AES/GCM/NoPadding，配置其他值会导致启动或刷新失败；旧 AES 密文仅支持离线迁移工具显式读取。
     */
    @Deprecated(since = "2.1.1", forRemoval = false)
    private String algorithm = "AES/GCM/NoPadding";

    /** ENC() 标记前缀，默认 ENC */
    private String markPrefix = "ENC";

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    public String getKey() {
        return key;
    }

    public void setKey(String key) {
        this.key = key;
    }

    /**
     * 获取已弃用的加密算法配置。
     *
     * @return 算法名称
     * @deprecated 应用配置固定使用 AES/GCM/NoPadding，配置其他值会导致启动或刷新失败；旧 AES 密文仅支持离线迁移工具显式读取。
     */
    @Deprecated(since = "2.1.1", forRemoval = false)
    @DeprecatedConfigurationProperty(
            reason = "应用配置固定使用 AES/GCM/NoPadding，配置其他值会导致启动或刷新失败；旧 AES 密文仅支持离线迁移工具显式读取。",
            since = "2.1.1")
    public String getAlgorithm() {
        return algorithm;
    }

    /**
     * 设置已弃用的加密算法配置。
     *
     * @param algorithm 算法名称
     * @deprecated 应用配置固定使用 AES/GCM/NoPadding，配置其他值会导致启动或刷新失败。
     */
    @Deprecated(since = "2.1.1", forRemoval = false)
    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    /**
     * 获取 ENC() 标记前缀，默认 ENC。
     *
     * @return 标记前缀
     */
    public String getPrefix() {
        return markPrefix;
    }

    /**
     * 设置 ENC() 标记前缀。
     *
     * @param prefix 标记前缀
     */
    public void setPrefix(String prefix) {
        this.markPrefix = prefix;
    }
}
