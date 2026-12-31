package net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd;

import lombok.Data;

@Data
public class ReportItemCommand {
    private String itemCategory;
    private String itemType;
    private String itemCode;
    private Integer totalDataCount;
    private Integer errorDataCount;
    private Integer totalVehicleCount;
    private Integer errorVehicleCount;
    private String description;
}
