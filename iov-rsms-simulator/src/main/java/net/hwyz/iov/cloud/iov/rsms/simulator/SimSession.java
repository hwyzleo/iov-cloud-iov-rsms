package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimSession {
    private String sessionId;
    private String remoteAddress;
    private Instant connectedAt;
    private Instant lastActivityAt;
    private String uniqueCode;
    private String username;
    private String protocolVersion;
    private Boolean loggedIn;
    private Integer frameCount;
    private Instant logoutAt;
    private String status;
}
