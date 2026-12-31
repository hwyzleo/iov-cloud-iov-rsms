package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class ReportQuery {
    private String standardVersion;
    private String testObject;
    private String modelCode;
    private String reportType;
    private String result;
    private String keyword;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
