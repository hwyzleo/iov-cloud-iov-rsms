package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 InspectionReport.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InspectionReport {

    private Long id;
    private String reportId;
    private String standardVersion;
    private String testObject;
    private String modelCode;
    private String environment;
    private String cases;
    private String result;
    private String evidence;
    private String defects;
    private String reportFile;
    private String reportType;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean deleted;
}
