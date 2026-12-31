package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 车辆会话/在线状态（接入通道会话注册表）：登入/登出/心跳/实时维护在线状态；
 * 同 VIN 新会话踢旧并记录审计/诊断；心跳超时离线；失败计数。
 * 条款：GB/T 32960.3-2025 附录B B.2.6 心跳、B.2.7 连接断开（同一身份车辆建立新连接断开原连接/心跳超时）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VehicleSessionService {

    private final VehicleRepository vehicleRepository;
    private final AuditService auditService;

    @Value("${rsms.vehicle.session-heartbeat-timeout-ms:180000}")
    private long heartbeatTimeoutMs = 180000L;

    private final Map<String, VehicleSession> sessions = new ConcurrentHashMap<>();

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class VehicleSession {
        private String vin;
        private String sessionId;
        private String deviceId;
        private String traceId;
        private String status;
        private Instant connectedAt;
        private Instant lastHeartbeatAt;
        private Instant lastMessageAt;
        private Instant lastLoginAt;
        private Instant lastLogoutAt;
        private Integer failureCount;
        private Integer kickedCount;
        private String lastMessageType;
        private String lastMessageId;
    }

    public synchronized VehicleSession onLogin(String vin, String deviceId, String traceId, String messageId, Instant now) {
        Instant at = now == null ? Instant.now() : now;
        VehicleSession old = sessions.get(vin);
        int kicked = 0;
        if (old != null) {
            kicked = old.getKickedCount() == null ? 0 : old.getKickedCount();
            if ("ONLINE".equals(old.getStatus())) {
                kicked++;
                auditService.success(deviceId, "VEHICLE_SESSION_KICK", "VEHICLE_SESSION", vin, old, null);
            }
        }
        VehicleSession session = VehicleSession.builder()
                .vin(vin)
                .sessionId(IdGenerator.next("VS"))
                .deviceId(deviceId)
                .traceId(traceId)
                .status("ONLINE")
                .connectedAt(at)
                .lastLoginAt(at)
                .lastHeartbeatAt(at)
                .lastMessageAt(at)
                .failureCount(0)
                .kickedCount(kicked)
                .lastMessageType("LOGIN")
                .lastMessageId(messageId)
                .build();
        sessions.put(vin, session);
        updateVehicleOnline(vin, true, null, at);
        return session;
    }

    public synchronized VehicleSession onHeartbeat(String vin, String deviceId, Instant now) {
        Instant at = now == null ? Instant.now() : now;
        VehicleSession session = sessions.get(vin);
        if (session == null) {
            session = newSession(vin, deviceId);
            sessions.put(vin, session);
        }
        session.setStatus("ONLINE");
        session.setLastHeartbeatAt(at);
        session.setLastMessageAt(at);
        if (deviceId != null) session.setDeviceId(deviceId);
        updateVehicleOnline(vin, true, null, at);
        return session;
    }

    public synchronized VehicleSession onMessage(String vin, String messageType, String messageId, String deviceId,
                                                 Instant now) {
        Instant at = now == null ? Instant.now() : now;
        VehicleSession session = sessions.get(vin);
        if (session == null) {
            session = newSession(vin, deviceId);
            sessions.put(vin, session);
        }
        session.setStatus("ONLINE");
        session.setLastMessageAt(at);
        session.setLastMessageType(messageType);
        session.setLastMessageId(messageId);
        if (deviceId != null) session.setDeviceId(deviceId);
        updateVehicleOnline(vin, true, null, at);
        return session;
    }

    public synchronized VehicleSession onLogout(String vin, String deviceId, Instant now) {
        Instant at = now == null ? Instant.now() : now;
        VehicleSession session = sessions.get(vin);
        if (session == null) {
            session = newSession(vin, deviceId);
        }
        session.setStatus("OFFLINE");
        session.setLastLogoutAt(at);
        session.setLastMessageType("LOGOUT");
        session.setLastHeartbeatAt(at);
        sessions.put(vin, session);
        updateVehicleOnline(vin, false, null, at);
        return session;
    }

    public synchronized void onFailure(String vin, String reason) {
        if (vin == null) return;
        VehicleSession session = sessions.get(vin);
        if (session == null) {
            session = newSession(vin, null);
            sessions.put(vin, session);
        }
        session.setFailureCount((session.getFailureCount() == null ? 0 : session.getFailureCount()) + 1);
        session.setLastMessageType("FAILURE:" + (reason == null ? "UNKNOWN" : reason));
        VehicleAccess vehicle = vehicleRepository.findByVin(vin).orElse(null);
        if (vehicle != null) {
            vehicle.setLastReportStatus("ABNORMAL");
            vehicle.setAbnormalReason(reason == null ? "会话处理失败" : reason);
            vehicle.setUpdateTime(Instant.now());
            vehicleRepository.updateVehicle(vehicle, vehicle.getRowVersion() == null ? 1 : vehicle.getRowVersion());
        }
    }

    public VehicleSession get(String vin) {
        return vin == null ? null : sessions.get(vin);
    }

    public List<VehicleSession> list() {
        List<VehicleSession> list = new ArrayList<>(sessions.values());
        list.sort(Comparator.comparing(VehicleSession::getVin, Comparator.nullsLast(String::compareTo)));
        return list;
    }

    /** 心跳超时检查：超时标记 OFFLINE 并记录诊断/车辆上报状态。 */
    public synchronized List<VehicleSession> checkTimeouts(Instant now) {
        Instant at = now == null ? Instant.now() : now;
        List<VehicleSession> timedOut = new ArrayList<>();
        for (VehicleSession session : sessions.values()) {
            if (!"ONLINE".equals(session.getStatus())) continue;
            Instant last = session.getLastHeartbeatAt() != null ? session.getLastHeartbeatAt()
                    : session.getLastMessageAt();
            if (last != null && last.plusMillis(heartbeatTimeoutMs).isBefore(at)) {
                session.setStatus("OFFLINE");
                session.setFailureCount((session.getFailureCount() == null ? 0 : session.getFailureCount()) + 1);
                updateVehicleOnline(session.getVin(), false, "HEARTBEAT_TIMEOUT", at);
                timedOut.add(session);
            }
        }
        return timedOut;
    }

    public long getHeartbeatTimeoutMs() {
        return heartbeatTimeoutMs;
    }

    private VehicleSession newSession(String vin, String deviceId) {
        Instant now = Instant.now();
        return VehicleSession.builder()
                .vin(vin)
                .sessionId(IdGenerator.next("VS"))
                .deviceId(deviceId)
                .status("OFFLINE")
                .connectedAt(now)
                .lastMessageAt(now)
                .failureCount(0)
                .kickedCount(0)
                .build();
    }

    private void updateVehicleOnline(String vin, boolean online, String abnormalReason, Instant at) {
        if (vin == null) return;
        VehicleAccess vehicle = vehicleRepository.findByVin(vin).orElse(null);
        if (vehicle == null) return;
        vehicle.setLastReceiveTime(at);
        vehicle.setLastReportStatus(online ? "ONLINE" : "OFFLINE");
        if (abnormalReason != null) vehicle.setAbnormalReason(abnormalReason);
        else if (online) vehicle.setAbnormalReason(null);
        vehicle.setUpdateTime(at);
        int version = vehicle.getRowVersion() == null ? 1 : vehicle.getRowVersion();
        vehicleRepository.updateVehicle(vehicle, version);
    }
}
