package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 补报可补性判定（7d 内、原始报文存在、客户端平台+绑定服务端平台可用、未被确认/重复覆盖）。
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

    public static String evaluate(String vin, GbMessage message, ClientPlatform client, ServerPlatform server,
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
        if (client == null || server == null) {
            return TARGET_UNAVAILABLE;
        }
        if (!Boolean.TRUE.equals(client.getEnable()) || !"APPROVED".equalsIgnoreCase(client.getAccessStatus())
                || (client.getRowValid() != null && !client.getRowValid())) {
            return TARGET_UNAVAILABLE;
        }
        if (!Boolean.TRUE.equals(server.getEnabled())
                || (server.getRowValid() != null && !server.getRowValid())
                || (server.getAccessStatus() != null && !"APPROVED".equalsIgnoreCase(server.getAccessStatus()))) {
            return TARGET_UNAVAILABLE;
        }
        String targetId = String.valueOf(client.getId());
        if (message.getProtocolVersion() != null && server.getProtocol() != null
                && !message.getProtocolVersion().equalsIgnoreCase(server.getProtocol())) {
            return TARGET_PROTOCOL_MISMATCH;
        }
        if (existingDeliveries != null) {
            for (TargetDelivery d : existingDeliveries) {
                if (targetId.equals(d.getTargetId()) && "ACKED".equals(d.getStatus())) {
                    return ALREADY_ACKED;
                }
                if (targetId.equals(d.getTargetId()) && "RESEND".equals(d.getDeliveryKind())
                        && ("SENT".equals(d.getStatus()) || "UNKNOWN".equals(d.getStatus()))) {
                    return DUPLICATE_RESEND;
                }
            }
        }
        if (existingItems != null) {
            for (ResendTaskItem item : existingItems) {
                if (message.getMessageId().equals(item.getMessageId())
                        && targetId.equals(item.getTargetId())
                        && ("SENT".equals(item.getStatus()) || "ACKED".equals(item.getStatus())
                        || "UNKNOWN".equals(item.getStatus()))) {
                    return DUPLICATE_RESEND;
                }
            }
        }
        return null;
    }
}
