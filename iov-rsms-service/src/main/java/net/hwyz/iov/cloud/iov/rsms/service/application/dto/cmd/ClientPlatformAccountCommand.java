package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ClientPlatformAccountCommand {
    @NotBlank(message = "username 不能为空")
    private String username;
    /** 只写不读：密码 AES-GCM 加密存储；编辑时为空保持原值 */
    private String password;
    private Integer useLimit;
    private Boolean enable;
    private Integer sort;
    private String description;
    private Integer rowVersion;
}
