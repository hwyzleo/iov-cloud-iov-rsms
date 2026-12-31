package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 MonitoringSample.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MonitoringSample {

    private Long id;
    private String windowId;
    private String vin;
    private String messageId;
    private Instant samplingTime;
    private Long intervalMs;
    private String batteryDataJson;
    private String temperatureDataJson;
    private Integer alarmLevel;
    private Instant createTime;
    private Instant updateTime;
}
