package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class ClientPlatformQuery {
    private String keyword;
    private String serverPlatformCode;
    private String uniqueCode;
    private Boolean enable;
    private String accessStatus;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
