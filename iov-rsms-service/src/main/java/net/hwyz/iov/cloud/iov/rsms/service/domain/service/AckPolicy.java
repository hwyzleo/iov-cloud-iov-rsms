package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.DeliveryStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;

/**
 * 逐目标状态判定：只有协议定义的有效成功确认（0x01）记 ACKED；
 * 内部发送成功/无确认机制只记 SENT/UNKNOWN；非法应答码不记确认。
 */
public final class AckPolicy {

    private AckPolicy() {
    }

    public static DeliveryStatus resolveStatus(ProtocolVersion version, AdapterDeliveryResult result) {
        if (result == null) {
            return DeliveryStatus.UNKNOWN;
        }
        if (result.isRejected()) {
            return DeliveryStatus.REJECTED;
        }
        if (!result.isTransportSent()) {
            if (result.isFailure()) {
                return DeliveryStatus.FAILED;
            }
            return DeliveryStatus.UNKNOWN;
        }
        if (result.isAckReceived()) {
            Integer code = result.getAckCode();
            if (version == null || code == null) {
                return DeliveryStatus.FAILED;
            }
            if (AckFlag.isValidSuccessAck(version, code)) {
                return DeliveryStatus.ACKED;
            }
            if (AckFlag.isValid(version, code) && code != AckFlag.COMMAND.getCode()) {
                return DeliveryStatus.REJECTED;
            }
            return DeliveryStatus.FAILED;
        }
        return DeliveryStatus.SENT;
    }

    public static String resolveErrorCode(ProtocolVersion version, AdapterDeliveryResult result, DeliveryStatus status) {
        if (status == DeliveryStatus.ACKED || status == DeliveryStatus.SENT) {
            return null;
        }
        if (status == DeliveryStatus.REJECTED) {
            return "DELIVERY_REJECTED";
        }
        if (result != null && result.isAckReceived()) {
            Integer code = result.getAckCode();
            if (version == null || code == null || (!AckFlag.isValidSuccessAck(version, code)
                    && !(AckFlag.isValid(version, code) && code != AckFlag.COMMAND.getCode()))) {
                return "DELIVERY_INVALID_ACK";
            }
        }
        if (result != null && result.getErrorCode() != null) {
            return result.getErrorCode();
        }
        return status == DeliveryStatus.FAILED ? "DELIVERY_FAILED" : "DELIVERY_UNKNOWN";
    }
}
