package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 AuditLog.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLog {

    private Long id;
    private String auditId;
    private String operator;
    private String action;
    private String objectType;
    private String objectId;
    private String beforeValue;
    private String afterValue;
    private String result;
    private String errorMessage;
    private String traceId;
    private Instant operateTime;
    private Instant createTime;
    private Instant updateTime;
}
