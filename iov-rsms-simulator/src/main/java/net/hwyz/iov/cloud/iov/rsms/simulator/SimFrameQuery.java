package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.Data;

import java.time.Instant;

@Data
public class SimFrameQuery {
    private String vin;
    private String messageType;
    private String protocolVersion;
    private String validationStatus;
    private String sourceIp;
    private Instant startTime;
    private Instant endTime;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
