package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 AlarmHandling.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlarmHandling {

    private Long id;
    private String alarmId;
    private Boolean handled;
    private String note;
    private String operator;
    private Instant handleTime;
    private Instant createTime;
    private Instant updateTime;
}
