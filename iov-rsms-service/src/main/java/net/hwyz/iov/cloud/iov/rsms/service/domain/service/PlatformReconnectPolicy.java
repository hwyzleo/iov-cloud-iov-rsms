package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import java.time.Instant;

/**
 * 平台登入重连策略（GB/T 32960.3-2025 5.1 / 2016 5.1）：
 * 未收到应答每 3min 重新登入；连续 3 次无应答间隔 30min 后继续重连（间隔可配置）。
 */
public final class PlatformReconnectPolicy {

    private PlatformReconnectPolicy() {
    }

    public static boolean isLongBackoff(int failureCount, int maxConsecutiveFailures) {
        return failureCount > 0 && failureCount % Math.max(1, maxConsecutiveFailures) == 0;
    }

    public static long retryDelayMillis(int failureCount, long normalIntervalMs, long longIntervalMs,
                                        int maxConsecutiveFailures) {
        return isLongBackoff(failureCount, maxConsecutiveFailures) ? longIntervalMs : normalIntervalMs;
    }

    public static Instant nextRetryAt(Instant now, int failureCount, long normalIntervalMs, long longIntervalMs,
                                      int maxConsecutiveFailures) {
        return now.plusMillis(retryDelayMillis(failureCount, normalIntervalMs, longIntervalMs, maxConsecutiveFailures));
    }

    /** 车辆下行命令重发策略：查询/设置 3 次每 1min？原文查询/设置重发3次终止，控制每1min重发3次终止。 */
    public static long commandRetryDelayMillis(String cmdType, long baseIntervalMs) {
        if ("CONTROL".equalsIgnoreCase(cmdType)) {
            return 60_000L;
        }
        return baseIntervalMs;
    }
}
