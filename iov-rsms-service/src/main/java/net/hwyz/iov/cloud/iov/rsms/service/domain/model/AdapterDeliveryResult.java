package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 适配器原始投递结果：transportSent 仅表示内部发送成功，ackReceived 才表示收到协议应答。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdapterDeliveryResult {
    private boolean transportSent;
    private boolean ackReceived;
    private Integer ackCode;
    private boolean rejected;
    private boolean failure;
    private boolean retryable;
    private String errorCode;
    private String errorMessage;

    public static AdapterDeliveryResult sentNoAck() {
        return AdapterDeliveryResult.builder().transportSent(true).retryable(false).build();
    }

    public static AdapterDeliveryResult acked(int ackCode) {
        return AdapterDeliveryResult.builder().transportSent(true).ackReceived(true).ackCode(ackCode).build();
    }

    public static AdapterDeliveryResult rejected(int ackCode, String message) {
        return AdapterDeliveryResult.builder().transportSent(true).ackReceived(ackCode > 0).ackCode(ackCode > 0 ? ackCode : null)
                .rejected(true).errorCode("DELIVERY_REJECTED").errorMessage(message).build();
    }

    public static AdapterDeliveryResult failed(String code, String message, boolean retryable) {
        return AdapterDeliveryResult.builder().transportSent(false).failure(true).retryable(retryable)
                .errorCode(code).errorMessage(message).build();
    }

    public static AdapterDeliveryResult unknown(String message, boolean retryable) {
        return AdapterDeliveryResult.builder().transportSent(false).failure(false).retryable(retryable)
                .errorCode("DELIVERY_UNKNOWN").errorMessage(message).build();
    }
}
