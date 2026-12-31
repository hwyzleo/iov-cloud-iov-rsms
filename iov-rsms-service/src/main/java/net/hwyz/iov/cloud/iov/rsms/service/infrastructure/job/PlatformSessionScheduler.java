package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.tcp.TcpPlatformClientAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ClientPlatformSessionService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ClientPlatformStateEnum;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * 平台间 TCP 会话维护调度：已登入客户端平台按心跳周期发送平台心跳；心跳超时标记 DISCONNECTED。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rsms.tcp.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class PlatformSessionScheduler {

    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final ClientPlatformStateRepository stateRepository;
    private final ClientPlatformSessionService sessionService;
    private final TcpPlatformClientAdapter tcpAdapter;
    private final PlatformTcpProperties properties;

    @Scheduled(fixedDelayString = "${rsms.tcp.heartbeat-check-interval-ms:30000}")
    public void maintainSessions() {
        Instant now = Instant.now();
        long timeoutMs = Math.max(properties.getHeartbeatIntervalMs() * 3, 60000L);
        for (ClientPlatformState state : stateRepository.listAll()) {
            try {
                ClientPlatform client = clientPlatformRepository.findById(state.getClientPlatformId()).orElse(null);
                if (client == null) continue;
                if (!ClientPlatformStateEnum.LOGGED_IN.name().equals(state.getState())) continue;
                ServerPlatform server = serverPlatformRepository.findByCode(client.getServerPlatformCode()).orElse(null);
                if (server == null) continue;
                Instant last = state.getLastHeartbeatAt() != null ? state.getLastHeartbeatAt() : state.getConnectedAt();
                if (last != null && last.plusMillis(timeoutMs).isBefore(now)) {
                    sessionService.stateDisconnected(client, "平台心跳超时");
                    continue;
                }
                if (last == null || last.plusMillis(properties.getHeartbeatIntervalMs()).isBefore(now)) {
                    tcpAdapter.performHeartbeat(client, server);
                }
            } catch (RuntimeException e) {
                log.warn("平台会话心跳维护异常（隔离继续）: clientPlatformId={}, error={}",
                        state.getClientPlatformId(), e.getClass().getSimpleName());
            }
        }
    }
}
