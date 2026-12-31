package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import lombok.Data;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

/**
 * 平台间 32960 TCP 客户端适配器参数（GB/T 32960.3-2025 5.1/5.2.2/5.2.4/5.4 基线）。
 */
@Data
@Component
public class PlatformTcpProperties {
    @Value("${rsms.tcp.connect-timeout-ms:3000}")
    private int connectTimeoutMs = 3000;
    @Value("${rsms.tcp.ack-timeout-ms:5000}")
    private int ackTimeoutMs = 5000;
    /** 5.1：未收到应答每 3min 重登 */
    @Value("${rsms.tcp.login-retry-interval-ms:180000}")
    private long loginRetryIntervalMs = 180000L;
    /** 5.1：连续 3 次无应答间隔 30min */
    @Value("${rsms.tcp.max-consecutive-failures:3}")
    private int maxConsecutiveFailures = 3;
    @Value("${rsms.tcp.long-retry-interval-ms:1800000}")
    private long longRetryIntervalMs = 1800000L;
    /** 平台心跳周期（5.1/Appendix B 心跳周期可调整） */
    @Value("${rsms.tcp.heartbeat-interval-ms:30000}")
    private long heartbeatIntervalMs = 30000L;
    /** 5.2.2：实时信息重发间隔 1min，失败 3 次后不再发送 */
    @Value("${rsms.tcp.vehicle-command-retry-interval-ms:60000}")
    private long vehicleCommandRetryIntervalMs = 60000L;
    @Value("${rsms.tcp.vehicle-command-max-retries:3}")
    private int vehicleCommandMaxRetries = 3;
}
