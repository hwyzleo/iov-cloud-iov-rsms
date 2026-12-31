package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 VehicleHistory.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleHistory {

    private Long id;
    private String vin;
    private String historyType;
    private String snapshotJson;
    private String operator;
    private Instant changedAt;
    private Instant createTime;
    private Instant updateTime;
}
