package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.DeliveryStatus;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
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
 * 运维总览：平台连接状态、上报积压、失败率、车辆离线数、证书到期数、补报任务统计。
 */
@Service
@RequiredArgsConstructor
public class OpsAppService {

    private final PlatformRepository platformRepository;
    private final VehicleRepository vehicleRepository;
    private final DeliveryRepository deliveryRepository;
    private final ResendRepository resendRepository;
    private final MessageRepository messageRepository;
    private final OpsProperties opsProperties;

    public Map<String, Object> overview() {
        Instant now = Instant.now();
        List<PlatformTarget> platforms = platformRepository.listAllPlatforms();
        long connected = platforms.stream().filter(p -> Boolean.TRUE.equals(p.getLastTestSuccess())
                || p.getLastConnectedTime() != null).count();
        List<Map<String, Object>> platformViews = new ArrayList<>();
        long certExpiring = 0L;
        Instant certThreshold = now.plus(Duration.ofDays(opsProperties.getCertificateExpiryDays()));
        for (PlatformTarget p : platforms) {
            Map<String, Object> view = new LinkedHashMap<>();
            view.put("targetId", p.getTargetId());
            view.put("name", p.getName());
            view.put("code", p.getCode());
            view.put("platformRole", p.getPlatformRole());
            view.put("platformType", p.getPlatformType());
            view.put("enabled", p.getEnabled());
            view.put("accessStatus", p.getAccessStatus());
            view.put("lastConnectedTime", p.getLastConnectedTime());
            view.put("lastTestSuccess", p.getLastTestSuccess());
            view.put("lastTestMessage", p.getLastTestMessage());
            platformViews.add(view);
            if (p.getCertExpireTime() != null && !p.getCertExpireTime().isAfter(certThreshold)) {
                certExpiring++;
            }
        }
        Map<String, Object> conn = new LinkedHashMap<>();
        conn.put("total", platforms.size());
        conn.put("connected", connected);
        conn.put("disconnected", platforms.size() - connected);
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
