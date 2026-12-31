package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

import java.time.Instant;

@Data
public class AlarmQuery {
    private String vin;
    private Integer level;
    private String alarmType;
    private Instant occurStart;
    private Instant occurEnd;
    private Instant clearStart;
    private Instant clearEnd;
    private String deliveryStatus;
    private Boolean handled;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
