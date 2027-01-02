package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ClientPlatformStateEnum;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.DeliveryStatus;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 运维总览：客户端平台连接/会话状态、服务端平台配置、上报积压、失败率、车辆离线/会话、证书到期数、补报任务统计。
 */
@Service
@RequiredArgsConstructor
public class OpsAppService {

    private final ServerPlatformRepository serverPlatformRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ClientPlatformStateRepository stateRepository;
    private final VehicleRepository vehicleRepository;
    private final DeliveryRepository deliveryRepository;
    private final ResendRepository resendRepository;
    private final MessageRepository messageRepository;
    private final VehicleSessionService vehicleSessionService;
    private final OpsProperties opsProperties;
    private final ServerPlatformRuntimeResolver serverPlatformRuntimeResolver;

    public Map<String, Object> overview() {
        Instant now = Instant.now();
        List<ClientPlatform> clients = clientPlatformRepository.listAll();
        List<ServerPlatform> servers = serverPlatformRepository.list(new ServerPlatformQuery());
        Map<String, ServerPlatform> serverByCode = new LinkedHashMap<>();
        for (ServerPlatform s : servers) serverByCode.put(s.getCode(), s);
        Map<Long, ClientPlatformState> states = new LinkedHashMap<>();
        for (ClientPlatformState state : stateRepository.listAll()) states.put(state.getClientPlatformId(), state);

        long connected = 0;
        List<Map<String, Object>> platformViews = new ArrayList<>();
        Instant certThreshold = now.plus(Duration.ofDays(opsProperties.getCertificateExpiryDays()));
        long certExpiring = 0L;
        for (ClientPlatform c : clients) {
            ClientPlatformState state = states.get(c.getId());
            boolean isConnected = state != null && ClientPlatformStateEnum.LOGGED_IN.name().equals(state.getState());
            if (isConnected) connected++;
            ServerPlatform server = serverByCode.get(c.getServerPlatformCode());
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("clientPlatformId", c.getId() == null ? null : String.valueOf(c.getId()));
            view.put("targetId", String.valueOf(c.getId()));
            view.put("uniqueCode", c.getUniqueCode());
            view.put("name", c.getHostname() != null ? c.getHostname() : c.getUniqueCode());
            view.put("serverPlatformCode", c.getServerPlatformCode());
            view.put("serverPlatformName", server == null ? null : server.getName());
            view.put("enable", c.getEnable());
            view.put("accessStatus", c.getAccessStatus());
            view.put("sessionState", state == null ? ClientPlatformStateEnum.UNKNOWN.name() : state.getState());
            view.put("remoteAddress", state == null ? null : state.getRemoteAddress());
            view.put("lastConnectedTime", state == null ? c.getLastConnectedTime() : state.getConnectedAt());
            view.put("lastHeartbeatAt", state == null ? null : state.getLastHeartbeatAt());
            view.put("lastTestSuccess", c.getLastTestSuccess());
            view.put("lastTestMessage", c.getLastTestMessage());
            view.put("lastError", state == null ? null : state.getLastError());
            platformViews.add(view);
            if (c.getCertExpireTime() != null && !c.getCertExpireTime().isAfter(certThreshold)) certExpiring++;
        }
        for (ServerPlatform s : servers) {
            if (s.getCertExpireTime() != null && !s.getCertExpireTime().isAfter(certThreshold)) certExpiring++;
        }
        Map<String, Object> conn = new LinkedHashMap<>();
        conn.put("total", clients.size());
        conn.put("connected", connected);
        conn.put("disconnected", clients.size() - connected);
        conn.put("platforms", platformViews);

        long backlog = deliveryRepository.countByStatusIn(List.of(DeliveryStatus.PENDING.name(),
                DeliveryStatus.SENDING.name(), DeliveryStatus.UNKNOWN.name(), DeliveryStatus.FAILED.name()));
        long totalDeliveries = deliveryRepository.countAll();
        long failedDeliveries = deliveryRepository.countByStatusIn(List.of(DeliveryStatus.FAILED.name(),
                DeliveryStatus.REJECTED.name()));
        double failureRate = totalDeliveries == 0 ? 0.0
                : Math.round((double) failedDeliveries / totalDeliveries * 10000.0) / 10000.0;

        List<VehicleAccess> vehicles = vehicleRepository.listVehicles(new VehicleQuery());
        Instant offlineBefore = now.minus(Duration.ofMinutes(opsProperties.getVehicleOfflineMinutes()));
        long offlineVehicles = vehicles.stream().filter(v -> v.getLastReceiveTime() == null
                || v.getLastReceiveTime().isBefore(offlineBefore)).count();

        List<ResendTask> tasks = resendRepository.listAllTasks();
        Map<String, Object> resendStats = new LinkedHashMap<>();
        resendStats.put("total", tasks.size());
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (ResendTask task : tasks) {
            byStatus.merge(task.getStatus() == null ? "UNKNOWN" : task.getStatus(), 1L, Long::sum);
        }
        resendStats.put("byStatus", byStatus);
        resendStats.put("pending", byStatus.getOrDefault("PENDING", 0L));
        resendStats.put("running", byStatus.getOrDefault("RUNNING", 0L));
        resendStats.put("completed", byStatus.getOrDefault("COMPLETED", 0L));
        resendStats.put("partialSuccess", byStatus.getOrDefault("PARTIAL_SUCCESS", 0L));
        resendStats.put("failed", byStatus.getOrDefault("FAILED", 0L));
        resendStats.put("noResendable", byStatus.getOrDefault("NO_RESENDABLE", 0L));

        Map<String, Object> overview = new LinkedHashMap<>();
        overview.put("generatedAt", now);
        overview.put("platformConnectionStatus", conn);
        overview.put("serverPlatforms", servers.stream().map(s -> {
            ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = serverPlatformRuntimeResolver.resolve(s, states);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId() == null ? null : String.valueOf(s.getId()));
            m.put("code", s.getCode());
            m.put("name", s.getName());
            m.put("type", s.getType());
            m.put("protocol", s.getProtocol());
            m.put("enabled", s.getEnabled());
            m.put("runState", snapshot.runState());
            m.put("connectionCount", snapshot.connectionCount());
            m.put("lastConnectedTime", snapshot.lastConnectedTime());
            m.put("diagnostics", snapshot.diagnostics());
            return m;
        }).toList());
        overview.put("vehicleSessions", vehicleSessionService.list());
        overview.put("reportBacklog", backlog);
        overview.put("failureRate", failureRate);
        overview.put("totalDeliveries", totalDeliveries);
        overview.put("failedDeliveries", failedDeliveries);
        overview.put("offlineVehicleCount", offlineVehicles);
        overview.put("totalVehicles", vehicles.size());
        overview.put("certificateExpiringCount", certExpiring);
        overview.put("resendTaskStats", resendStats);
        overview.put("messageCount", messageRepository.countMessages());
        overview.put("anomalyCount", messageRepository.countAnomalies());
        overview.put("offlineThresholdMinutes", opsProperties.getVehicleOfflineMinutes());
        overview.put("certificateExpiryDays", opsProperties.getCertificateExpiryDays());
        return overview;
    }
}
