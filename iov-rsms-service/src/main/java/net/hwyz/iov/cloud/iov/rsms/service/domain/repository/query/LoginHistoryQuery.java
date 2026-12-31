package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class LoginHistoryQuery {
    private Long clientPlatformId;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
