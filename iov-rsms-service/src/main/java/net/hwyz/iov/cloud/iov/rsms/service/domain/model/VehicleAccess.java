package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 VehicleAccess.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleAccess {

    private Long id;
    private String vin;
    private String modelCode;
    private String powerType;
    private String terminalId;
    private String enterpriseCode;
    private String regionCode;
    private String protocolVersion;
    private String accessStatus;
    private Instant effectiveFrom;
    private Instant effectiveTo;
    private String lastReportStatus;
    private Instant lastSamplingTime;
    private Instant lastReceiveTime;
    private String lastMessageId;
    private Instant lastForwardTime;
    private Instant lastAckTime;
    private String abnormalReason;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean deleted;
}
