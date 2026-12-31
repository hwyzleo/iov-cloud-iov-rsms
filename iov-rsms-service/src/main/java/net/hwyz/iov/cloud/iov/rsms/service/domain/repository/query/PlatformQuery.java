package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class PlatformQuery {
    private String role;
    private String keyword;
    private String regionCode;
    private Boolean enabled;
    private String accessStatus;
    private String platformType;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
