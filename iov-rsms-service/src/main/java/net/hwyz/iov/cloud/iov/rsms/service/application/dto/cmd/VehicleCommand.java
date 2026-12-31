package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
public class VehicleCommand {
    @NotBlank(message = "vin 不能为空")
    private String vin;
    private String modelCode;
    private String powerType;
    private String terminalId;
    private String enterpriseCode;
    private String regionCode;
    private String protocolVersion;
    private String accessStatus;
    private Instant effectiveFrom;
    private Instant effectiveTo;
    private List<String> targetIds;
    private Integer rowVersion;
}
