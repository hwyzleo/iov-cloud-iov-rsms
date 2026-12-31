package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 VehicleTarget.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleTarget {

    private Long id;
    private String vin;
    private String targetId;
    private Boolean active;
    private Instant effectiveFrom;
    private Instant effectiveTo;
    private String protocolVersion;
    private String accessStatus;
    private Instant createTime;
    private Instant updateTime;
}
