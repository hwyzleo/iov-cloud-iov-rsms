package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

/**
 * 逐目标投递状态机（共享契约：PENDING/SENDING/SENT/ACKED/REJECTED/FAILED/UNKNOWN）。
 */
public enum DeliveryStatus {
    PENDING,
    SENDING,
    SENT,
    ACKED,
    REJECTED,
    FAILED,
    UNKNOWN;

    public boolean isTerminal() {
        return this == SENT || this == ACKED || this == REJECTED || this == FAILED || this == UNKNOWN;
    }

    public boolean isRetryable() {
        return this == FAILED || this == UNKNOWN || this == PENDING;
    }
}
