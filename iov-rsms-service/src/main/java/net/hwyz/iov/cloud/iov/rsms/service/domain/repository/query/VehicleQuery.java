package net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query;

import lombok.Data;

@Data
public class VehicleQuery {
    private String vin;
    private String modelCode;
    private String terminalId;
    private String regionCode;
    private String accessStatus;
    private String reportStatus;
    private Integer pageNum = 1;
    private Integer pageSize = 20;
}
