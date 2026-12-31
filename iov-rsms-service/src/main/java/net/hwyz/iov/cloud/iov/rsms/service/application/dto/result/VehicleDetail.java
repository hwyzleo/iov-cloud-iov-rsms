package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleSessionService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class VehicleDetail {
    private VehicleAccess vehicle;
    @Builder.Default
    private List<VehicleTargetDetail> targets = new ArrayList<>();
    @Builder.Default
    private List<VehicleHistory> history = new ArrayList<>();
    private VehicleSessionService.VehicleSession session;
}
