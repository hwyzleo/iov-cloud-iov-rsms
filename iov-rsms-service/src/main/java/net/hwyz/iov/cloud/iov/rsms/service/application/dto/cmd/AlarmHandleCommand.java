package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class AlarmHandleCommand {
    @NotNull(message = "handled 不能为空")
    private Boolean handled;
    private String note;
}
