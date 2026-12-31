package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 ClientPlatformCmd。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPlatformCmd {
    private Long id;
    private String commandId;
    private Long clientPlatformId;
    private String cmdType;
    private String payload;
    private String status;
    private Instant sentAt;
    private Instant ackAt;
    private Integer retryCount;
    private String error;
    private String traceId;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
