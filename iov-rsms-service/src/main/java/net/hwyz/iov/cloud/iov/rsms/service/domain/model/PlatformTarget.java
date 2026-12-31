package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 PlatformTarget.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlatformTarget {

    private Long id;
    private String targetId;
    private String platformRole;
    private String platformType;
    private String name;
    private String code;
    private String regionCode;
    private String protocolVersion;
    private String endpointUrl;
    private String connectionParams;
    private String networkParams;
    private String securityParams;
    private String credentialRef;
    private String username;
    private String vehicleScope;
    private String messageMapping;
    private String accessStatus;
    private Boolean enabled;
    private Instant lastTestTime;
    private Boolean lastTestSuccess;
    private String lastTestMessage;
    private Instant lastConnectedTime;
    private Instant certExpireTime;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean deleted;
    private Boolean credentialConfigured;
    private String credentialMasked;
}
