package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 车辆关联目标（客户端平台实例 + 绑定服务端平台信息，共享契约 §2）。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleTargetDetail {
    private Long clientPlatformId;
    private String clientPlatformCode;
    private String uniqueCode;
    private String serverPlatformCode;
    private String serverPlatformName;
    private String protocolVersion;
    private String accessStatus;
    private Boolean active;
    private Boolean enabled;
    private Instant effectiveFrom;
    private Instant effectiveTo;
    private String targetId;
}
