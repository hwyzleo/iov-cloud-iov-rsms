package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

import java.time.Instant;

@Data
public class MessageQuery {
    private String vin;
    private String messageType;
    private String protocolVersion;
    private Instant samplingTimeStart;
    private Instant samplingTimeEnd;
    private String targetId;
    private String deliveryStatus;
    private String errorCode;
    private String keyword;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
