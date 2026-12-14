package com.yggdrasil.labs.tracing.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 追踪与 OTLP 导出配置。 */
@ConfigurationProperties("mimir.boot.tracing")
public class TracingProperties {
    /** 启用 Mimir 追踪。 */
    private boolean enabled;

    private final Export export = new Export();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Export getExport() {
        return export;
    }

    /** OTLP/HTTP 导出设置。 */
    public static class Export {
        /** 启用 OTLP 导出。 */
        private boolean enabled;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }
    }
}
