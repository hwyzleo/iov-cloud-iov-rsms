package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class VehicleDataQuery {
    private String vin;
    private java.time.Instant startTime;
    private java.time.Instant endTime;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
