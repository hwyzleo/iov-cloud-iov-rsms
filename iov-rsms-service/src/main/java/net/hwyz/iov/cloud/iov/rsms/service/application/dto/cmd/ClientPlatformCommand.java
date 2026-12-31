package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ClientPlatformCommand {
    @NotBlank(message = "serverPlatformCode 不能为空")
    private String serverPlatformCode;
    @NotBlank(message = "uniqueCode 不能为空")
    private String uniqueCode;
    private Integer collectFrequency;
    private Integer reportFrequency;
    private Integer encryptType;
    /** 只写不读：编辑时为空保持原值；AES-GCM 加密存储，响应仅 encryptKeyConfigured/encryptKeyMasked */
    private String encryptKey;
    private Boolean enable;
    private String hostname;
    private String description;
    private String vehicleScope;
    private String messageMapping;
    private String accessStatus;
    private Integer rowVersion;
}
