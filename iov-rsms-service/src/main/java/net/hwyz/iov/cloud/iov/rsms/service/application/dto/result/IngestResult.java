package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class IngestResult {
    private boolean accepted;
    private boolean duplicate;
    private GbMessage message;
    private ValidationStatus validationStatus;
    private String errorCode;
    private String errorMessage;
    @Builder.Default
    private List<MessageAnomaly> anomalies = new ArrayList<>();
    @Builder.Default
    private List<TargetDelivery> deliveries = new ArrayList<>();
    @Builder.Default
    private List<AlarmEvent> alarms = new ArrayList<>();
    @Builder.Default
    private List<MonitoringWindow> monitoringWindows = new ArrayList<>();
}
