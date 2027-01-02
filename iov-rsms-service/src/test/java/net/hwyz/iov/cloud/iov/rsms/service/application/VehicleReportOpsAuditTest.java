package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportItemCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.MessageDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.*;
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

@DisplayName("车辆准入/客户端平台目标关联、RS-C04 状态轨迹能源、报告子项、消息/报警详情导出、运维总览与审计")
class VehicleReportOpsAuditTest {

    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.ClientLoginHistory loginHistoryRepo;
    private InMemoryRsmsRepositories.ClientState stateRepo;
    private InMemoryRsmsRepositories.ClientCmd cmdRepo;
    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Resend resendRepo;
    private InMemoryRsmsRepositories.Alarm alarmRepo;
    private InMemoryRsmsRepositories.Report reportRepo;
    private InMemoryRsmsRepositories.ReportItem reportItemRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private OpsProperties opsProperties;
    private VehicleAppService vehicleAppService;
    private ReportAppService reportAppService;
    private MessageAppService messageAppService;
    private AlarmAppService alarmAppService;
    private OpsAppService opsAppService;
    private ServerPlatform server1;
    private ServerPlatform server2;
    private ClientPlatform client1;
    private ClientPlatform client2;

    @BeforeEach
    void setUp() {
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        loginHistoryRepo = new InMemoryRsmsRepositories.ClientLoginHistory();
        stateRepo = new InMemoryRsmsRepositories.ClientState();
        cmdRepo = new InMemoryRsmsRepositories.ClientCmd();
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        resendRepo = new InMemoryRsmsRepositories.Resend();
        alarmRepo = new InMemoryRsmsRepositories.Alarm();
        reportRepo = new InMemoryRsmsRepositories.Report();
        reportItemRepo = new InMemoryRsmsRepositories.ReportItem();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        AuditService auditService = new AuditService(auditRepo);
        opsProperties = new OpsProperties();
        VehicleSessionService sessionService = new VehicleSessionService(vehicleRepo, auditService);
        vehicleAppService = new VehicleAppService(vehicleRepo, clientRepo, serverRepo, messageRepo,
                sessionService, auditService);
        reportAppService = new ReportAppService(reportRepo, reportItemRepo, auditService, opsProperties);
        messageAppService = new MessageAppService(messageRepo, deliveryRepo, clientRepo, serverRepo,
                resendRepo, auditService, opsProperties);
        alarmAppService = new AlarmAppService(alarmRepo, messageRepo, deliveryRepo, clientRepo, serverRepo, auditService, opsProperties);
        ServerPlatformRuntimeResolver runtimeResolver = new ServerPlatformRuntimeResolver(clientRepo, stateRepo, loginHistoryRepo);
        opsAppService = new OpsAppService(serverRepo, clientRepo, stateRepo, vehicleRepo, deliveryRepo,
                resendRepo, messageRepo, sessionService, opsProperties, runtimeResolver);
        server1 = ServerPlatform.builder().code("SRV1").name("国家平台").type(1).url("127.0.0.1").port(32960)
                .protocol("2025").enabled(true).accessStatus("APPROVED")
                .certExpireTime(Instant.now().plusSeconds(3600)).rowValid(true).rowVersion(1).build();
        server2 = ServerPlatform.builder().code("SRV2").name("地方平台").type(2).url("127.0.0.1").port(32960)
                .protocol("2016").enabled(true).accessStatus("APPROVED")
                .certExpireTime(Instant.now().plusSeconds(90L * 86400)).rowValid(true).rowVersion(1).build();
        serverRepo.insert(server1);
        serverRepo.insert(server2);
        client1 = ClientPlatform.builder().serverPlatformCode("SRV1").uniqueCode("T1").hostname("T1")
                .collectFrequency(30).reportFrequency(30).encryptType(1).enable(true).accessStatus("APPROVED")
                .vehicleScope("{\"mode\":\"ALL\"}").messageMapping("{\"adapter\":\"SIMULATED\"}")
                .rowValid(true).rowVersion(1).build();
        client2 = ClientPlatform.builder().serverPlatformCode("SRV2").uniqueCode("T2").hostname("T2")
                .collectFrequency(30).reportFrequency(30).encryptType(1).enable(true).accessStatus("APPROVED")
                .vehicleScope("{\"mode\":\"ALL\"}").messageMapping("{\"adapter\":\"SIMULATED\"}")
                .rowValid(true).rowVersion(1).build();
        clientRepo.insert(client1);
        clientRepo.insert(client2);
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
        c.setClientPlatformIds(targets);
        return c;
    }

    @Test
    @DisplayName("车辆准入：新增/详情/客户端平台目标字段/历史；协议版本切换回退；乐观锁/校验/targetIds 别名")
    void vehicleAdmissionHistoryAndVersionRollback() {
        VehicleDetail created = vehicleAppService.create(
                vehicleCommand(VIN2, "2025", "PURE_ELECTRIC", "APPROVED", List.of(String.valueOf(client1.getId()))), "admin");
        assertEquals(VIN2, created.getVehicle().getVin());
        assertEquals(1, created.getTargets().size());
        assertEquals(client1.getId(), created.getTargets().get(0).getClientPlatformId());
        assertEquals("T1", created.getTargets().get(0).getClientPlatformCode());
        assertEquals("T1", created.getTargets().get(0).getUniqueCode());
        assertEquals("SRV1", created.getTargets().get(0).getServerPlatformCode());
        assertEquals("国家平台", created.getTargets().get(0).getServerPlatformName());
        assertEquals("2025", created.getTargets().get(0).getProtocolVersion());
        assertEquals(String.valueOf(client1.getId()), created.getTargets().get(0).getTargetId());
        List<VehicleHistory> history = vehicleRepo.listHistory(VIN2);
        assertEquals(2, history.size());
        assertTrue(history.stream().anyMatch(h -> "TARGET".equals(h.getHistoryType())
                && h.getSnapshotJson().contains(String.valueOf(client1.getId()))));

        VehicleCommand update = new VehicleCommand();
        update.setProtocolVersion("2016");
        update.setTargetIds(List.of(String.valueOf(client2.getId())));
        update.setRowVersion(1);
        VehicleDetail updated = vehicleAppService.update(VIN2, update, "editor");
        assertEquals("2016", updated.getVehicle().getProtocolVersion());
        assertEquals(2, updated.getVehicle().getRowVersion());
        assertEquals(List.of(client2.getId()), updated.getTargets().stream().map(t -> t.getClientPlatformId()).toList());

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

        VehicleCommand stale = new VehicleCommand();
        stale.setProtocolVersion("2016");
        stale.setRowVersion(1);
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> vehicleAppService.update(VIN2, stale, "editor")).getErrorCode());
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN2, "2025", "PURE_ELECTRIC", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand("SHORTVIN", "2025", "PURE_ELECTRIC", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.VERSION_UNSUPPORTED, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2099", "PURE_ELECTRIC", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2025", "STEAM", "APPROVED", List.of()), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2025", "PURE_ELECTRIC", "APPROVED", List.of("999")), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> vehicleAppService.create(vehicleCommand(VIN, "2025", "PURE_ELECTRIC", "APPROVED", List.of("PT_OLD")), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> vehicleAppService.detail("LVGBY23E3LG000099")).getErrorCode());

        VehicleQuery query = new VehicleQuery();
        query.setVin(VIN2);
        query.setAccessStatus("APPROVED");
        assertEquals(1, vehicleAppService.list(query).getTotal());
        assertEquals(1, vehicleAppService.export(query, "exporter").size());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "VEHICLE_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())));
    }

    @Test
    @DisplayName("RS-C04 查询：latest-state 不按接收顺序覆盖较新状态；trajectory 时间范围；energy 原始/衍生字段与协议版本采样时间")
    void rsC04StateTrajectoryEnergy() {
        vehicleRepo.insertVehicle(VehicleAccess.builder().vin(VIN2).accessStatus("APPROVED")
                .protocolVersion("2025").rowVersion(1).deleted(false).build());
        Instant newerSample = TIME.plusSeconds(60);
        // 较新采样时间但接收更晚的报文
        messageRepo.insertMessage(GbMessage.builder().messageId("M_NEW").id(1L).vin(VIN2).protocolVersion("2025")
                .commandFlag(2).messageType("REALTIME").samplingTime(newerSample).receiveTime(newerSample.plusSeconds(5))
                .rawPayload(new byte[]{1}).rawHex("01").payloadLength(1).validationStatus("VALID")
                .rawFieldsJson("{\"VEHICLE.speed\":200,\"POSITION.longitude\":121.47,\"POSITION.latitude\":31.23,"
                        + "\"VEHICLE.totalVoltage\":320.5,\"BATTERY_MIN_PARALLEL_VOLTAGE.pack1.packVoltage\":3.7}")
                .derivedFieldsJson("{\"VEHICLE.speed\":20.0,\"POSITION.longitude\":121.47,\"POSITION.latitude\":31.23,"
                        + "\"VEHICLE.totalVoltage\":320.5,\"BATTERY_MIN_PARALLEL_VOLTAGE.pack1.packVoltage\":3.7}")
                .rawVsDerivedJson("{}").build());
        // 采样时间更早但接收更早的报文（不得覆盖较新状态）
        messageRepo.insertMessage(GbMessage.builder().messageId("M_OLD").id(2L).vin(VIN2).protocolVersion("2016")
                .commandFlag(2).messageType("REALTIME").samplingTime(TIME).receiveTime(TIME)
                .rawPayload(new byte[]{2}).rawHex("02").payloadLength(1).validationStatus("VALID")
                .rawFieldsJson("{\"VEHICLE.speed\":100,\"POSITION.longitude\":120.0,\"POSITION.latitude\":30.0,"
                        + "\"VEHICLE.totalVoltage\":300.0,\"BATTERY_MIN_PARALLEL_VOLTAGE.pack1.packVoltage\":3.6}")
                .derivedFieldsJson("{\"VEHICLE.speed\":10.0,\"POSITION.longitude\":120.0,\"POSITION.latitude\":30.0,"
                        + "\"VEHICLE.totalVoltage\":300.0,\"BATTERY_MIN_PARALLEL_VOLTAGE.pack1.packVoltage\":3.6}")
                .rawVsDerivedJson("{}").build());

        Map<String, Object> latest = vehicleAppService.latestState(VIN2);
        assertEquals(true, latest.get("found"));
        assertEquals("M_NEW", latest.get("messageId"));
        assertEquals("2025", latest.get("protocolVersion"));
        assertEquals(newerSample, latest.get("samplingTime"));
        assertTrue(String.valueOf(latest.get("derivedFields")).contains("20.0"));

        List<Map<String, Object>> trajectory = vehicleAppService.trajectory(VIN2, TIME.minusSeconds(1), newerSample.plusSeconds(1));
        assertEquals(2, trajectory.size());
        assertEquals("M_OLD", trajectory.get(0).get("messageId"));
        assertEquals("M_NEW", trajectory.get(1).get("messageId"));
        assertEquals(121.47, trajectory.get(1).get("longitude"));
        assertEquals("2025", trajectory.get(1).get("protocolVersion"));
        assertEquals(newerSample, trajectory.get(1).get("samplingTime"));
        List<Map<String, Object>> trajectoryRange = vehicleAppService.trajectory(VIN2, newerSample, newerSample);
        assertEquals(1, trajectoryRange.size());
        assertEquals("M_NEW", trajectoryRange.get(0).get("messageId"));

        List<Map<String, Object>> energy = vehicleAppService.energy(VIN2, TIME, newerSample);
        assertEquals(2, energy.size());
        assertEquals(320.5, energy.get(1).get("totalVoltage"));
        assertTrue(String.valueOf(energy.get(1).get("energy")).contains("packVoltage"));

        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> vehicleAppService.trajectory(VIN2, newerSample, TIME)).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> vehicleAppService.latestState("LVGBY23E3LG000099")).getErrorCode());
    }

    @Test
    @DisplayName("检测报告 CRUD 与 items 子项读写/itemCount/枚举/过滤/导出审计")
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
        ReportItemCommand item = new ReportItemCommand();
        item.setItemCategory("数据项");
        item.setItemType("整车数据");
        item.setItemCode("0x01");
        item.setTotalDataCount(100);
        item.setErrorDataCount(2);
        item.setTotalVehicleCount(10);
        item.setErrorVehicleCount(1);
        item.setDescription("子项");
        cmd.setItems(List.of(item));
        InspectionReport created = reportAppService.create(cmd, "admin");
        assertNotNull(created.getReportId());
        assertEquals("PLATFORM_JOINT", created.getReportType());
        assertEquals(1, created.getItems().size());
        assertEquals(1, created.getItemCount());
        assertEquals(2, reportAppService.detail(created.getReportId()).getItems().get(0).getErrorDataCount());

        ReportQuery query = new ReportQuery();
        query.setStandardVersion("GB/T 32960.3-2025");
        query.setReportType("PLATFORM_JOINT");
        query.setResult("PASS");
        assertEquals(1, reportAppService.list(query).getTotal());
        assertEquals(1, reportAppService.list(query).getRecords().get(0).getItemCount());

        ReportCommand update = new ReportCommand();
        update.setStandardVersion("GB/T 32960.3-2025");
        update.setTestObject("TBOX");
        update.setResult("FAIL");
        update.setReportType("THIRD_PARTY");
        ReportItemCommand item2 = new ReportItemCommand();
        item2.setItemCode("0x02");
        item2.setTotalDataCount(50);
        update.setItems(List.of(item2));
        InspectionReport updated = reportAppService.update(created.getReportId(), update, "editor");
        assertEquals("FAIL", updated.getResult());
        assertEquals(1, updated.getItems().size());
        assertEquals("0x02", updated.getItems().get(0).getItemCode());
        assertEquals(created.getCreateBy(), updated.getCreateBy());

        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> reportAppService.create(invalidTypeReport(), "admin")).getErrorCode());
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> reportAppService.detail("RPT_NONE")).getErrorCode());
        assertNotNull(reportAppService.export(query, "exporter"));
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
    @DisplayName("消息详情：raw hex/base64/parsedFields/rawVsDerived/异常/逐目标记录（新 target 字段）/补报任务；导出审计")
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
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D1").messageId("MSG_DETAIL")
                .targetId(String.valueOf(client1.getId())).status("SENT").traceId("trace-d").build());
        resendRepo.insertTask(ResendTask.builder().taskId("RT1").vin(VIN2).reason("补报").status("FAILED").build());
        resendRepo.insertItem(ResendTaskItem.builder().taskId("RT1").messageId("MSG_DETAIL")
                .targetId(String.valueOf(client1.getId())).status("SENT").build());

        MessageDetail detail = messageAppService.detail("MSG_DETAIL");
        assertEquals("MSG_DETAIL", detail.getMessage().getMessageId());
        assertEquals(1, detail.getAnomalies().size());
        assertEquals(1, detail.getDeliveries().size());
        TargetDelivery enriched = detail.getDeliveries().get(0);
        assertEquals("T1", enriched.getClientPlatformCode());
        assertEquals("SRV1", enriched.getServerPlatformCode());
        assertEquals("国家平台", enriched.getServerPlatformName());
        assertEquals(1, detail.getResendTasks().size());
        Map<String, Object> view = net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler.messageDetailView(detail);
        assertEquals("01020304", view.get("rawPayloadHex"));
        assertEquals(Base64.getEncoder().encodeToString(raw), view.get("rawPayloadBase64"));
        assertEquals(true, view.get("rawVsDerivedMarked"));
        assertTrue(((List<?>) view.get("deliveryRecords")).size() == 1);
        Map<?, ?> deliveryView = (Map<?, ?>) ((List<?>) view.get("deliveryRecords")).get(0);
        assertEquals(String.valueOf(client1.getId()), deliveryView.get("clientPlatformId"));
        assertEquals("T1", deliveryView.get("uniqueCode"));
        assertEquals("SRV1", deliveryView.get("serverPlatformCode"));
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> messageAppService.detail("NOT_EXIST")).getErrorCode());

        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        assertEquals(1, messageAppService.list(query).getTotal());
        opsProperties.setExportMaxRows(1);
        assertEquals(1, messageAppService.export(query, "exporter").size());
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
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D_ALM").messageId("MSG_A")
                .targetId(String.valueOf(client1.getId())).status("ACKED").acked(true).ackCode(1).build());
        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        query.setLevel(3);
        assertEquals(1, alarmAppService.list(query).getTotal());
        Map<String, Object> detailView = net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler.alarmDetailView(alarmAppService.detail("ALM1"));
        assertNotNull(detailView.get("beforeData"));
        assertNotNull(detailView.get("afterData"));
        assertEquals(1, ((List<?>) detailView.get("handlingRecords")).size());
        assertEquals(2, ((List<?>) detailView.get("relatedMessages")).size());
        List<?> alarmDeliveries = (List<?>) detailView.get("deliveries");
        assertEquals(1, alarmDeliveries.size());
        Map<?, ?> alarmDelivery = (Map<?, ?>) alarmDeliveries.get(0);
        assertEquals(String.valueOf(client1.getId()), alarmDelivery.get("clientPlatformId"));
        assertEquals("SRV1", alarmDelivery.get("serverPlatformCode"));
        assertEquals("T1", alarmDelivery.get("uniqueCode"));
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> alarmAppService.detail("NOPE")).getErrorCode());
        assertEquals(1, alarmAppService.export(query, "exporter").size());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "ALARM_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())));
    }

    @Test
    @DisplayName("运维总览：客户端平台连接/会话状态/服务端平台/积压/失败率/离线/证书到期/补报统计")
    void opsOverview() {
        vehicleRepo.insertVehicle(VehicleAccess.builder().vin(VIN2).accessStatus("APPROVED")
                .lastReceiveTime(Instant.now().minusSeconds(60)).rowVersion(1).deleted(false).build());
        vehicleRepo.insertVehicle(VehicleAccess.builder().vin(VIN).accessStatus("APPROVED")
                .lastReceiveTime(Instant.now().minusSeconds(7200)).rowVersion(1).deleted(false).build());
        ClientPlatform lateClient = clientRepo.findById(client2.getId()).orElseThrow();
        lateClient.setCertExpireTime(Instant.now().plusSeconds(3600));
        clientRepo.update(lateClient, 1);
        stateRepo.save(ClientPlatformState.builder().clientPlatformId(client1.getId()).state("LOGGED_IN")
                .sessionId("S1").failureCount(0).rowVersion(1).rowValid(true).build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D1").targetId("1").status("ACKED").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D2").targetId("1").status("FAILED").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D3").targetId("1").status("PENDING").build());
        deliveryRepo.insert(TargetDelivery.builder().deliveryId("D4").targetId("2").status("REJECTED").build());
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
        assertEquals(2L, overview.get("reportBacklog"));
        assertEquals(0.5, ((Number) overview.get("failureRate")).doubleValue(), 0.0001);
        assertEquals(4L, overview.get("totalDeliveries"));
        assertEquals(2L, overview.get("failedDeliveries"));
        assertEquals(1L, overview.get("offlineVehicleCount"));
        assertEquals(2, overview.get("totalVehicles"));
        assertEquals(2L, overview.get("certificateExpiringCount"), "server1 + client2 证书即将到期");
        @SuppressWarnings("unchecked")
        Map<String, Object> resendStats = (Map<String, Object>) overview.get("resendTaskStats");
        assertEquals(3, resendStats.get("total"));
        assertEquals(1L, overview.get("messageCount"));
        assertEquals(1L, overview.get("anomalyCount"));
        assertNotNull(overview.get("vehicleSessions"));
        assertNotNull(overview.get("serverPlatforms"));

        opsProperties.setVehicleOfflineMinutes(0);
        assertEquals(2L, opsAppService.overview().get("offlineVehicleCount"));
    }
}
