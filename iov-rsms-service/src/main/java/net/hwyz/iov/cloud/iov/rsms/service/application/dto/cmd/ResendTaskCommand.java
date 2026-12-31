package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.time.Instant;
import java.util.List;

@Data
public class ResendTaskCommand {
    @NotBlank(message = "vin 不能为空")
    private String vin;
    private List<String> messageIds;
    private Instant startTime;
    private Instant endTime;
    private List<String> targetIds;
    @NotBlank(message = "reason 不能为空")
    private String reason;
}
