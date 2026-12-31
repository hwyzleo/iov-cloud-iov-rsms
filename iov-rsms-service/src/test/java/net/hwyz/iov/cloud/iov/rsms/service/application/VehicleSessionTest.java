package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.IngestResult;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.MessageValidator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ParsedJsonBuilder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.RoutingService;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("P0 车辆会话状态（同 VIN 踢旧/心跳超时/失败计数/审计）与 Ingestion 集成")
class VehicleSessionTest {

    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private VehicleSessionService sessionService;

    @BeforeEach
    void setUp() {
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        sessionService = new VehicleSessionService(vehicleRepo, new AuditService(auditRepo));
        vehicleRepo.insertVehicle(VehicleAccess.builder().vin(VIN2).accessStatus("APPROVED").protocolVersion("2025")
                .lastReportStatus("NEVER").rowVersion(1).deleted(false).build());
    }

    @Test
    @DisplayName("登入/同 VIN 新会话踢旧并记录审计/心跳/登出/超时离线/失败计数")
    void sessionLifecycle() {
        Instant t0 = Instant.now();
        VehicleSessionService.VehicleSession first = sessionService.onLogin(VIN2, "dev-1", "trace-1", "M1", t0);
        assertEquals("ONLINE", first.getStatus());
        assertNotNull(first.getSessionId());
        assertEquals("ONLINE", vehicleRepo.findByVin(VIN2).orElseThrow().getLastReportStatus());

        VehicleSessionService.VehicleSession second = sessionService.onLogin(VIN2, "dev-2", "trace-2", "M2", t0.plusSeconds(5));
        assertNotEquals(first.getSessionId(), second.getSessionId());
        assertEquals(1, second.getKickedCount());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "VEHICLE_SESSION_KICK".equals(l.getAction())
                && VIN2.equals(l.getObjectId())));
        assertEquals(second.getSessionId(), sessionService.get(VIN2).getSessionId());

        sessionService.onHeartbeat(VIN2, "dev-2", t0.plusSeconds(10));
        assertEquals(t0.plusSeconds(10), sessionService.get(VIN2).getLastHeartbeatAt());
        sessionService.onMessage(VIN2, "REALTIME", "M3", "dev-2", t0.plusSeconds(20));
        assertEquals("REALTIME", sessionService.get(VIN2).getLastMessageType());

        // 心跳超时 -> OFFLINE + 车辆状态/诊断
        List<VehicleSessionService.VehicleSession> timedOut = sessionService.checkTimeouts(
                t0.plusSeconds(20).plusMillis(sessionService.getHeartbeatTimeoutMs() + 1000));
        assertEquals(1, timedOut.size());
        assertEquals("OFFLINE", sessionService.get(VIN2).getStatus());
        VehicleAccess vehicle = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertEquals("OFFLINE", vehicle.getLastReportStatus());
        assertEquals("HEARTBEAT_TIMEOUT", vehicle.getAbnormalReason());

        sessionService.onLogout(VIN2, "dev-2", t0.plusSeconds(200));
        assertEquals("OFFLINE", sessionService.get(VIN2).getStatus());
        assertNotNull(sessionService.get(VIN2).getLastLogoutAt());

        sessionService.onFailure(VIN2, "INVALID_BCC");
        assertEquals(2, sessionService.get(VIN2).getFailureCount(), "超时失败计数1 + 本次失败=2");
        assertEquals("ABNORMAL", vehicleRepo.findByVin(VIN2).orElseThrow().getLastReportStatus());
    }

    @Test
    @DisplayName("Ingestion 集成：车辆登入/心跳维护会话；上行调用下行应答服务；校验失败传错误码")
    void ingestionIntegration() {
        InMemoryRsmsRepositories.ServerPlatformRepo serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        InMemoryRsmsRepositories.ClientPlatformRepo clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        InMemoryRsmsRepositories.Message messageRepo = new InMemoryRsmsRepositories.Message();
        InMemoryRsmsRepositories.Delivery deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        InMemoryRsmsRepositories.Alarm alarmRepo = new InMemoryRsmsRepositories.Alarm();
        serverRepo.insert(ServerPlatform.builder().code("SRV").name("国家").type(1).url("127.0.0.1").port(32960)
                .protocol("2025").enabled(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build());
        clientRepo.insert(ClientPlatform.builder().serverPlatformCode("SRV").uniqueCode("UNIQ")
                .enable(true).accessStatus("APPROVED").vehicleScope("{\"mode\":\"ALL\"}")
                .messageMapping("{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"ACK\"}")
                .rowValid(true).rowVersion(1).build());
        DeliveryService deliveryService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo,
                new PlatformAdapterRegistry(List.of(new SimulatedPlatformAdapter())));
        AlarmService alarmService = new AlarmService(alarmRepo, messageRepo);
        VehicleDownlinkService downlinkService = mock(VehicleDownlinkService.class);
        IngestionService ingestionService = new IngestionService(messageRepo, vehicleRepo, clientRepo, serverRepo,
                new MessageValidator(), new ParsedJsonBuilder(), new RoutingService(), deliveryService, alarmService,
                downlinkService, sessionService);
        byte[] loginData = b().time(TIME).u16(1).ascii("89860412345678901234", 20).u8(0).build();
        byte[] loginFrame = Gb32960Encoder.encode(ProtocolVersion.V2025, 0x01, 0xFE, VIN2, 0x01, loginData);
        IngestResult result = ingestionService.ingestRaw(loginFrame, "trace-login", "env-1", "dev-1", TIME.plusSeconds(1));
        assertEquals("VALID", result.getValidationStatus().name());
        assertEquals("ONLINE", sessionService.get(VIN2).getStatus());
        assertEquals("LOGIN", sessionService.get(VIN2).getLastMessageType());
        verify(downlinkService).handleVehicleUplinkMessage(any(), any(), isNull());

        clearInvocations(downlinkService);
        byte[] heartbeat = Gb32960Encoder.encode(ProtocolVersion.V2025, 0x07, 0xFE, VIN2, 0x01, new byte[0]);
        IngestResult hb = ingestionService.ingestRaw(heartbeat, "trace-hb", null, "dev-1", TIME.plusSeconds(2));
        assertEquals("VALID", hb.getValidationStatus().name());
        verify(downlinkService).handleVehicleUplinkMessage(any(), any(), isNull());

        clearInvocations(downlinkService);
        byte[] bad = Gb32960Encoder.encode(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, 0x01,
                realtime2025(vehicle2025()));
        bad[bad.length - 1] ^= 0xFF;
        IngestResult invalid = ingestionService.ingestRaw(bad, "trace-bad", null, "dev-1", TIME.plusSeconds(3));
        assertEquals("INVALID", invalid.getValidationStatus().name());
        verify(downlinkService).handleVehicleUplinkMessage(any(), any(), eq("INVALID_BCC"));
        assertEquals("ABNORMAL", vehicleRepo.findByVin(VIN2).orElseThrow().getLastReportStatus());
    }
}
