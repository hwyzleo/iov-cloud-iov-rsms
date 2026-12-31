package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 解析/校验发现的问题（不静默丢弃原始记录）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ValidationIssue {
    private String type;
    private String severity;
    private String errorCode;
    private String fieldName;
    private String rawValue;
    private String detail;
}
