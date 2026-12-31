package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 ResendTask.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ResendTask {

    private Long id;
    private String taskId;
    private String vin;
    private Instant startTime;
    private Instant endTime;
    private String messageIds;
    private String targetIds;
    private String reason;
    private String status;
    private Integer totalCount;
    private Integer successCount;
    private Integer failedCount;
    private Integer sentCount;
    private Integer notResendableCount;
    private String operator;
    private Instant createdAt;
    private Instant startedAt;
    private Instant finishedAt;
    private String lastError;
    private String traceId;
    private Instant createTime;
    private Instant updateTime;
}
