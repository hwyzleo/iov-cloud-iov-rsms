package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class ServerPlatformQuery {
    private String keyword;
    private Integer type;
    private Boolean enabled;
    private String accessStatus;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
