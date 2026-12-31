package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPlatformSessionView {
    private Long clientPlatformId;
    private String state;
    private String sessionId;
    private String remoteAddress;
    private Instant connectedAt;
    private Instant lastHeartbeatAt;
    private Integer lastLoginSn;
    private Integer failureCount;
    private Instant nextRetryAt;
    private String lastError;
    @Builder.Default
    private List<ClientPlatformCmd> commands = new ArrayList<>();
}
