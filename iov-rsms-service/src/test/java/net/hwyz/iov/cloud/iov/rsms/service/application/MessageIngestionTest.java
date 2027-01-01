package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.IngestResult;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("接收校验/异常队列/去重幂等/乱序迟到/路由逐目标投递（端到端内存）")
class MessageIngestionTest {

    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Alarm alarmRepo;
    private IngestionService ingestionService;
    private DeliveryService deliveryService;
    private MessageValidator validator;
    private ParsedJsonBuilder parsedJsonBuilder;
    private RoutingService routingService;

    @BeforeEach
    void setUp() {
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        alarmRepo = new InMemoryRsmsRepositories.Alarm();
        PlatformAdapterRegistry registry = new PlatformAdapterRegistry(List.of(new SimulatedPlatformAdapter()));
        deliveryService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo, registry);
        routingService = new RoutingService();
        AlarmService alarmService = new AlarmService(alarmRepo, messageRepo);
        validator = new MessageValidator();
        parsedJsonBuilder = new ParsedJsonBuilder();
        ingestionService = new IngestionService(messageRepo, vehicleRepo, clientRepo, serverRepo, validator,
                parsedJsonBuilder, routingService, deliveryService, alarmService, null, null);
        vehicleRepo.insertVehicle(VehicleAccess.builder()
                .vin(VIN2).modelCode("MODEL_X").powerType("PURE_ELECTRIC").terminalId("T1")
                .enterpriseCode("ENT1").regionCode("310000").protocolVersion("2025").accessStatus("APPROVED")
                .effectiveFrom(TIME.minusSeconds(3600)).lastReportStatus("NEVER").rowVersion(1).deleted(false)
                .build());
        serverRepo.insert(ServerPlatform.builder().id(1L).code("SRV1").name("国家平台").type(1)
                .url("https://platform.example/api").port(32960).protocol("2025").enabled(true)
                .accessStatus("APPROVED").rowValid(true).rowVersion(1).build());
        clientRepo.insert(ClientPlatform.builder().serverPlatformCode("SRV1").uniqueCode("UNIQ_INGEST")
                .collectFrequency(30).reportFrequency(30).encryptType(1).enable(true)
                .vehicleScope("{\"mode\":\"ALL\"}")
                .messageMapping("{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"SENT\"}")
                .accessStatus("APPROVED").rowValid(true).rowVersion(1).build());
    }

    private byte[] goldenRealtime() {
        return HexUtils.fromHex("242402fe4c56474259323345334c473030303030320100531906010c00000101030104d2000186a00bb8753050012e1388050001073d8aa401dc89c006020000000201112233440000000101020701010bb8753000020ce40ce908010100024142ff010002aabb0002ccdda9");
    }

    private byte[] simpleRealtime(Instant time, int speedRaw) {
        byte[] body = b().u8(0x01).u8(0x03).u8(0x01).u16(speedRaw).u32(100000).u16(3000).u16(30000)
                .u8(80).u8(1).u8(0x2E).u16(5000).build();
        return wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, b().time(time).raw(item(0x01, body)).build());
    }

    @Test
    @DisplayName("有效报文：原始/解析落库、报警事件、路由逐目标 SENT（无确认不 ACKED）、车辆状态更新")
    void validMessageEndToEnd() {
        byte[] raw = goldenRealtime();
        Instant receive = TIME.plusSeconds(2);
        IngestResult result = ingestionService.ingestRaw(raw, "trace-1", "env-msg-1", "dev-1", receive);
        assertTrue(result.isAccepted());
        assertFalse(result.isDuplicate());
        assertEquals(ValidationStatus.VALID, result.getValidationStatus());
        assertArrayEquals(raw, result.getMessage().getRawPayload());
        assertEquals(HexUtils.toHex(raw), result.getMessage().getRawHex());
        assertEquals("2025", result.getMessage().getProtocolVersion());
        assertEquals(TIME, result.getMessage().getSamplingTime());
        assertEquals("trace-1", result.getMessage().getTraceId());
        assertEquals("env-msg-1", result.getMessage().getSourceMessageId());
        assertNotNull(result.getMessage().getParsedJson());
        assertTrue(result.getMessage().getRawVsDerivedJson().contains("\"raw\""));
        assertTrue(result.getMessage().getRawVsDerivedJson().contains("\"derived\""));
        assertTrue(result.getMessage().getRawVsDerivedJson().contains("\"quality\""));
        assertEquals(1, messageRepo.messages.size());

        assertEquals(1, result.getDeliveries().size());
        TargetDelivery delivery = result.getDeliveries().get(0);
        assertEquals("SENT", delivery.getStatus());
        assertFalse(delivery.getAcked());
        assertNull(delivery.getAckTime());
        assertEquals("trace-1", delivery.getTraceId());
        assertEquals("1", delivery.getTargetId());

        VehicleAccess vehicle = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertEquals(TIME, vehicle.getLastSamplingTime());
        assertEquals("ONLINE", vehicle.getLastReportStatus());
        assertEquals(result.getMessage().getMessageId(), vehicle.getLastMessageId());
        assertNotNull(vehicle.getLastForwardTime());
        assertNull(vehicle.getLastAckTime());

        assertFalse(result.getAlarms().isEmpty());
        assertTrue(alarmRepo.alarms.stream().anyMatch(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())
                && a.getLevel() == 2 && "OPEN".equals(a.getStatus()) && "SENT".equals(a.getDeliveryStatus())));
        assertTrue(alarmRepo.alarms.stream().anyMatch(a -> "GENERAL_FLAG".equals(a.getAlarmType())));
        assertTrue(alarmRepo.alarms.stream().anyMatch(a -> "FAULT_LIST".equals(a.getAlarmType())));
    }

    @Test
    @DisplayName("重复报文：按原始字节幂等，不新增报文，记录 DUPLICATE_MESSAGE 异常")
    void duplicateIdempotent() {
        byte[] raw = goldenRealtime();
        IngestResult first = ingestionService.ingestRaw(raw, "trace-1", null, null, TIME);
        IngestResult second = ingestionService.ingestRaw(raw, "trace-2", null, null, TIME.plusSeconds(1));
        assertTrue(first.isAccepted());
        assertTrue(second.isDuplicate());
        assertEquals(first.getMessage().getMessageId(), second.getMessage().getMessageId());
        assertEquals(1, messageRepo.messages.size());
        assertEquals(1, second.getAnomalies().size());
        assertEquals("DUPLICATE_MESSAGE", second.getAnomalies().get(0).getAnomalyType());
        assertEquals("IGNORED_IDEMPOTENT", second.getAnomalies().get(0).getHandlingStatus());
        assertTrue(messageRepo.messages.values().iterator().next().getDuplicateFlag());
    }

    @Test
    @DisplayName("乱序/迟到：较早采样时间不覆盖较新采样状态，仍保留原始记录与异常")
    void lateOutOfOrderDoesNotOverwriteNewerState() {
        Instant t1 = TIME.plusSeconds(60);
        IngestResult newer = ingestionService.ingestRaw(simpleRealtime(t1, 1500), "trace-new", null, null, t1);
        String newerMessageId = newer.getMessage().getMessageId();
        VehicleAccess afterNewer = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertEquals(t1, afterNewer.getLastSamplingTime());

        Instant t0 = TIME.plusSeconds(30);
        IngestResult older = ingestionService.ingestRaw(simpleRealtime(t0, 800), "trace-old", null, null, t1.plusSeconds(1));
        assertTrue(older.getMessage().getOutOfOrderFlag());
        assertTrue(older.getMessage().getLateFlag());
        assertEquals(ValidationStatus.WARNING, older.getValidationStatus());
        assertTrue(older.getAnomalies().stream().anyMatch(a -> "OUT_OF_ORDER".equals(a.getAnomalyType())));
        assertEquals(2, messageRepo.messages.size());
        VehicleAccess afterOlder = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertEquals(t1, afterOlder.getLastSamplingTime(), "迟到报文不得覆盖较新采样时间");
        assertEquals(newerMessageId, afterOlder.getLastMessageId(), "迟到报文不得覆盖最新状态消息");
    }

    @Test
    @DisplayName("同采样时间不同消息类型不冲突；同类型同采样时间不同内容标记冲突且不覆盖最新状态")
    void sameSamplingTimeByType() {
        Instant t = TIME.plusSeconds(10);
        IngestResult realtime = ingestionService.ingestRaw(simpleRealtime(t, 1000), "t-rt", null, null, t);
        assertEquals(ValidationStatus.VALID, realtime.getValidationStatus());
        byte[] loginRaw = wrap(ProtocolVersion.V2025, 0x01, 0xFE, VIN2, login2025At(t));
        IngestResult login = ingestionService.ingestRaw(loginRaw, "t-login", null, null, t);
        assertEquals("LOGIN", login.getMessage().getMessageType());
        assertFalse(login.getMessage().getOutOfOrderFlag(), "不同消息类型同采样时间不构成乱序冲突");
        assertFalse(login.getAnomalies().stream().anyMatch(a -> "SAME_SAMPLING_TIME_CONFLICT".equals(a.getAnomalyType())));
        assertEquals(ValidationStatus.VALID, login.getValidationStatus());

        // 同类型同采样时间不同内容（速度不同） -> 冲突，不覆盖最新状态
        IngestResult conflict = ingestionService.ingestRaw(simpleRealtime(t, 1200), "t-rt2", null, null, t.plusSeconds(1));
        assertTrue(conflict.getMessage().getOutOfOrderFlag());
        assertEquals(ValidationStatus.WARNING, conflict.getValidationStatus());
        assertTrue(conflict.getAnomalies().stream().anyMatch(a -> "SAME_SAMPLING_TIME_CONFLICT".equals(a.getAnomalyType())));
        VehicleAccess vehicle = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertNotEquals(conflict.getMessage().getMessageId(), vehicle.getLastMessageId());
        // 冲突报文不覆盖最新状态
        assertEquals(login.getMessage().getMessageId(), vehicle.getLastMessageId());
    }

    private byte[] login2025At(Instant time) {
        return b().time(time).u16(1).ascii("89860412345678901234", 20).u8(0).build();
    }

    @Test
    @DisplayName("异常报文：BCC/长度失败仍保存原始 bytes 并进入异常队列，不路由投递")
    void invalidPacketStoredWithAnomalies() {
        byte[] raw = goldenRealtime();
        raw[raw.length - 1] ^= 0x01;
        IngestResult result = ingestionService.ingestRaw(raw, "trace-bad", null, null, TIME.plusSeconds(1));
        assertEquals(ValidationStatus.INVALID, result.getValidationStatus());
        assertEquals("INVALID_BCC", result.getErrorCode());
        assertArrayEquals(raw, result.getMessage().getRawPayload());
        assertEquals(1, messageRepo.messages.size());
        assertTrue(result.getAnomalies().stream().anyMatch(a -> "INVALID_BCC".equals(a.getAnomalyType())
                && a.getRawPayload() != null && a.getRawPayload().length == raw.length));
        assertTrue(result.getDeliveries().isEmpty(), "校验失败报文不投递");
        VehicleAccess vehicle = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertNull(vehicle.getLastSamplingTime(), "非法报文不推进最新有效采样");
        assertEquals("ABNORMAL", vehicle.getLastReportStatus());
        assertNotNull(vehicle.getAbnormalReason());

        byte[] invalidStart = new byte[]{'X', 'X', 1, 2, 3};
        IngestResult startResult = ingestionService.ingestRaw(invalidStart, "trace-start", null, null, TIME);
        assertEquals(ValidationStatus.INVALID, startResult.getValidationStatus());
        assertArrayEquals(invalidStart, startResult.getMessage().getRawPayload());
        assertTrue(startResult.getAnomalies().stream().anyMatch(a -> "INVALID_START".equals(a.getAnomalyType())));
    }

    @Test
    @DisplayName("准入/适用性/时间漂移/字段特殊值异常进入异常队列")
    void semanticValidationAnomalies() {
        byte[] unknownVin = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(vehicle2025()));
        IngestResult unknown = ingestionService.ingestRaw(unknownVin, "trace-u", null, null, TIME);
        assertEquals(ValidationStatus.INVALID, unknown.getValidationStatus());
        assertTrue(unknown.getAnomalies().stream().anyMatch(a -> "VIN_NOT_ADMITTED".equals(a.getAnomalyType())));

        byte[] applicabilityData = realtime2025(vehicle2025(), fuelHydrogen2025());
        IngestResult app = ingestionService.ingestRaw(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, applicabilityData),
                "trace-app", null, null, TIME);
        assertEquals(ValidationStatus.WARNING, app.getValidationStatus());
        assertTrue(app.getAnomalies().stream().anyMatch(a -> "APPLICABILITY".equals(a.getAnomalyType())));

        byte[] specialBody = b().u8(0x01).u8(0x03).u8(0x01).u16(0xFFFE).u32(100000).u16(3000).u16(30000)
                .u8(120).u8(1).u8(0x2E).u16(5000).build();
        byte[] specialRaw = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2,
                realtime2025(item(0x01, specialBody)));
        IngestResult special = ingestionService.ingestRaw(specialRaw, "trace-s", null, null, TIME.plusSeconds(30));
        assertEquals(ValidationStatus.INVALID, special.getValidationStatus());
        assertTrue(special.getAnomalies().stream().anyMatch(a -> "TIME_DRIFT".equals(a.getAnomalyType())));
        assertTrue(special.getAnomalies().stream().anyMatch(a -> "ABNORMAL_VALUE".equals(a.getAnomalyType())));
        assertTrue(special.getAnomalies().stream().anyMatch(a -> "FIELD_OUT_OF_RANGE".equals(a.getAnomalyType())));

        byte[] oldData = realtime2016(vehicle2016());
        IngestResult version = ingestionService.ingestRaw(wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN2, oldData),
                "trace-v", null, null, TIME);
        assertTrue(version.getAnomalies().stream().anyMatch(a -> "PROTOCOL_VERSION_NOT_ALLOWED".equals(a.getAnomalyType())));
        assertEquals("2016", version.getMessage().getProtocolVersion());
        assertTrue(version.getMessage().getParsedJson().contains("\"protocolVersion\":\"2016\""));
    }

    @Test
    @DisplayName("Envelope 非法记录异常队列，原始 envelope bytes 可追溯")
    void envelopeFailureAnomaly() {
        byte[] bytes = new byte[]{1, 2, 3, 4};
        MessageAnomaly anomaly = ingestionService.recordEnvelopeFailure(bytes, "service 不匹配", "trace-env", TIME);
        assertEquals("ENVELOPE_INVALID", anomaly.getAnomalyType());
        assertArrayEquals(bytes, anomaly.getRawPayload());
        assertEquals(1, messageRepo.anomalies.size());
    }

    @Test
    @DisplayName("WARNING 特殊值计数帧（生产 msg 5348）：照常入库/推进最新采样/ONLINE/转发，不置 ABNORMAL")
    void warningSpecialCountFrameIngestedAndRouted() {
        String productionVin = "HWYZTEST900000001";
        Instant productionTime = Instant.parse("2027-01-01T12:56:24Z");
        vehicleRepo.insertVehicle(VehicleAccess.builder()
                .vin(productionVin).modelCode("MODEL_X").powerType("PURE_ELECTRIC").terminalId("T1")
                .enterpriseCode("ENT1").regionCode("310000").protocolVersion("2025").accessStatus("APPROVED")
                .effectiveFrom(TIME.minusSeconds(3600)).lastReportStatus("NEVER").rowVersion(1).deleted(false)
                .build());
        byte[] raw = HexUtils.fromHex("242402fe4857595a544553543930303030303030310100351b010114381801ffffff0000ffffffff007affffffffffffff02ff05ffffffffffffffffffff06ffffffffffffffffffff07ff08ff5f");
        IngestResult result = ingestionService.ingestRaw(raw, "trace-special", "env-special", "dev-1", productionTime);

        assertTrue(result.isAccepted());
        assertEquals(ValidationStatus.WARNING, result.getValidationStatus());
        assertNull(result.getErrorCode());
        assertNull(result.getErrorMessage());
        assertTrue(result.getAnomalies().stream().noneMatch(a -> "ERROR".equalsIgnoreCase(a.getSeverity())));
        assertTrue(result.getAnomalies().stream().noneMatch(a -> "FIELD_OUT_OF_RANGE".equals(a.getAnomalyType())));
        assertTrue(result.getAnomalies().stream().anyMatch(a -> "INVALID_VALUE".equals(a.getAnomalyType())
                && "DRIVE_MOTOR.motorCount".equals(a.getFieldName()) && "WARN".equalsIgnoreCase(a.getSeverity())));
        assertEquals("WARNING", result.getMessage().getValidationStatus());

        assertFalse(result.getDeliveries().isEmpty(), "WARNING 帧仍应路由投递");
        assertEquals("SENT", result.getDeliveries().get(0).getStatus());

        VehicleAccess vehicle = vehicleRepo.findByVin(productionVin).orElseThrow();
        assertEquals(productionTime, vehicle.getLastSamplingTime());
        assertEquals(result.getMessage().getMessageId(), vehicle.getLastMessageId());
        assertEquals("ONLINE", vehicle.getLastReportStatus());
        assertNull(vehicle.getAbnormalReason(), "WARNING 不应写 abnormalReason");
        assertNotNull(vehicle.getLastForwardTime());
    }

    @Test
    @DisplayName("真正越界计数（motorCount=0）仍 INVALID：不推进最新采样/不转发/ABNORMAL 带原因")
    void outOfRangeCountStillInvalidNotRouted() {
        byte[] raw = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2,
                realtime2025(vehicle2025(), item(0x02, b().u8(0).build())));
        IngestResult result = ingestionService.ingestRaw(raw, "trace-oor", null, null, TIME.plusSeconds(2));

        assertEquals(ValidationStatus.INVALID, result.getValidationStatus());
        assertEquals("FIELD_OUT_OF_RANGE", result.getErrorCode());
        assertNotNull(result.getErrorMessage());
        assertTrue(result.getAnomalies().stream().anyMatch(a -> "FIELD_OUT_OF_RANGE".equals(a.getAnomalyType())
                && "ERROR".equalsIgnoreCase(a.getSeverity())));
        assertTrue(result.getDeliveries().isEmpty(), "INVALID 帧不路由投递");

        VehicleAccess vehicle = vehicleRepo.findByVin(VIN2).orElseThrow();
        assertNull(vehicle.getLastSamplingTime(), "INVALID 帧不推进最新有效采样");
        assertEquals("ABNORMAL", vehicle.getLastReportStatus());
        assertNotNull(vehicle.getAbnormalReason());
        assertTrue(vehicle.getAbnormalReason().contains("FIELD_OUT_OF_RANGE"));
    }

    @Test
    @DisplayName("MessageValidator 直接校验：时间非法/缺失/漂移/特殊值")
    void validatorDirect() {
        GbPacket p = new Gb32960Parser().parse(goldenRealtime());
        VehicleAccess vehicle = vehicleRepo.findByVin(VIN2).orElseThrow();
        ValidationOutcome ok = validator.validate(p, vehicle, TIME.plusSeconds(5));
        assertEquals(ValidationStatus.VALID, ok.getStatus());
        ValidationOutcome drift = validator.validate(p, vehicle, TIME.plusSeconds(6));
        assertEquals(ValidationStatus.WARNING, drift.getStatus());
        assertTrue(drift.getIssues().stream().anyMatch(i -> "TIME_DRIFT".equals(i.getType())));
        ValidationOutcome noVehicle = validator.validate(p, null, TIME);
        assertEquals(ValidationStatus.INVALID, noVehicle.getStatus());
        assertTrue(noVehicle.getIssues().stream().anyMatch(i -> "VIN_NOT_ADMITTED".equals(i.getType())));
        vehicle.setProtocolVersion("2016");
        ValidationOutcome mismatch = validator.validate(p, vehicle, TIME);
        assertTrue(mismatch.getIssues().stream().anyMatch(i -> "PROTOCOL_VERSION_NOT_ALLOWED".equals(i.getType())));
    }
}
