package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmHandling;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlarmDetail {
    private AlarmEvent alarm;
    @Builder.Default
    private List<AlarmHandling> handlings = new ArrayList<>();
    @Builder.Default
    private List<GbMessage> relatedMessages = new ArrayList<>();
    @Builder.Default
    private List<MonitoringWindow> monitoringWindows = new ArrayList<>();
    @Builder.Default
    private List<TargetDelivery> deliveries = new ArrayList<>();
}
