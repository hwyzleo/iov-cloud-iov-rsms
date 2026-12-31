package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryContext {
    private GbMessage message;
    private PlatformTarget target;
    private String traceId;
    private String deliveryKind;
    private String resendTaskId;
}
