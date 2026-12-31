package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 ResendTaskItem.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResendTaskItem {

    private Long id;
    private String taskId;
    private String messageId;
    private String targetId;
    private String deliveryId;
    private Boolean resendable;
    private String notResendableReason;
    private String status;
    private String errorMessage;
    private Integer attempts;
    private Instant lastAttemptTime;
    private Instant createTime;
    private Instant updateTime;
}
