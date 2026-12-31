package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ReportCommand {
    @NotBlank(message = "standardVersion 不能为空")
    private String standardVersion;
    @NotBlank(message = "testObject 不能为空")
    private String testObject;
    private String modelCode;
    private String environment;
    private String cases;
    @NotBlank(message = "result 不能为空")
    private String result;
    private String evidence;
    private String defects;
    private String reportFile;
    @NotBlank(message = "reportType 不能为空")
    private String reportType;
}
