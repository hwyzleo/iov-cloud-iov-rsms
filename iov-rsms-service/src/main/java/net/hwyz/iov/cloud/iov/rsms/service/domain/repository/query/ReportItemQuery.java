package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class ReportItemQuery {
    private String reportId;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
