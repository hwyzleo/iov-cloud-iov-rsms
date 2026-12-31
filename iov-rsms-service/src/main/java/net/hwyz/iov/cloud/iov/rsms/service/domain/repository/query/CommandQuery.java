package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class CommandQuery {
    private Long clientPlatformId;
    private String status;
    private String cmdType;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
