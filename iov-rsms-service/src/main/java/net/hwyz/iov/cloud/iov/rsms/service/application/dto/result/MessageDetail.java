package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;

import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MessageDetail {
    private GbMessage message;
    @Builder.Default
    private List<MessageAnomaly> anomalies = new ArrayList<>();
    @Builder.Default
    private List<TargetDelivery> deliveries = new ArrayList<>();
    @Builder.Default
    private List<ResendTask> resendTasks = new ArrayList<>();
}
