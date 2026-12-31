package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 MonitoringWindow.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MonitoringWindow {

    private Long id;
    private String windowId;
    private String vin;
    private String kind;
    private String alarmEventId;
    private Instant startTime;
    private Instant endTime;
    private Long samplingIntervalMs;
    private Integer requiredSampleCount;
    private Integer actualSampleCount;
    private Instant firstSampleTime;
    private Instant lastSampleTime;
    private Boolean coverageSatisfied;
    private String status;
    private String messageIds;
    private String triggeredByMessageId;
    private Instant createTime;
    private Instant updateTime;
}
