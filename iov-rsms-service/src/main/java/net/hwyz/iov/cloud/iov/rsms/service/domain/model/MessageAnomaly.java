package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 MessageAnomaly.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageAnomaly {

    private Long id;
    private String anomalyId;
    private String messageId;
    private String vin;
    private String protocolVersion;
    private String anomalyType;
    private String severity;
    private String errorCode;
    private String fieldName;
    private String rawValue;
    private String detail;
    private byte[] rawPayload;
    private String rawHex;
    private String traceId;
    private String handlingStatus;
    private Instant receiveTime;
    private Instant createTime;
    private Instant updateTime;
}
