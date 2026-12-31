package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 InspectionReportItem。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InspectionReportItem {
    private Long id;
    private String reportId;
    private String itemCategory;
    private String itemType;
    private String itemCode;
    private Integer totalDataCount;
    private Integer errorDataCount;
    private Integer totalVehicleCount;
    private Integer errorVehicleCount;
    private String description;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
