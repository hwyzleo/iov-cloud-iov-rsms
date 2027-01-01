package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.IngestResult;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.MessageValidator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ParsedJsonBuilder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.RoutingService;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

@DisplayName("车辆运行状态更新隔离配置乐观锁 row_version（高频上报不推进版本/不覆盖配置）")
class VehicleRuntimeVersionTest {

    private static final String VIN2 = "LVGBY23E3LG000002";

    private IngestionService ingestion(VehicleRepository vehicleRepository, VehicleSessionService sessionService) {
        InMemoryRsmsRepositories.ServerPlatformRepo serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        InMemoryRsmsRepositories.ClientPlatformRepo clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        InMemoryRsmsRepositories.Message messageRepo = new InMemoryRsmsRepositories.Message();
        InMemoryRsmsRepositories.Delivery deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        InMemoryRsmsRepositories.Alarm alarmRepo = new InMemoryRsmsRepositories.Alarm();
        DeliveryService deliveryService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo,
                new PlatformAdapterRegistry(List.of(new SimulatedPlatformAdapter())));
        AlarmService alarmService = new AlarmService(alarmRepo, messageRepo);
        return new IngestionService(messageRepo, vehicleRepository, clientRepo, serverRepo, new MessageValidator(),
                new ParsedJsonBuilder(), new RoutingService(), deliveryService, alarmService, null, sessionService);
    }

    private VehicleAccess admittedVehicle(int rowVersion, String lastStatus) {
        return VehicleAccess.builder()
                .vin(VIN2).modelCode("MODEL_X").powerType("PURE_ELECTRIC").terminalId("T1")
                .enterpriseCode("ENT1").regionCode("310000").protocolVersion("2025").accessStatus("APPROVED")
                .effectiveFrom(TIME.minusSeconds(3600))
                .lastReportStatus(lastStatus).abnormalReason("OLD_REASON")
                .rowVersion(rowVersion).deleted(false).build();
    }

    private byte[] simpleRealtime(Instant time, int speedRaw) {
        byte[] body = b().u8(0x01).u8(0x03).u8(0x01).u16(speedRaw).u32(100000).u16(3000).u16(30000)
                .u8(80).u8(1).u8(0x2E).u16(5000).build();
        return wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, b().time(time).raw(item(0x01, body)).build());
    }

    @Test
    @DisplayName("高频成功报文：仅调用 updateRuntimeStatus，不调用 updateVehicle，rowVersion 不变，ONLINE/清空异常/最新采样保持不变")
    void ingestionSuccessUpdatesRuntimeOnlyAndKeepsRowVersion() {
        InMemoryRsmsRepositories.Vehicle spyRepo = spy(new InMemoryRsmsRepositories.Vehicle());
        spyRepo.insertVehicle(admittedVehicle(10367, "NEVER"));
        IngestionService service = ingestion(spyRepo, null);
        Instant first = TIME.plusSeconds(1);
        IngestResult result = service.ingestRaw(simpleRealtime(TIME, 1000), "trace-1", null, "dev-1", first);
        assertEquals(ValidationStatus.VALID, result.getValidationStatus());
        // 再连续上报多条，模拟高频上报
        for (int i = 1; i <= 20; i++) {
            Instant at = TIME.plusSeconds(10L * i);
            IngestResult r = service.ingestRaw(simpleRealtime(at, 1000 + i), "trace-" + i, null, "dev-1", at);
            assertEquals(ValidationStatus.VALID, r.getValidationStatus());
            assertEquals(0, r.getDeliveries().size());
        }

        ArgumentCaptor<VehicleAccess> captor = ArgumentCaptor.forClass(VehicleAccess.class);
        verify(spyRepo, times(21)).updateRuntimeStatus(captor.capture());
        verify(spyRepo, never()).updateVehicle(any(), anyInt());
        for (VehicleAccess captured : captor.getAllValues()) {
            assertEquals(10367, captured.getRowVersion(), "运行状态更新不得修改对象 rowVersion");
        }

        VehicleAccess stored = spyRepo.findByVin(VIN2).orElseThrow();
        assertEquals(10367, stored.getRowVersion(), "运行状态更新不得推进数据库 row_version");
        assertEquals("ONLINE", stored.getLastReportStatus());
        assertNull(stored.getAbnormalReason(), "ONLINE 应清空 abnormal_reason");
        assertEquals(TIME.plusSeconds(200), stored.getLastSamplingTime());
        assertEquals(TIME.plusSeconds(200), stored.getLastReceiveTime());
        assertNotNull(stored.getLastMessageId());
        assertNotNull(stored.getUpdateTime());
        // 配置列不被运行状态更新改动
        assertEquals("MODEL_X", stored.getModelCode());
        assertEquals("310000", stored.getRegionCode());
        assertEquals("APPROVED", stored.getAccessStatus());
        assertEquals("2025", stored.getProtocolVersion());
    }

    @Test
    @DisplayName("非法报文：仍走 updateRuntimeStatus（不调用 updateVehicle），rowVersion 不变，设置 ABNORMAL 且不推进采样")
    void ingestionInvalidUpdatesRuntimeOnlyAndKeepsRowVersion() {
        InMemoryRsmsRepositories.Vehicle spyRepo = spy(new InMemoryRsmsRepositories.Vehicle());
        spyRepo.insertVehicle(admittedVehicle(10367, "ONLINE"));
        spyRepo.findByVin(VIN2).orElseThrow().setAbnormalReason(null);
        IngestionService service = ingestion(spyRepo, null);

        byte[] bad = HexUtils.fromHex("242402fe4c56474259323345334c473030303030320100531906010c00000101030104d2000186a00bb8753050012e1388050001073d8aa401dc89c006020000000201112233440000000101020701010bb8753000020ce40ce908010100024142ff010002aabb0002ccdda9");
        bad[bad.length - 1] ^= 0x01;
        IngestResult result = service.ingestRaw(bad, "trace-bad", null, "dev-1", TIME.plusSeconds(1));
        assertEquals(ValidationStatus.INVALID, result.getValidationStatus());

        ArgumentCaptor<VehicleAccess> captor = ArgumentCaptor.forClass(VehicleAccess.class);
        verify(spyRepo).updateRuntimeStatus(captor.capture());
        verify(spyRepo, never()).updateVehicle(any(), anyInt());
        assertEquals(10367, captor.getValue().getRowVersion());

        VehicleAccess stored = spyRepo.findByVin(VIN2).orElseThrow();
        assertEquals(10367, stored.getRowVersion());
        assertEquals("ABNORMAL", stored.getLastReportStatus());
        assertNotNull(stored.getAbnormalReason());
        assertNull(stored.getLastSamplingTime(), "非法报文不推进最新有效采样");
        assertNull(stored.getLastMessageId(), "非法报文不覆盖最新报文");
        assertEquals("MODEL_X", stored.getModelCode());
        assertEquals(10367, stored.getRowVersion());
    }

    @Test
    @DisplayName("并发/乐观锁：runtime 更新不推进 rowVersion；配置更新原版本成功后 +1；同版本第二个配置更新抛 610003；配置保存不覆盖 runtime")
    void runtimeDoesNotAffectConfigOptimisticLock() {
        InMemoryRsmsRepositories.Vehicle repo = new InMemoryRsmsRepositories.Vehicle();
        InMemoryRsmsRepositories.Audit auditRepo = new InMemoryRsmsRepositories.Audit();
        AuditService auditService = new AuditService(auditRepo);
        VehicleSessionService sessionService = new VehicleSessionService(repo, auditService);
        VehicleAppService appService = new VehicleAppService(repo, new InMemoryRsmsRepositories.ClientPlatformRepo(),
                new InMemoryRsmsRepositories.ServerPlatformRepo(), new InMemoryRsmsRepositories.Message(),
                sessionService, auditService);
        repo.insertVehicle(admittedVehicle(10367, "NEVER"));

        // 任意频率运行状态更新（模拟持续上报）不改变 row_version，也不改配置列
        Instant latestReceive = TIME.plusSeconds(3600);
        for (int i = 0; i < 100; i++) {
            VehicleAccess runtime = copy(repo.findByVin(VIN2).orElseThrow());
            Instant at = TIME.plusSeconds(i);
            runtime.setLastReceiveTime(at);
            runtime.setLastSamplingTime(at);
            runtime.setLastMessageId("MSG_" + i);
            runtime.setLastReportStatus("ONLINE");
            runtime.setAbnormalReason(null);
            runtime.setUpdateTime(at);
            assertEquals(1, repo.updateRuntimeStatus(runtime));
        }
        VehicleAccess afterRuntime = repo.findByVin(VIN2).orElseThrow();
        assertEquals(10367, afterRuntime.getRowVersion());
        assertEquals("MSG_99", afterRuntime.getLastMessageId());
        assertEquals("MODEL_X", afterRuntime.getModelCode());

        // 管理员用当前 rowVersion 编辑配置成功，row_version + 1，运行状态字段保留
        VehicleCommand edit1 = new VehicleCommand();
        edit1.setModelCode("MODEL_NEW");
        edit1.setRowVersion(10367);
        VehicleDetail updated = appService.update(VIN2, edit1, "admin1");
        assertEquals(10368, updated.getVehicle().getRowVersion());
        assertEquals("MODEL_NEW", updated.getVehicle().getModelCode());
        assertEquals("ONLINE", updated.getVehicle().getLastReportStatus());
        assertEquals("MSG_99", updated.getVehicle().getLastMessageId());
        assertEquals(TIME.plusSeconds(99), updated.getVehicle().getLastSamplingTime());

        // 两个管理员用同一 rowVersion 并发编辑：第二个仍版本冲突 610003
        VehicleCommand staleEdit = new VehicleCommand();
        staleEdit.setModelCode("MODEL_STALE");
        staleEdit.setRowVersion(10367);
        RsmsException conflict = assertThrows(RsmsException.class,
                () -> appService.update(VIN2, staleEdit, "admin2"));
        assertEquals(RsmsErrorCode.CONFLICT, conflict.getErrorCode());
        assertEquals("610003", conflict.getErrorCode().getCode());
        VehicleAccess afterConflict = repo.findByVin(VIN2).orElseThrow();
        assertEquals(10368, afterConflict.getRowVersion());
        assertEquals("MODEL_NEW", afterConflict.getModelCode());
        assertEquals("MSG_99", afterConflict.getLastMessageId());

        // 直接仓储并发：同版本两个配置快照，第一个成功 +1，第二个影响 0 行；且配置快照中过期 runtime 不覆盖最新值
        VehicleAccess snapshot1 = copy(repo.findByVin(VIN2).orElseThrow());
        VehicleAccess snapshot2 = copy(repo.findByVin(VIN2).orElseThrow());
        snapshot1.setModelCode("MODEL_RACE_1");
        snapshot1.setLastReportStatus("STALE_STATUS");
        snapshot1.setLastMessageId("STALE_MSG");
        snapshot1.setUpdateTime(latestReceive);
        snapshot2.setModelCode("MODEL_RACE_2");
        snapshot2.setLastReportStatus("STALE_2");
        snapshot2.setLastMessageId("STALE_MSG_2");
        assertEquals(1, repo.updateVehicle(snapshot1, 10368));
        assertEquals(0, repo.updateVehicle(snapshot2, 10368));
        VehicleAccess afterRace = repo.findByVin(VIN2).orElseThrow();
        assertEquals(10369, afterRace.getRowVersion());
        assertEquals("MODEL_RACE_1", afterRace.getModelCode());
        assertEquals("ONLINE", afterRace.getLastReportStatus(), "配置更新不得写回 stale 运行状态");
        assertEquals("MSG_99", afterRace.getLastMessageId(), "配置更新不得写回 stale 运行状态");
        assertEquals(TIME.plusSeconds(99), afterRace.getLastSamplingTime());
    }

    private VehicleAccess copy(VehicleAccess source) {
        VehicleAccess target = new VehicleAccess();
        org.springframework.beans.BeanUtils.copyProperties(source, target);
        return target;
    }
}
