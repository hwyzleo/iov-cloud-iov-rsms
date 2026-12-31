package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 ClientPlatformLoginHistory。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPlatformLoginHistory {
    private Long id;
    private Long clientPlatformId;
    private String username;
    private String hostname;
    private Instant loginTime;
    private Integer loginSn;
    private Integer loginResult;
    private Integer failureReason;
    private Integer failureCount;
    private Instant logoutTime;
    private String description;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
