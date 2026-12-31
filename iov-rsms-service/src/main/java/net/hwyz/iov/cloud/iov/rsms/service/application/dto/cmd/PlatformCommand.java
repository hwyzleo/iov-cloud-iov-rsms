package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.Instant;

@Data
public class PlatformCommand {
    @NotBlank(message = "name 不能为空")
    private String name;
    @NotBlank(message = "code 不能为空")
    private String code;
    private String platformType;
    private String regionCode;
    @NotBlank(message = "protocolVersion 不能为空")
    private String protocolVersion;
    private String endpointUrl;
    private String username;
    private String credentialRef;
    /** 可写但绝不回显/落日志明文 */
    private String credentialValue;
    private String vehicleScope;
    private String messageMapping;
    private Boolean enabled;
    private String accessStatus;
    private String connectionParams;
    private String networkParams;
    private String securityParams;
    private Instant certExpireTime;
    private Integer rowVersion;
}
