package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ClientPlatformCmdCommand {
    @NotBlank(message = "cmdType 不能为空")
    private String cmdType;
    private String payload;
    private String traceId;
}
