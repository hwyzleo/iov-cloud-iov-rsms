package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.MessageDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ParsedJsonBuilder;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("车辆准入版本/历史回退、检测报告、消息/报警详情与导出、运维总览与审计")
class VehicleReportOpsAuditTest {

    private InMemoryRsmsRepositories.Platform platformRepo;
    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Resend resendRepo;
    private InMemoryRsmsRepositories.Alarm alarmRepo;
    private InMemoryRsmsRepositories.Report reportRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private AuditService auditService;
    private OpsProperties opsProperties;
    private VehicleAppService vehicleAppService;
    private ReportAppService reportAppService;
    private MessageAppService messageAppService;
    private AlarmAppService alarmAppService;
    private OpsAppService opsAppService;

    @BeforeEach
    void setUp() {
        platformRepo = new InMemoryRsmsRepositories.Platform();
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        resendRepo = new InMemoryRsmsRepositories.Resend();
        alarmRepo = new InMemoryRsmsRepositories.Alarm();
        reportRepo = new InMemoryRsmsRepositories.Report();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        auditService = new AuditService(auditRepo);
        opsProperties = new OpsProperties();
        CredentialService credentialService = new CredentialService(platformRepo, CredentialCipher.withKey(""), auditService);
        vehicleAppService = new VehicleAppService(vehicleRepo, platformRepo, credentialService, auditService);
        reportAppService = new ReportAppService(reportRepo, auditService, opsProperties);
        messageAppService = new MessageAppService(messageRepo, deliveryRepo, resendRepo, auditService, opsProperties);
        alarmAppService = new AlarmAppService(alarmRepo, messageRepo, auditService, opsProperties);
        opsAppService = new OpsAppService(platformRepo, vehicleRepo, deliveryRepo, resendRepo, messageRepo, opsProperties);
        platformRepo.insertPlatform(PlatformTarget.builder().targetId("T1").platformRole("CLIENT")
                .platformType("NATIONAL").name("国家平台").code("T1").protocolVersion("2025")
                .accessStatus("APPROVED").enabled(true).lastTestSuccess(true).lastTestTime(Instant.now())
                .certExpireTime(Instant.now().plusSeconds(3600)).rowVersion(1).deleted(false).build());
        platformRepo.insertPlatform(PlatformTarget.builder().targetId("T2").platformRole("CLIENT")
                .platformType("LOCAL").name("地方平台").code("T2").protocolVersion("2016")
                .accessStatus("APPROVED").enabled(true).lastTestSuccess(false)
                .certExpireTime(Instant.now().plusSeconds(90L * 86400)).rowVersion(1).deleted(false).build());
    }

    private VehicleCommand vehicleCommand(String vin, String protocol, String power, String status, List<String> targets) {
        VehicleCommand c = new VehicleCommand();
        c.setVin(vin);
        c.setModelCode("MODEL_A");
        c.setPowerType(power);
        c.setTerminalId("TERM1");
        c.setEnterpriseCode("ENT1");
        c.setRegionCode("310000");
        c.setProtocolVersion(protocol);
        c.setAccessStatus(status);
        c.setEffectiveFrom(TIME.minusSeconds(3600));
        c.setTargetIds(targets);
        return c;
    }

    @Test
    @DisplayName("车辆准入：新增/详情/目标关联/历史；协议版本切换与回退保留历史；乐观锁/校验")
    void vehicleAdmissionHistoryAndVersionRollback() {
        VehicleDetail created = vehicleAppService.create(
                vehicleCommand(VIN2, "2025", "PURE_ELECTRIC", "APPROVED", List.of("T1")), "admin");
        assertEquals(VIN2, created.getVehicle().getVin());
        assertEquals(1, created.getTargets().size());
        assertEquals("T1", created.getTargets().get(0).getTargetId());
        List<VehicleHistory> history = vehicleRepo.listHistory(VIN2);
        assertEquals(2, history.size());
        assertTrue(history.stream().anyMatch(h -> "ACCESS".equals(h.getHistoryType())));
        assertTrue(history.stream().anyMatch(h -> "TARGET".equals(h.getHistoryType())));
        assertTrue(history.get(0).getSnapshotJson().contains("\"protocolVersion\":\"2025\""));
        assertTrue(history.stream().anyMatch(h -> "TARGET".equals(h.getHistoryType())
                && h.getSnapshotJson().contains("T1")));

        // 切换协议版本 2025 -> 2016，更换目标 T1 -> T2，保留历史
        VehicleCommand update = new VehicleCommand();
        update.setProtocolVersion("2016");
        update.setTargetIds(List.of("T2"));
        update.setRowVersion(1);
        VehicleDetail updated = vehicleAppService.update(VIN2, update, "editor");
        assertEquals("2016", updated.getVehicle().getProtocolVersion());
        assertEquals(2, updated.getVehicle().getRowVersion());
        assertEquals(List.of("T2"), updated.getTargets().stream().map(PlatformTarget::getTargetId).toList());
        assertTrue(vehicleRepo.listTargetsByVin(VIN2).stream().noneMatch(t -> "T1".equals(t.getTargetId())));
        assertTrue(vehicleRepo.listHistory(VIN2).stream().anyMatch(h -> "TARGET".equals(h.getHistoryType())
                && h.getSnapshotJson().contains("T2")));

        // 回退 2016 -> 2025 保留历史快照可追溯
        VehicleCommand rollback = new VehicleCommand();
        rollback.setProtocolVersion("2025");
        rollback.setRowVersion(2);
        VehicleDetail rolledBack = vehicleAppService.update(VIN2, rollback, "editor");
        assertEquals("2025", rolledBack.getVehicle().getProtocolVersion());
        List<String> protocolHistory = vehicleRepo.listHistory(VIN2).stream()
                .filter(h -> "ACCESS".equals(h.getHistoryType()))
                .map(VehicleHistory::getSnapshotJson).toList();
        assertTrue(protocolHistory.stream().anyMatch(s -> s.contains("\"protocolVersion\":\"2016\"")));
        assertTrue(protocolHistory.stream().anyMatch(s -> s.contains("\"protocolVersion\":\"2025\"")));

        // 乐观锁冲突
        VehicleCommand stale = new VehicleCommand();
        stale.setProtocolVersion("2016");
        stale.setRowVersion(1);
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> vehicleAppService.update(VIN2, stale, "editor")).getErrorCode());

        // 校验/重复/不存在
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN2, "2025", "PURE_ELECTRIC", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand("SHORTVIN", "2025", "PURE_ELECTRIC", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.VERSION_UNSUPPORTED, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2099", "PURE_ELECTRIC", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2025", "STEAM", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2025", "PURE_ELECTRIC", "APPROVED", List.of("NOPE")), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> vehicleAppService.detail("LVGBY23E3LG000099")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> vehicleAppService.history("LVGBY23E3LG000099")).getErrorCode());

        // 列表过滤 + 导出审计
        VehicleQuery query = new VehicleQuery();
        query.setVin(VIN2);
        query.setAccessStatus("APPROVED");
        assertEquals(1, vehicleAppService.list(query).getTotal());
        List<VehicleAccess> exported = vehicleAppService.export(query, "exporter");
        assertEquals(1, exported.size());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "VEHICLE_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator()) && "SUCCESS".equals(l.getResult())));
    }

    @Test
    @DisplayName("检测报告 CRUD/枚举/过滤/导出审计")
    void reportCrudAndAudit() {
        ReportCommand cmd = new ReportCommand();
        cmd.setStandardVersion("GB/T 32960.3-2025");
        cmd.setTestObject("TBOX");
        cmd.setModelCode("MODEL_A");
        cmd.setEnvironment("实验室台架");
        cmd.setCases("[{\"case\":\"login\"}]");
        cmd.setResult("PASS");
        cmd.setEvidence("report.pdf");
        cmd.setDefects("none");
        cmd.setReportFile("https://oss/report.pdf");
        cmd.setReportType("PLATFORM_JOINT");
        InspectionReport created = reportAppService.create(cmd, "admin");
        assertNotNull(created.getReportId());
        assertEquals("PLATFORM_JOINT", created.getReportType());

        ReportQuery query = new ReportQuery();
        query.setStandardVersion("GB/T 32960.3-2025");
        query.setReportType("PLATFORM_JOINT");
        query.setResult("PASS");
        assertEquals(1, reportAppService.list(query).getTotal());

        ReportCommand update = new ReportCommand();
        update.setStandardVersion("GB/T 32960.3-2025");
        update.setTestObject("TBOX");
        update.setResult("FAIL");
        update.setReportType("THIRD_PARTY");
        InspectionReport updated = reportAppService.update(created.getReportId(), update, "editor");
        assertEquals("FAIL", updated.getResult());
        assertEquals("THIRD_PARTY", updated.getReportType());
        assertEquals(created.getCreateBy(), updated.getCreateBy());

        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> reportAppService.create(invalidTypeReport(), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> reportAppService.detail("RPT_NONE")).getErrorCode());

        List<InspectionReport> exported = reportAppService.export(query, "exporter");
        assertNotNull(exported);
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "REPORT_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())));
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "REPORT_CREATE".equals(l.getAction())
                && "admin".equals(l.getOperator())));
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "REPORT_UPDATE".equals(l.getAction())
                && "editor".equals(l.getOperator())));
        reportAppService.delete(created.getReportId(), "admin");
        assertTrue(reportRepo.findById(created.getReportId()).isEmpty());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "REPORT_DELETE".equals(l.getAction())));
    }

    private ReportCommand invalidTypeReport() {
        ReportCommand cmd = new ReportCommand();
        cmd.setStandardVersion("2025");
        cmd.setTestObject("TBOX");
        cmd.setResult("PASS");
        cmd.setReportType("ILLEGAL");
        return cmd;
    }

    @Test
    @DisplayName("消息详情：raw hex/base64/parsedFields/rawVsDerived/异常/逐目标记录/补报任务；导出审计")
    void messageDetailAndExportAudit() {
        byte[] raw = new byte[]{1, 2, 3, 4};
        GbMessage msg = GbMessage.builder().messageId("MSG_DETAIL").id(1L).vin(VIN2).protocolVersion("2025")
                .commandFlag(2).messageType("REALTIME").samplingTime(TIME).receiveTime(TIME.plusSeconds(1))
                .rawPayload(raw).rawHex("01020304").payloadLength(4)
                .parsedJson("{\"protocolVersion\":\"2025\",\"rawFields\":{\"a\":1},\"derivedFields\":{\"a\":2}}")
                .rawFieldsJson("{\"a\":1}").derivedFieldsJson("{\"a\":2}")
                .rawVsDerivedJson("{\"a\":{\"raw\":1,\"derived\":2,\"quality\":\"VALID\"}}")
                .validationStatus("VALID").traceId("trace-d").build();
        messageRepo.insertMessage(msg);
        messageRepo.insertAnomaly(MessageAnomaly.builder().anomalyId("A1").messageId("MSG_DETAIL")
                .vin(VIN2).anomalyType("ABNORMAL_VALUE").severity("WARN").detail("异常").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D1").messageId("MSG_DETAIL").targetId("T1")
                .status("SENT").traceId("trace-d").build());
        resendRepo.insertTask(ResendTask.builder().taskId("RT1").vin(VIN2).reason("补报").status("FAILED").build());
        resendRepo.insertItem(ResendTaskItem.builder().taskId("RT1").messageId("MSG_DETAIL").targetId("T1")
                .status("SENT").build());

        MessageDetail detail = messageAppService.detail("MSG_DETAIL");
        assertEquals("MSG_DETAIL", detail.getMessage().getMessageId());
        assertEquals(1, detail.getAnomalies().size());
        assertEquals(1, detail.getDeliveries().size());
        assertEquals(1, detail.getResendTasks().size());
        Map<String, Object> view = net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler.messageDetailView(detail);
        assertEquals("01020304", view.get("rawPayloadHex"));
        assertEquals(Base64.getEncoder().encodeToString(raw), view.get("rawPayloadBase64"));
        assertNotNull(view.get("parsedFields"));
        assertNotNull(view.get("rawFields"));
        assertNotNull(view.get("derivedFields"));
        assertEquals(true, view.get("rawVsDerivedMarked"));
        assertTrue(((List<?>) view.get("deliveryRecords")).size() == 1);
        assertTrue(((List<?>) view.get("resendTasks")).size() == 1);
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> messageAppService.detail("NOT_EXIST")).getErrorCode());

        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        assertEquals(1, messageAppService.list(query).getTotal());
        opsProperties.setExportMaxRows(1);
        List<GbMessage> exported = messageAppService.export(query, "exporter");
        assertEquals(1, exported.size());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "MESSAGE_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())));
    }

    @Test
    @DisplayName("报警列表/详情/导出审计与详情字段")
    void alarmDetailAndExportAudit() {
        AlarmEvent alarm = AlarmEvent.builder().alarmId("ALM1").vin(VIN2).alarmType("HIGHEST_LEVEL").level(3)
                .status("OPEN").occurredTime(TIME).beforeDataJson("{\"before\":1}").afterDataJson("{\"after\":2}")
                .messageId("MSG_A").relatedMessageIds("[\"MSG_A\",\"MSG_B\"]").deliveryStatus("ACKED")
                .ackStatus("ACKED").handled(false).build();
        alarmRepo.insertAlarm(alarm);
        alarmRepo.insertHandling(AlarmHandling.builder().alarmId("ALM1").handled(true).note("已处理")
                .operator("op").handleTime(TIME).build());
        messageRepo.insertMessage(GbMessage.builder().messageId("MSG_A").vin(VIN2).dedupKey("ka").build());
        messageRepo.insertMessage(GbMessage.builder().messageId("MSG_B").vin(VIN2).dedupKey("kb").build());
        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        query.setLevel(3);
        assertEquals(1, alarmAppService.list(query).getTotal());
        Map<String, Object> detailView = net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler.alarmDetailView(alarmAppService.detail("ALM1"));
        assertNotNull(detailView.get("beforeData"));
        assertNotNull(detailView.get("afterData"));
        assertEquals(1, ((List<?>) detailView.get("handlingRecords")).size());
        assertEquals(2, ((List<?>) detailView.get("relatedMessages")).size());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> alarmAppService.detail("NOPE")).getErrorCode());
        List<AlarmEvent> exported = alarmAppService.export(query, "exporter");
        assertEquals(1, exported.size());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "ALARM_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())));
    }

    @Test
    @DisplayName("运维总览：平台连接/积压/失败率/离线/证书到期/补报统计")
    void opsOverview() {
        VehicleAccess online = VehicleAccess.builder().vin(VIN2).accessStatus("APPROVED")
                .lastReceiveTime(Instant.now().minusSeconds(60)).rowVersion(1).deleted(false).build();
        VehicleAccess offline = VehicleAccess.builder().vin(VIN).accessStatus("APPROVED")
                .lastReceiveTime(Instant.now().minusSeconds(7200)).rowVersion(1).deleted(false).build();
        vehicleRepo.insertVehicle(online);
        vehicleRepo.insertVehicle(offline);
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D1").targetId("T1").status("ACKED").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D2").targetId("T1").status("FAILED").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D3").targetId("T1").status("PENDING").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D4").targetId("T2").status("REJECTED").build());
        resendRepo.insertTask(ResendTask.builder().taskId("R1").status("COMPLETED").build());
        resendRepo.insertTask(ResendTask.builder().taskId("R2").status("FAILED").build());
        resendRepo.insertTask(ResendTask.builder().taskId("R3").status("NO_RESENDABLE").build());
        messageRepo.insertMessage(GbMessage.builder().messageId("M1").vin(VIN2).dedupKey("k1").build());
        messageRepo.insertAnomaly(MessageAnomaly.builder().anomalyId("A1").anomalyType("X").build());
        opsProperties.setVehicleOfflineMinutes(60);

        Map<String, Object> overview = opsAppService.overview();
        @SuppressWarnings("unchecked")
        Map<String, Object> conn = (Map<String, Object>) overview.get("platformConnectionStatus");
        assertEquals(2, conn.get("total"));
        assertEquals(1L, conn.get("connected"));
        assertEquals(1L, conn.get("disconnected"));
        assertEquals(2L, overview.get("reportBacklog"), "PENDING/FAILED/UNKNOWN/SENDING 积压");
        assertEquals(0.5, ((Number) overview.get("failureRate")).doubleValue(), 0.0001);
        assertEquals(4L, overview.get("totalDeliveries"));
        assertEquals(2L, overview.get("failedDeliveries"));
        assertEquals(1L, overview.get("offlineVehicleCount"));
        assertEquals(2, overview.get("totalVehicles"));
        assertEquals(1L, overview.get("certificateExpiringCount"));
        @SuppressWarnings("unchecked")
        Map<String, Object> resendStats = (Map<String, Object>) overview.get("resendTaskStats");
        assertEquals(3, resendStats.get("total"));
        assertEquals(1L, resendStats.get("completed"));
        assertEquals(1L, resendStats.get("failed"));
        assertEquals(1L, resendStats.get("noResendable"));
        assertEquals(1L, overview.get("messageCount"));
        assertEquals(1L, overview.get("anomalyCount"));

        // 阈值可配置：离线阈值 0 分钟时两车均判离线
        opsProperties.setVehicleOfflineMinutes(0);
        Map<String, Object> stricter = opsAppService.overview();
        assertEquals(2L, stricter.get("offlineVehicleCount"));
    }
}
