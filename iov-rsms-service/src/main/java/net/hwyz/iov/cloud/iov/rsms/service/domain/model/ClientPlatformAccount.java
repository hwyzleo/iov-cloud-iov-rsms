package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 ClientPlatformAccount。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPlatformAccount {
    private Long id;
    private Long clientPlatformId;
    private String username;
    private String password;
    private Integer useLimit;
    private Boolean enable;
    private Integer sort;
    private String description;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
    private Boolean passwordConfigured;
}
