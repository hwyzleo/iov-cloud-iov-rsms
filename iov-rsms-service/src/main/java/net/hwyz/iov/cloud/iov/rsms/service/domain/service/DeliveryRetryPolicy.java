package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import java.time.Instant;

/**
 * 投递退避策略：持久投递记录驱动重试/断点恢复。
 * GB/T 32960 实时重发基线为间隔 1min、失败 3 次；本策略以 60s 起指数退避（最大 1800s）。
 */
public final class DeliveryRetryPolicy {

    public static final int DEFAULT_MAX_RETRY = 3;
    public static final long BASE_SECONDS = 60L;
    public static final long MAX_SECONDS = 1800L;

    private DeliveryRetryPolicy() {
    }

    public static long backoffSeconds(int retryCount) {
        int exponent = Math.max(0, Math.min(retryCount - 1, 10));
        long seconds = BASE_SECONDS * (1L << exponent);
        return Math.min(seconds, MAX_SECONDS);
    }

    public static Instant nextRetryTime(Instant now, int retryCount) {
        return now.plusSeconds(backoffSeconds(retryCount));
    }
}
