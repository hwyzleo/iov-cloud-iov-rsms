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
    /** 新语义：客户端平台实例 numeric id 列表（兼容 targetIds 别名） */
    private List<String> clientPlatformIds;
    /** 兼容别名，等价于 clientPlatformIds */
    private List<String> targetIds;
    private Integer rowVersion;
}
