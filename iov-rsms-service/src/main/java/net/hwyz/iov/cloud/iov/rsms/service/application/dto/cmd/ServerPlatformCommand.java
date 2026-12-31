package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.Instant;

@Data
public class ServerPlatformCommand {
    @NotBlank(message = "name 不能为空")
    private String name;
    @NotBlank(message = "code 不能为空")
    private String code;
    private String type;
    private String url;
    private Integer port;
    private String protocol;
    private Boolean readWriteSync;
    private Boolean heartbeat;
    private String description;
    private Boolean enabled;
    private String accessStatus;
    private String credentialRef;
    /** 只写不读：仅写入并 AES-GCM 加密存储，响应不回显 */
    private String credentialValue;
    private String connectionParams;
    private String networkParams;
    private String securityParams;
    private Instant certExpireTime;
    private Integer rowVersion;
}
