package com.commerce.dataagent.config;

import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 观测配置：本地关联与结构化日志默认开启，Langfuse 外发与正文调试默认关闭。
 *
 * <p>端点与凭据仅允许运维通过受控环境配置注入，任何用户请求头都不能覆盖；
 * toString 恒定脱敏，避免密钥进入启动日志或诊断摘要。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "commerce.observability")
public class ObservabilityProperties {

    private final Langfuse langfuse = new Langfuse();
    private final Propagation propagation = new Propagation();
    private final Log log = new Log();

    @Override
    public String toString() {
        return "ObservabilityProperties[redacted]";
    }

    @Getter
    @Setter
    public static class Langfuse {
        private boolean enabled = false;
        private String endpoint = "";
        private String publicKey = "";
        private String secretKey = "";
        private boolean allowInsecureHttp = false;
        private int timeoutSeconds = 2;
        private int queueCapacity = 512;
        private int batchSize = 128;
        private int scheduleDelaySeconds = 3;
        private int shutdownFlushSeconds = 3;
        private boolean debugProjectsEnabled = false;

        @Override
        public String toString() {
            return "Langfuse[redacted]";
        }
    }

    @Getter
    @Setter
    public static class Propagation {
        /** 允许提取外部 traceparent 的受控内部来源标识；默认空即不采信任何外部父上下文。 */
        private List<String> trustedSources = List.of();
    }

    @Getter
    @Setter
    public static class Log {
        private String directory = "/var/lib/commerce/logs";
        private int maxEventBytes = 16384;
        private int maxStackFrames = 8;
        private int retentionDays = 14;
        private long maxBytes = 1073741824L;
        private long activeFileMaxBytes = 20971520L;
        private int debugLeaseHours = 24;
        private long cleanupIntervalMs = 3600000L;
        /** 仅由受控运维入口设置，重启不续期；不关闭白名单或自动启用第三方输入输出日志。 */
        private String debugLeaseUntil = "";
    }
}
