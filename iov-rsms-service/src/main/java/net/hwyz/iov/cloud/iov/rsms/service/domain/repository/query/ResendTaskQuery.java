package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class ResendTaskQuery {
    private String vin;
    private String status;
    private String targetId;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
