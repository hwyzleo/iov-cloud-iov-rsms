package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 ServerPlatform。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ServerPlatform {
    private Long id;
    private String code;
    private String name;
    private Integer type;
    private String url;
    private Integer port;
    private String protocol;
    private Boolean readWriteSync;
    private Boolean heartbeat;
    private String description;
    private Boolean enabled;
    private String accessStatus;
    private String runState;
    private Integer connectionCount;
    private Instant lastTestTime;
    private Boolean lastTestSuccess;
    private String lastTestMessage;
    private Instant lastConnectedTime;
    private Instant certExpireTime;
    private String credentialRef;
    private String connectionParams;
    private String networkParams;
    private String securityParams;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
    private String typeName;
    private Boolean credentialConfigured;
    private String credentialMasked;
    private String diagnostics;
}
