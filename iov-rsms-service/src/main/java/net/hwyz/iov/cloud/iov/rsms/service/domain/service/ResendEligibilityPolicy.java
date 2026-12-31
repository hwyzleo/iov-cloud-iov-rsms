package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 补报可补性判定（7d 内、原始报文存在、目标可用、未被确认/重复覆盖）。
 * 返回 null 表示可补；否则返回明确的不可补原因码。
 */
public final class ResendEligibilityPolicy {

    public static final long RESEND_WINDOW_DAYS = 7L;

    public static final String MESSAGE_NOT_FOUND = "MESSAGE_NOT_FOUND";
    public static final String VIN_MISMATCH = "VIN_MISMATCH";
    public static final String EXCEED_7_DAYS = "EXCEED_7_DAYS";
    public static final String MISSING_RAW_PAYLOAD = "MISSING_RAW_PAYLOAD";
    public static final String TARGET_UNAVAILABLE = "TARGET_UNAVAILABLE";
    public static final String TARGET_PROTOCOL_MISMATCH = "TARGET_PROTOCOL_MISMATCH";
    public static final String ALREADY_ACKED = "ALREADY_ACKED";
    public static final String DUPLICATE_RESEND = "DUPLICATE_RESEND";
    public static final String NO_TARGET = "NO_TARGET";
    public static final String NO_MESSAGES_IN_RANGE = "NO_MESSAGES_IN_RANGE";

    private ResendEligibilityPolicy() {
    }

    public static String evaluate(String vin, GbMessage message, PlatformTarget target,
                                  List<TargetDelivery> existingDeliveries,
                                  List<ResendTaskItem> existingItems, Instant now) {
        if (message == null) {
            return MESSAGE_NOT_FOUND;
        }
        if (vin != null && message.getVin() != null && !vin.equalsIgnoreCase(message.getVin())) {
            return VIN_MISMATCH;
        }
        Instant sample = message.getSamplingTime() != null ? message.getSamplingTime() : message.getReceiveTime();
        if (sample == null || sample.isBefore(now.minus(Duration.ofDays(RESEND_WINDOW_DAYS)))) {
            return EXCEED_7_DAYS;
        }
        if (message.getRawPayload() == null || message.getRawPayload().length == 0) {
            return MISSING_RAW_PAYLOAD;
        }
        if (target == null) {
            return TARGET_UNAVAILABLE;
        }
        if (!Boolean.TRUE.equals(target.getEnabled()) || !"APPROVED".equalsIgnoreCase(target.getAccessStatus())) {
            return TARGET_UNAVAILABLE;
        }
        if (message.getProtocolVersion() != null && target.getProtocolVersion() != null
                && !message.getProtocolVersion().equalsIgnoreCase(target.getProtocolVersion())) {
            return TARGET_PROTOCOL_MISMATCH;
        }
        if (existingDeliveries != null) {
            for (TargetDelivery d : existingDeliveries) {
                if (target.getTargetId().equals(d.getTargetId()) && "ACKED".equals(d.getStatus())) {
                    return ALREADY_ACKED;
                }
                if (target.getTargetId().equals(d.getTargetId()) && "RESEND".equals(d.getDeliveryKind())
                        && ("SENT".equals(d.getStatus()) || "UNKNOWN".equals(d.getStatus()))) {
                    return DUPLICATE_RESEND;
                }
            }
        }
        if (existingItems != null) {
            for (ResendTaskItem item : existingItems) {
                if (message.getMessageId().equals(item.getMessageId())
                        && target.getTargetId().equals(item.getTargetId())
                        && ("SENT".equals(item.getStatus()) || "ACKED".equals(item.getStatus())
                        || "UNKNOWN".equals(item.getStatus()))) {
                    return DUPLICATE_RESEND;
                }
            }
        }
        return null;
    }
}
