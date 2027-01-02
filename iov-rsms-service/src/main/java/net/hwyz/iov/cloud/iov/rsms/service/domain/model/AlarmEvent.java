package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * 领域模型 AlarmEvent.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlarmEvent {

    private Long id;
    private String alarmId;
    private String vin;
    private String alarmType;
    private Integer level;
    private Long generalFlags;
    private String faultyBits;
    private String faultCodes;
    private String status;
    private Instant occurredTime;
    private Instant clearedTime;
    private Instant lastSeenTime;
    private String beforeDataJson;
    private String afterDataJson;
    private String messageId;
    private String relatedMessageIds;
    private String deliveryStatus;
    private String ackStatus;
    private Instant ackTime;
    private Boolean handled;
    private Instant handledTime;
    private String rawAlarmJson;
    private String traceId;
    private Instant createTime;
    private Instant updateTime;
    /** 非持久化展示字段：关联投递（列表/导出/详情装配） */
    private List<TargetDelivery> deliveries;
}
