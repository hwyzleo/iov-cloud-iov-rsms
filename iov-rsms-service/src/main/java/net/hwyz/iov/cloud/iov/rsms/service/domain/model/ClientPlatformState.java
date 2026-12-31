package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 ClientPlatformState。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPlatformState {
    private Long id;
    private Long clientPlatformId;
    private String state;
    private String sessionId;
    private String remoteAddress;
    private Instant connectedAt;
    private Instant lastHeartbeatAt;
    private Integer lastLoginSn;
    private Integer failureCount;
    private Instant nextRetryAt;
    private String lastError;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
