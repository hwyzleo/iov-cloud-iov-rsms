package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 TargetDelivery.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TargetDelivery {

    private Long id;
    private String deliveryId;
    private String deliveryKey;
    private String messageId;
    private String resendTaskId;
    private String targetId;
    private String targetName;
    private String vin;
    private String deliveryKind;
    private String status;
    private String errorCode;
    private String errorMessage;
    private Integer retryCount;
    private Integer maxRetry;
    private Instant nextRetryTime;
    private Instant lastAttemptTime;
    private Instant sentTime;
    private Instant ackTime;
    private Boolean acked;
    private Integer ackCode;
    private String traceId;
    private Instant createTime;
    private Instant updateTime;
    /** 非持久化展示字段：客户端平台/唯一识别码/服务端平台 */
    private Long clientPlatformId;
    private String clientPlatformCode;
    private String uniqueCode;
    private String serverPlatformCode;
    private String serverPlatformName;
}
