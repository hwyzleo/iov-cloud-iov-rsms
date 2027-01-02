package net.hwyz.iov.cloud.iov.rsms.service.application;

import com.fasterxml.jackson.databind.JsonNode;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.ReportController;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.SimulatorGateway;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportGenerateCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ReportAppService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ReportGenerationService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReportItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSimulatorProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("国标检测报告从已有数据生成（IOV-RSMS CR-006）")
class ReportGenerationTest {

    private static final String VIN = "LVGBY23E3LG000001";
    private static final String VIN2 = "LVGBY23E3LG000002";
    private static final Instant FROM = Instant.parse("2026-06-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-06-02T00:00:00Z");
    private static final Instant T = Instant.parse("2026-06-01T12:00:00Z");

    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private CountingMessageRepo messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Resend resendRepo;
    private InMemoryRsmsRepositories.Alarm alarmRepo;
    private InMemoryRsmsRepositories.ClientLoginHistory loginRepo;
    private InMemoryRsmsRepositories.ClientState stateRepo;
    private InMemoryRsmsRepositories.Report reportRepo;
    private InMemoryRsmsRepositories.ReportItem reportItemRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private FakeSimulatorGateway simulatorGateway;
    private OpsProperties opsProperties;
    private ReportGenerationService service;
    private ReportAppService reportAppService;

    @BeforeEach
    void setUp() {
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        messageRepo = new CountingMessageRepo();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        resendRepo = new InMemoryRsmsRepositories.Resend();
        alarmRepo = new InMemoryRsmsRepositories.Alarm();
        loginRepo = new InMemoryRsmsRepositories.ClientLoginHistory();
        stateRepo = new InMemoryRsmsRepositories.ClientState();
        reportRepo = new InMemoryRsmsRepositories.Report();
        reportItemRepo = new InMemoryRsmsRepositories.ReportItem();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        simulatorGateway = new FakeSimulatorGateway();
        opsProperties = new OpsProperties();
        AuditService auditService = new AuditService(auditRepo);
        service = new ReportGenerationService(reportRepo, reportItemRepo, auditService, opsProperties,
                messageRepo, deliveryRepo, loginRepo, stateRepo, resendRepo, alarmRepo, vehicleRepo,
                simulatorGateway);
        reportAppService = new ReportAppService(reportRepo, reportItemRepo, auditService, opsProperties);
    }

    // ======================= 测试辅助 =======================

    private static class CountingMessageRepo extends InMemoryRsmsRepositories.Message {
        private int reportRangeCalls;
        private int anomalyBatchCalls;

        @Override
        public List<GbMessage> listMessagesByReportTimeRange(Instant from, Instant to) {
            reportRangeCalls++;
            return super.listMessagesByReportTimeRange(from, to);
        }

        @Override
        public List<MessageAnomaly> listAnomaliesByMessageIds(Collection<String> messageIds) {
            anomalyBatchCalls++;
            return super.listAnomaliesByMessageIds(messageIds);
        }
    }

    private static class FakeSimulatorGateway extends SimulatorGateway {
        private SimulatorGateway.Result statsResult = SimulatorGateway.Result.online(defaultStats());
        private SimulatorGateway.Result framesResult = SimulatorGateway.Result.online(defaultFrames());
        private RuntimeException statsException;
        private RuntimeException framesException;
        private Map<String, String> lastFramesQuery;
        private int statsCalls;
        private int framesCalls;

        private FakeSimulatorGateway() {
            super(new RsmsSimulatorProperties(), new RestTemplate());
        }

        private static Map<String, Object> defaultStats() {
            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("totalReceived", 3);
            stats.put("validCount", 3);
            stats.put("warningCount", 0);
            stats.put("invalidCount", 0);
            stats.put("sessionCount", 1);
            return stats;
        }

        private static Map<String, Object> defaultFrames() {
            Map<String, Object> frames = new LinkedHashMap<>();
            frames.put("total", 3);
            frames.put("pageNum", 1);
            frames.put("pageSize", 5);
            frames.put("records", List.of(Map.of("id", "1"), Map.of("id", "2"), Map.of("id", "3")));
            return frames;
        }

        @Override
        public Result get(String path) {
            if ("/stats".equals(path)) {
                statsCalls++;
                if (statsException != null) throw statsException;
                return statsResult;
            }
            return super.get(path);
        }

        @Override
        public Result get(String path, Map<String, String> queryParams) {
            if ("/frames".equals(path)) {
                framesCalls++;
                lastFramesQuery = new LinkedHashMap<>(queryParams);
                if (framesException != null) throw framesException;
                return framesResult;
            }
            return super.get(path, queryParams);
        }
    }

    private ReportGenerateCommand command(Instant from, Instant to) {
        ReportGenerateCommand command = new ReportGenerateCommand();
        ReportGenerateCommand.TimeRange range = new ReportGenerateCommand.TimeRange();
        range.setFrom(from.toString());
        range.setTo(to.toString());
        command.setTimeRange(range);
        return command;
    }

    private void addVehicle(String vin, String modelCode) {
        vehicleRepo.insertVehicle(VehicleAccess.builder().vin(vin).modelCode(modelCode)
                .accessStatus("APPROVED").rowVersion(1).deleted(false).build());
    }

    private void addMessage(String messageId, String vin, String type, String status, Instant time) {
        addMessage(messageId, vin, type, status, time, "2025");
    }

    private void addMessage(String messageId, String vin, String type, String status, Instant time,
                            String protocolVersion) {
        messageRepo.insertMessage(GbMessage.builder().messageId(messageId).vin(vin)
                .protocolVersion(protocolVersion).commandFlag(2).messageType(type)
                .samplingTime(time).receiveTime(time).validationStatus(status)
                .outOfOrderFlag(false).lateFlag(false).duplicateFlag(false)
                .dedupKey("dk-" + messageId).traceId("trace-" + messageId).build());
    }

    private void addDelivery(String deliveryId, String messageId, String status) {
        deliveryRepo.insert(TargetDelivery.builder().deliveryId(deliveryId).messageId(messageId)
                .targetId("1").targetName("T1").status(status).acked("ACKED".equals(status))
                .vin(VIN).deliveryKind("INITIAL").build());
    }

    private void addAlarm(String alarmId, String vin, int level, Instant time, boolean covered, boolean acked) {
        alarmRepo.insertAlarm(AlarmEvent.builder().alarmId(alarmId).vin(vin)
                .alarmType("HIGHEST_LEVEL").level(level).status("OPEN").occurredTime(time)
                .beforeDataJson(covered ? "{\"before\":true}" : null)
                .afterDataJson(covered ? "{\"after\":true}" : null)
                .ackStatus(acked ? "ACKED" : null)
                .deliveryStatus(acked ? "ACKED" : null)
                .handled(acked).build());
    }

    private void addWindow(String windowId, String vin, String kind, Instant start, Instant end,
                           Integer required, Integer actual, boolean satisfied) {
        alarmRepo.insertWindow(MonitoringWindow.builder().windowId(windowId).vin(vin).kind(kind)
                .startTime(start).endTime(end).requiredSampleCount(required).actualSampleCount(actual)
                .coverageSatisfied(satisfied).status("CLOSED").build());
    }

    private void addLogin(long id, Instant time, int result) {
        loginRepo.insert(ClientPlatformLoginHistory.builder().clientPlatformId(1L).username("u1")
                .loginTime(time).loginResult(result).loginSn(1).build());
    }

    private void addResendTask(String taskId, String vin, Instant createdAt, Integer total,
                               Integer success, Integer failed, Integer sent, Integer notResendable, String status) {
        resendRepo.insertTask(ResendTask.builder().taskId(taskId).vin(vin).createdAt(createdAt)
                .startTime(createdAt).createTime(createdAt).totalCount(total).successCount(success)
                .failedCount(failed).sentCount(sent).notResendableCount(notResendable)
                .reason("补报").status(status).build());
    }

    private void seedFullPassData() {
        addVehicle(VIN, "M1");
        addMessage("M-LOGIN", VIN, "LOGIN", "VALID", T);
        addMessage("M-LOGOUT", VIN, "LOGOUT", "VALID", T.plusSeconds(10));
        addMessage("M-REALTIME", VIN, "REALTIME", "VALID", T.plusSeconds(20));
        addMessage("M-RESEND", VIN, "RESEND", "VALID", T.plusSeconds(30));
        addDelivery("D-REALTIME", "M-REALTIME", "ACKED");
        addAlarm("ALM1", VIN, 3, T.plusSeconds(25), true, true);
        addWindow("W1", VIN, "POWER_DOWN", T.minusSeconds(30), T.plusSeconds(60), 2, 2, true);
        addLogin(1L, T.plusSeconds(5), 1);
        stateRepo.save(ClientPlatformState.builder().clientPlatformId(1L).state("LOGGED_IN")
                .sessionId("S1").rowVersion(1).rowValid(true).build());
        addResendTask("RT1", VIN, T.plusSeconds(1), 1, 1, 0, 1, 0, "COMPLETED");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseObject(String json) {
        Object parsed = JsonUtils.parseObject(json);
        assertNotNull(parsed, "JSON 应可解析: " + json);
        assertInstanceOf(Map.class, parsed);
        return (Map<String, Object>) parsed;
    }

    private List<Map<String, Object>> parseDefects(InspectionReport report) {
        Object parsed = JsonUtils.parseObject(report.getDefects());
        assertInstanceOf(List.class, parsed);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object item : (List<?>) parsed) {
            assertInstanceOf(Map.class, item);
            out.add((Map<String, Object>) item);
        }
        return out;
    }

    private Map<String, String> caseStatuses(InspectionReport report) {
        Map<String, Object> cases = parseObject(report.getCases());
        List<?> list = (List<?>) cases.get("cases");
        Map<String, String> out = new LinkedHashMap<>();
        for (Object item : list) {
            Map<?, ?> map = (Map<?, ?>) item;
            out.put(String.valueOf(map.get("code")), String.valueOf(map.get("status")));
        }
        return out;
    }

    // ======================= 测试用例 =======================

    @Test
    @DisplayName("全 PASS：有数据且模拟器在线无异常 → result=PASS，INTERNAL，items/cases/evidence/audit 完整，原始数据不改")
    void fullPassScenario() {
        seedFullPassData();
        int messagesBefore = messageRepo.messages.size();
        int anomaliesBefore = messageRepo.anomalies.size();
        int deliveriesBefore = deliveryRepo.deliveries.size();
        int alarmsBefore = alarmRepo.alarms.size();
        int windowsBefore = alarmRepo.windows.size();
        int tasksBefore = resendRepo.tasks.size();
        int loginsBefore = loginRepo.histories.size();

        ReportGenerateCommand command = command(FROM, TO);
        command.setVin(VIN);
        Map<String, Object> response = service.generate(command, "tester");

        String reportId = (String) response.get("reportId");
        assertNotNull(reportId);
        assertTrue(reportId.startsWith("RPT"));
        assertEquals("PASS", response.get("result"));

        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) response.get("summary");
        assertEquals(reportId, summary.get("reportId"));
        assertEquals("PASS", summary.get("result"));
        assertEquals("GB/T 32960.4-2025", summary.get("standardVersion"));
        assertEquals(VIN, summary.get("testObject"));
        assertEquals(4L, ((Number) summary.get("messageCount")).longValue());
        assertEquals(0L, ((Number) summary.get("anomalyCount")).longValue());
        assertEquals(1L, ((Number) summary.get("alarmCount")).longValue());
        assertEquals(1L, ((Number) summary.get("deliveryCount")).longValue());
        assertEquals(true, summary.get("simulatorAvailable"));
        assertNotNull(summary.get("generatedAt"));
        @SuppressWarnings("unchecked")
        Map<String, Object> caseCounts = (Map<String, Object>) summary.get("caseStatus");
        assertEquals(9L, ((Number) caseCounts.get("PASS")).longValue());

        assertEquals(1, reportRepo.reports.size());
        InspectionReport report = reportRepo.reports.get(0);
        assertEquals(reportId, report.getReportId());
        assertEquals("INTERNAL", report.getReportType());
        assertEquals("PASS", report.getResult());
        assertEquals("GB/T 32960.4-2025", report.getStandardVersion());
        assertEquals(VIN, report.getTestObject());
        assertEquals("M1", report.getModelCode());
        assertNull(report.getReportFile());
        assertEquals("tester", report.getCreateBy());
        assertNotNull(parseObject(report.getEnvironment()));
        Map<String, Object> evidence = parseObject(report.getEvidence());
        assertTrue(evidence.keySet().containsAll(List.of("scope", "generatedAt", "dataQuality",
                "platformJoint", "regulatoryEvents", "simulator", "consistency")));
        @SuppressWarnings("unchecked")
        Map<String, Object> scope = (Map<String, Object>) evidence.get("scope");
        assertEquals(VIN, scope.get("vin"));
        assertEquals("M1", scope.get("modelCode"));
        assertNull(scope.get("protocolVersion"));
        assertNotNull(scope.get("timeRange"));
        @SuppressWarnings("unchecked")
        Map<String, Object> simulatorEvidence = (Map<String, Object>) evidence.get("simulator");
        assertEquals(true, simulatorEvidence.get("included"));
        assertEquals(true, simulatorEvidence.get("available"));
        assertTrue(parseDefects(report).isEmpty(), "全 PASS 不应有缺陷");

        Map<String, String> statuses = caseStatuses(report);
        assertEquals(Set.of("VEHICLE_LOGIN_LOGOUT", "REALTIME_REPORT", "DATA_RESEND", "FAULT_ALARM",
                "ALARM_RESEND", "POWER_DOWN_MONITORING", "PLATFORM_LOGIN_LOGOUT", "PLATFORM_FORWARD",
                "SIMULATOR_SELF_CHECK"), statuses.keySet());
        assertTrue(statuses.values().stream().allMatch("PASS"::equals), "所有 case 应 PASS: " + statuses);

        List<InspectionReportItem> items = reportItemRepo.listByReportId(reportId);
        assertTrue(items.stream().anyMatch(i -> "DATA_QUALITY".equals(i.getItemCategory())
                && "MESSAGE_TOTAL".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "DATA_QUALITY".equals(i.getItemCategory())
                && "FIELD_ANOMALY".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "DATA_QUALITY".equals(i.getItemCategory())
                && "ORDERING".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "PLATFORM_JOINT".equals(i.getItemCategory())
                && "FORWARD_DELIVERY".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "PLATFORM_JOINT".equals(i.getItemCategory())
                && "PLATFORM_LOGIN".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "PLATFORM_JOINT".equals(i.getItemCategory())
                && "RESEND_TASK".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "ALARM_MONITOR".equals(i.getItemCategory())
                && "ALARM_EVENT".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "ALARM_MONITOR".equals(i.getItemCategory())
                && "MONITORING".equals(i.getItemType())));
        assertTrue(items.stream().anyMatch(i -> "SIMULATOR".equals(i.getItemCategory())
                && "SELF_CHECK".equals(i.getItemType())));
        List<InspectionReportItem> caseItems = items.stream()
                .filter(i -> "CONSISTENCY".equals(i.getItemCategory()) && "CASE".equals(i.getItemType()))
                .collect(Collectors.toList());
        assertEquals(9, caseItems.size());
        assertTrue(caseItems.stream().allMatch(i -> i.getErrorDataCount() == 0
                && i.getTotalDataCount() == 1 && i.getDescription().contains("PASS")));
        InspectionReportItem totalItem = items.stream()
                .filter(i -> "MESSAGE_TOTAL".equals(i.getItemType())).findFirst().orElseThrow();
        assertEquals(4, totalItem.getTotalDataCount());
        assertEquals(0, totalItem.getErrorDataCount());
        assertTrue(totalItem.getDescription().contains("VALID=4"));
        assertTrue(totalItem.getDescription().contains("WARNING=0"));
        assertTrue(totalItem.getDescription().contains("INVALID=0"));

        AuditLog audit = auditRepo.logs.stream().filter(l -> "REPORT_GENERATE".equals(l.getAction()))
                .findFirst().orElseThrow();
        assertEquals("tester", audit.getOperator());
        assertEquals("REPORT", audit.getObjectType());
        assertEquals(reportId, audit.getObjectId());
        Map<String, Object> auditAfter = parseObject(audit.getAfterValue());
        assertEquals(reportId, auditAfter.get("reportId"));
        assertEquals("PASS", auditAfter.get("result"));
        assertNotNull(auditAfter.get("scope"));
        Map<String, Object> auditParams = (Map<String, Object>) auditAfter.get("params");
        assertEquals(VIN, auditParams.get("vin"));
        assertEquals(true, auditParams.get("includeSimulator"));
        assertEquals(4L, ((Number) auditAfter.get("messageCount")).longValue());
        assertEquals(0L, ((Number) auditAfter.get("anomalyCount")).longValue());
        assertEquals(items.size(), ((Number) auditAfter.get("itemCount")).intValue());

        // 原始数据未被修改/删除
        assertEquals(messagesBefore, messageRepo.messages.size());
        assertEquals(anomaliesBefore, messageRepo.anomalies.size());
        assertEquals(deliveriesBefore, deliveryRepo.deliveries.size());
        assertEquals(alarmsBefore, alarmRepo.alarms.size());
        assertEquals(windowsBefore, alarmRepo.windows.size());
        assertEquals(tasksBefore, resendRepo.tasks.size());
        assertEquals(loginsBefore, loginRepo.histories.size());
        assertEquals("VALID", messageRepo.messages.get("M-REALTIME").getValidationStatus());
        assertEquals("{\"before\":true}", alarmRepo.alarms.get(0).getBeforeDataJson());
        assertEquals(1, reportRepo.reports.size());
        assertEquals(1, messageRepo.reportRangeCalls);
        assertEquals(1, simulatorGateway.statsCalls);
        assertEquals(1, simulatorGateway.framesCalls);
        assertNotNull(simulatorGateway.lastFramesQuery.get("vin"));
        assertNotNull(simulatorGateway.lastFramesQuery.get("startTime"));
        assertNotNull(simulatorGateway.lastFramesQuery.get("endTime"));
        assertEquals("5", simulatorGateway.lastFramesQuery.get("pageSize"));
    }

    @Test
    @DisplayName("含 INVALID/WARNING/异常/失败 → 无 INSUFFICIENT 时 result=PARTIAL，defects 与 items error 计数正确，evidence 不含原始明细")
    void partialScenario() {
        addVehicle(VIN, "M1");
        addMessage("M-LOGIN", VIN, "LOGIN", "VALID", T);
        addMessage("M-LOGOUT", VIN, "LOGOUT", "VALID", T.plusSeconds(10));
        addMessage("M-REALTIME", VIN, "REALTIME", "INVALID", T.plusSeconds(20));
        addMessage("M-RESEND", VIN, "RESEND", "INVALID", T.plusSeconds(30));
        addMessage("M-WARN", VIN, "REALTIME", "WARNING", T.plusSeconds(40));
        addDelivery("D-REALTIME", "M-REALTIME", "FAILED");
        addAlarm("ALM1", VIN, 3, T.plusSeconds(25), true, true);
        addWindow("W1", VIN, "POWER_DOWN", T.minusSeconds(30), T.plusSeconds(60), 2, 2, true);
        addLogin(1L, T.plusSeconds(5), 1);
        addLogin(2L, T.plusSeconds(6), 0);
        addResendTask("RT1", VIN, T.plusSeconds(1), 1, 0, 1, 0, 0, "FAILED");
        for (int i = 0; i < 5; i++) {
            messageRepo.insertAnomaly(MessageAnomaly.builder().anomalyId("A" + i).messageId("M-REALTIME")
                    .vin(VIN).protocolVersion("2025").anomalyType("FIELD_OUT_OF_RANGE")
                    .fieldName("batteryVoltage" + i).rawValue("SECRET_RAW_VALUE_" + i)
                    .rawHex("DEADBEEF").detail("RAW_DETAIL_SHOULD_NOT_APPEAR").build());
        }
        simulatorGateway.statsResult = SimulatorGateway.Result.online(Map.of(
                "totalReceived", 2, "validCount", 1, "warningCount", 1, "invalidCount", 0));
        simulatorGateway.framesResult = SimulatorGateway.Result.online(Map.of(
                "total", 2, "records", List.of(Map.of("id", "1"), Map.of("id", "2"))));

        ReportGenerateCommand command = command(FROM, TO);
        command.setVin(VIN);
        Map<String, Object> response = service.generate(command, "tester");
        String reportId = (String) response.get("reportId");
        assertEquals("PARTIAL", response.get("result"));
        InspectionReport report = reportRepo.findById(reportId).orElseThrow();
        assertEquals("PARTIAL", report.getResult());

        Map<String, String> statuses = caseStatuses(report);
        assertFalse(statuses.containsValue("INSUFFICIENT"), "不应有 INSUFFICIENT: " + statuses);
        assertEquals("PARTIAL", statuses.get("REALTIME_REPORT"));
        assertEquals("PARTIAL", statuses.get("DATA_RESEND"));
        assertEquals("PARTIAL", statuses.get("PLATFORM_LOGIN_LOGOUT"));
        assertEquals("PARTIAL", statuses.get("PLATFORM_FORWARD"));
        assertEquals("PARTIAL", statuses.get("SIMULATOR_SELF_CHECK"));
        assertEquals("PASS", statuses.get("FAULT_ALARM"));
        assertEquals("PASS", statuses.get("ALARM_RESEND"));
        assertEquals("PASS", statuses.get("POWER_DOWN_MONITORING"));

        List<Map<String, Object>> defects = parseDefects(report);
        Set<String> defectCodes = defects.stream().map(d -> String.valueOf(d.get("code")))
                .collect(Collectors.toSet());
        assertTrue(defectCodes.contains("INVALID_MESSAGE"));
        assertTrue(defectCodes.contains("WARNING_MESSAGE"));
        assertTrue(defectCodes.contains("FIELD_ANOMALY"));
        assertTrue(defectCodes.contains("DELIVERY_FAILED"));
        assertTrue(defectCodes.contains("PLATFORM_LOGIN_FAILED"));
        assertTrue(defectCodes.contains("RESEND_TASK_FAILED"));
        assertTrue(defectCodes.contains("SIMULATOR_ABNORMAL"));
        String defectsJson = report.getDefects();
        assertTrue(defectsJson.contains("INVALID"));
        assertTrue(defectsJson.contains("失败"));
        assertTrue(defectsJson.contains("异常"));

        assertFalse(report.getEvidence().contains("SECRET_RAW_VALUE"));
        assertFalse(report.getEvidence().contains("DEADBEEF"));
        assertFalse(report.getEvidence().contains("RAW_DETAIL_SHOULD_NOT_APPEAR"));
        assertEquals(1, messageRepo.anomalyBatchCalls, "异常必须按消息 ID 批量一次查询");

        List<InspectionReportItem> items = reportItemRepo.listByReportId(reportId);
        Map<String, InspectionReportItem> byKey = items.stream()
                .collect(Collectors.toMap(i -> i.getItemCategory() + ":" + i.getItemType() + ":"
                        + (i.getItemCode() == null ? "" : i.getItemCode()), i -> i));
        assertEquals(2, byKey.get("DATA_QUALITY:MESSAGE_TOTAL:").getErrorDataCount());
        assertEquals(5, byKey.get("DATA_QUALITY:FIELD_ANOMALY:").getTotalDataCount());
        assertEquals(1, byKey.get("DATA_QUALITY:FIELD_ANOMALY:").getErrorDataCount());
        assertEquals(1, byKey.get("PLATFORM_JOINT:FORWARD_DELIVERY:").getErrorDataCount());
        assertEquals(1, byKey.get("PLATFORM_JOINT:PLATFORM_LOGIN:").getErrorDataCount());
        assertEquals(1, byKey.get("PLATFORM_JOINT:RESEND_TASK:").getErrorDataCount());
        assertEquals(0, byKey.get("SIMULATOR:SELF_CHECK:").getErrorDataCount());
        assertTrue(byKey.get("CONSISTENCY:CASE:REALTIME_REPORT").getDescription().contains("PARTIAL"));
        assertEquals(1, byKey.get("CONSISTENCY:CASE:REALTIME_REPORT").getErrorDataCount());
    }

    @Test
    @DisplayName("仅有 WARNING 或非 REALTIME 异常时所有 case PASS 但 result 仍为 PARTIAL")
    void warningAndNonRealtimeAnomalyStillPartial() {
        seedFullPassData();
        messageRepo.messages.get("M-REALTIME").setValidationStatus("WARNING");
        messageRepo.insertAnomaly(MessageAnomaly.builder().anomalyId("A1").messageId("M-LOGIN")
                .vin(VIN).anomalyType("ABNORMAL_VALUE").fieldName("speed").rawValue("raw").build());
        ReportGenerateCommand command = command(FROM, TO);
        command.setVin(VIN);
        Map<String, Object> response = service.generate(command, "tester");
        assertEquals("PARTIAL", response.get("result"));
        InspectionReport report = reportRepo.findById((String) response.get("reportId")).orElseThrow();
        Map<String, String> statuses = caseStatuses(report);
        assertTrue(statuses.values().stream().allMatch("PASS"::equals), "cases 应全 PASS: " + statuses);
        List<Map<String, Object>> defects = parseDefects(report);
        assertTrue(defects.stream().anyMatch(d -> "WARNING_MESSAGE".equals(d.get("code"))));
        assertTrue(defects.stream().anyMatch(d -> "FIELD_ANOMALY".equals(d.get("code"))));
    }

    @Test
    @DisplayName("空数据范围：仍生成报告且 result=PENDING，所有适用 case INSUFFICIENT，items 0 计数/证据不足，不伪造")
    void emptyDataScenario() {
        ReportGenerateCommand command = command(FROM, TO);
        command.setIncludeSimulator(false);
        Map<String, Object> response = service.generate(command, "tester");
        assertEquals("PENDING", response.get("result"));
        InspectionReport report = reportRepo.findById((String) response.get("reportId")).orElseThrow();
        assertEquals("PENDING", report.getResult());
        assertEquals("全部车辆", report.getTestObject());
        assertEquals("INTERNAL", report.getReportType());
        Map<String, String> statuses = caseStatuses(report);
        assertEquals(8, statuses.size());
        assertFalse(statuses.containsKey("SIMULATOR_SELF_CHECK"));
        assertTrue(statuses.values().stream().allMatch("INSUFFICIENT"::equals), statuses.toString());
        @SuppressWarnings("unchecked")
        Map<String, Object> evidence = parseObject(report.getEvidence());
        @SuppressWarnings("unchecked")
        Map<String, Object> simulator = (Map<String, Object>) evidence.get("simulator");
        assertEquals(false, simulator.get("included"));
        assertEquals(false, simulator.get("available"));
        assertEquals("未启用模拟平台自验证", simulator.get("message"));
        assertTrue(report.getEvidence().contains("\"messageCount\":0"));
        assertTrue(report.getDefects().contains("证据不足"));

        List<InspectionReportItem> items = reportItemRepo.listByReportId(report.getReportId());
        assertTrue(items.stream().noneMatch(i -> "SIMULATOR".equals(i.getItemCategory())));
        InspectionReportItem messageTotal = items.stream()
                .filter(i -> "MESSAGE_TOTAL".equals(i.getItemType())).findFirst().orElseThrow();
        assertEquals(0, messageTotal.getTotalDataCount());
        assertEquals(0, messageTotal.getErrorDataCount());
        assertEquals(0, messageTotal.getTotalVehicleCount());
        assertTrue(messageTotal.getDescription().contains("证据不足"));
        InspectionReportItem alarmEvent = items.stream()
                .filter(i -> "ALARM_EVENT".equals(i.getItemType())).findFirst().orElseThrow();
        assertEquals(0, alarmEvent.getTotalDataCount());
        assertTrue(alarmEvent.getDescription().contains("证据不足"));
        List<InspectionReportItem> cases = items.stream()
                .filter(i -> "CONSISTENCY".equals(i.getItemCategory())).collect(Collectors.toList());
        assertEquals(8, cases.size());
        assertTrue(cases.stream().allMatch(i -> i.getDescription().contains("证据不足")
                && i.getErrorDataCount() == 1 && i.getTotalVehicleCount() == 0));
    }

    @Test
    @DisplayName("任一 case INSUFFICIENT（缺报警）→ 即使其它数据齐全仍为 PENDING")
    void anyInsufficientCaseMakesPending() {
        addVehicle(VIN, "M1");
        addMessage("M-LOGIN", VIN, "LOGIN", "VALID", T);
        addMessage("M-LOGOUT", VIN, "LOGOUT", "VALID", T.plusSeconds(10));
        addMessage("M-REALTIME", VIN, "REALTIME", "VALID", T.plusSeconds(20));
        addMessage("M-RESEND", VIN, "RESEND", "VALID", T.plusSeconds(30));
        addDelivery("D-REALTIME", "M-REALTIME", "ACKED");
        addWindow("W1", VIN, "POWER_DOWN", T.minusSeconds(30), T.plusSeconds(60), 2, 2, true);
        addLogin(1L, T.plusSeconds(5), 1);
        addResendTask("RT1", VIN, T.plusSeconds(1), 1, 1, 0, 1, 0, "COMPLETED");
        ReportGenerateCommand command = command(FROM, TO);
        command.setVin(VIN);
        command.setIncludeSimulator(false);
        Map<String, Object> response = service.generate(command, "tester");
        assertEquals("PENDING", response.get("result"));
        Map<String, String> statuses = caseStatuses(reportRepo.findById((String) response.get("reportId")).orElseThrow());
        assertEquals("INSUFFICIENT", statuses.get("FAULT_ALARM"));
        assertEquals("INSUFFICIENT", statuses.get("ALARM_RESEND"));
        assertEquals("PASS", statuses.get("VEHICLE_LOGIN_LOGOUT"));
        assertEquals("PASS", statuses.get("PLATFORM_FORWARD"));
    }

    @Test
    @DisplayName("模拟器离线/404/非法/异常均不阻塞：evidence=模拟器数据未获取，SIMULATOR_SELF_CHECK=INSUFFICIENT，result=PENDING")
    void simulatorUnavailableVariants() {
        seedFullPassData();
        List<java.util.function.Consumer<FakeSimulatorGateway>> modes = List.of(
                g -> g.statsResult = SimulatorGateway.Result.offline(),
                g -> g.framesResult = SimulatorGateway.Result.notFound("模拟器资源不存在"),
                g -> g.statsResult = SimulatorGateway.Result.invalid("参数非法"),
                g -> g.statsException = new RuntimeException("boom"),
                g -> g.framesException = new RuntimeException("timeout"));
        int idx = 0;
        for (java.util.function.Consumer<FakeSimulatorGateway> mode : modes) {
            simulatorGateway = new FakeSimulatorGateway();
            mode.accept(simulatorGateway);
            AuditService auditService = new AuditService(auditRepo);
            service = new ReportGenerationService(reportRepo, reportItemRepo, auditService, opsProperties,
                    messageRepo, deliveryRepo, loginRepo, stateRepo, resendRepo, alarmRepo, vehicleRepo,
                    simulatorGateway);
            ReportGenerateCommand command = command(FROM, TO);
            command.setVin(VIN);
            Map<String, Object> response = service.generate(command, "tester");
            assertEquals("PENDING", response.get("result"), "mode " + idx);
            String reportId = (String) response.get("reportId");
            InspectionReport report = reportRepo.findById(reportId).orElseThrow();
            @SuppressWarnings("unchecked")
            Map<String, Object> evidence = parseObject(report.getEvidence());
            @SuppressWarnings("unchecked")
            Map<String, Object> simulator = (Map<String, Object>) evidence.get("simulator");
            assertEquals(true, simulator.get("included"));
            assertEquals(false, simulator.get("available"));
            assertEquals("模拟器数据未获取", simulator.get("message"));
            assertEquals("\"message\":\"模拟器数据未获取\"", "\"message\":\"" + simulator.get("message") + "\"");
            Map<String, String> statuses = caseStatuses(report);
            assertEquals("INSUFFICIENT", statuses.get("SIMULATOR_SELF_CHECK"));
            assertEquals("PASS", statuses.get("VEHICLE_LOGIN_LOGOUT"));
            assertTrue(report.getDefects().contains("模拟器数据未获取"));
            idx++;
        }
    }

    @Test
    @DisplayName("includeSimulator=false：不产生 simulator case/evidence.included=false 且不影响 result 规则")
    void simulatorDisabledDoesNotAffectResult() {
        seedFullPassData();
        ReportGenerateCommand command = command(FROM, TO);
        command.setVin(VIN);
        command.setIncludeSimulator(false);
        Map<String, Object> response = service.generate(command, "tester");
        assertEquals("PASS", response.get("result"));
        InspectionReport report = reportRepo.findById((String) response.get("reportId")).orElseThrow();
        Map<String, String> statuses = caseStatuses(report);
        assertEquals(8, statuses.size());
        assertFalse(statuses.containsKey("SIMULATOR_SELF_CHECK"));
        @SuppressWarnings("unchecked")
        Map<String, Object> evidence = parseObject(report.getEvidence());
        @SuppressWarnings("unchecked")
        Map<String, Object> simulator = (Map<String, Object>) evidence.get("simulator");
        assertEquals(false, simulator.get("included"));
        assertEquals(false, simulator.get("available"));
        assertEquals("未启用模拟平台自验证", simulator.get("message"));
        assertEquals(0, simulatorGateway.statsCalls);
        assertEquals(0, simulatorGateway.framesCalls);
        List<InspectionReportItem> items = reportItemRepo.listByReportId(report.getReportId());
        assertTrue(items.stream().noneMatch(i -> "SIMULATOR".equals(i.getItemCategory())
                || "SIMULATOR_SELF_CHECK".equals(i.getItemCode())));
    }

    @Test
    @DisplayName("timeRange 默认近 7 天；vin 忽略大小写精确过滤且 scope 保存原样 trim 值；不做 like 模糊匹配")
    void defaultTimeRangeAndVinExactFilter() {
        Instant now = Instant.now();
        addMessage("M-RECENT", VIN, "REALTIME", "VALID", now.minusSeconds(3600));
        addMessage("M-OLD", VIN, "REALTIME", "VALID", now.minus(Duration.ofDays(8)));
        addMessage("M-OTHER", VIN2, "REALTIME", "VALID", now.minusSeconds(3600));

        Instant before = Instant.now();
        ReportGenerateCommand command = new ReportGenerateCommand();
        command.setVin("  " + VIN.toLowerCase() + "  ");
        command.setIncludeSimulator(false);
        Map<String, Object> response = service.generate(command, "tester");
        Instant after = Instant.now();

        InspectionReport report = reportRepo.findById((String) response.get("reportId")).orElseThrow();
        @SuppressWarnings("unchecked")
        Map<String, Object> evidence = parseObject(report.getEvidence());
        @SuppressWarnings("unchecked")
        Map<String, Object> scope = (Map<String, Object>) evidence.get("scope");
        assertEquals(VIN.toLowerCase(), scope.get("vin"), "scope.vin 应为 trim 后原样值");
        @SuppressWarnings("unchecked")
        Map<String, Object> timeRange = (Map<String, Object>) scope.get("timeRange");
        Instant from = Instant.parse(String.valueOf(timeRange.get("from")));
        Instant to = Instant.parse(String.valueOf(timeRange.get("to")));
        assertEquals(Duration.ofDays(7), Duration.between(from, to));
        assertFalse(to.isBefore(before));
        assertFalse(to.isAfter(after));
        @SuppressWarnings("unchecked")
        Map<String, Object> dataQuality = (Map<String, Object>) evidence.get("dataQuality");
        assertEquals(1L, ((Number) dataQuality.get("messageCount")).longValue(),
                "仅近 7 天内且 VIN 精确匹配的消息");
        assertEquals(VIN.toLowerCase(), report.getTestObject());

        // 模糊/不完整 VIN 不应命中
        ReportGenerateCommand partialVin = new ReportGenerateCommand();
        partialVin.setVin("LVGBY23E");
        partialVin.setIncludeSimulator(false);
        Map<String, Object> emptyResponse = service.generate(partialVin, "tester");
        assertEquals("PENDING", emptyResponse.get("result"));
        @SuppressWarnings("unchecked")
        Map<String, Object> emptySummary = (Map<String, Object>) emptyResponse.get("summary");
        assertEquals(0L, ((Number) emptySummary.get("messageCount")).longValue());
    }

    @Test
    @DisplayName("modelCode / protocolVersion 过滤与交集；车型无车辆或未知 VIN 为空")
    void modelCodeAndProtocolFilters() {
        addVehicle(VIN, "M1");
        addVehicle(VIN2, "M2");
        addMessage("M1-2025", VIN, "REALTIME", "VALID", T);
        addMessage("M2-2025", VIN2, "REALTIME", "VALID", T);
        addMessage("M1-2016", VIN, "REALTIME", "VALID", T, "2016");

        ReportGenerateCommand byModel = command(FROM, TO);
        byModel.setModelCode(" M1 ");
        byModel.setIncludeSimulator(false);
        Map<String, Object> r1 = service.generate(byModel, "tester");
        InspectionReport report1 = reportRepo.findById((String) r1.get("reportId")).orElseThrow();
        assertEquals("车型 M1", report1.getTestObject());
        assertEquals("M1", report1.getModelCode());
        @SuppressWarnings("unchecked")
        Map<String, Object> summary1 = (Map<String, Object>) r1.get("summary");
        assertEquals(2L, ((Number) summary1.get("messageCount")).longValue());

        ReportGenerateCommand byProtocol = command(FROM, TO);
        byProtocol.setProtocolVersion("2016");
        byProtocol.setIncludeSimulator(false);
        Map<String, Object> r2 = service.generate(byProtocol, "tester");
        @SuppressWarnings("unchecked")
        Map<String, Object> summary2 = (Map<String, Object>) r2.get("summary");
        assertEquals(1L, ((Number) summary2.get("messageCount")).longValue());

        ReportGenerateCommand unknownModel = command(FROM, TO);
        unknownModel.setModelCode("M9");
        unknownModel.setIncludeSimulator(false);
        Map<String, Object> r3 = service.generate(unknownModel, "tester");
        @SuppressWarnings("unchecked")
        Map<String, Object> summary3 = (Map<String, Object>) r3.get("summary");
        assertEquals(0L, ((Number) summary3.get("messageCount")).longValue());
        assertEquals("PENDING", r3.get("result"));

        ReportGenerateCommand intersectionEmpty = command(FROM, TO);
        intersectionEmpty.setVin(VIN2);
        intersectionEmpty.setModelCode("M1");
        intersectionEmpty.setIncludeSimulator(false);
        Map<String, Object> r4 = service.generate(intersectionEmpty, "tester");
        @SuppressWarnings("unchecked")
        Map<String, Object> summary4 = (Map<String, Object>) r4.get("summary");
        assertEquals(0L, ((Number) summary4.get("messageCount")).longValue());

        ReportGenerateCommand unknownVin = command(FROM, TO);
        unknownVin.setVin("LVGUNKNOWN0000001");
        unknownVin.setIncludeSimulator(false);
        Map<String, Object> r5 = service.generate(unknownVin, "tester");
        @SuppressWarnings("unchecked")
        Map<String, Object> summary5 = (Map<String, Object>) r5.get("summary");
        assertEquals(0L, ((Number) summary5.get("messageCount")).longValue());
        assertEquals("PENDING", r5.get("result"));
    }

    @Test
    @DisplayName("Command 默认值/毫秒时间解析/非法时间与 from>to 抛 610001")
    void commandDefaultsAndTimeValidation() {
        ReportGenerateCommand command = new ReportGenerateCommand();
        assertEquals(true, command.getIncludeSimulator());
        assertEquals("GB/T 32960.4-2025", command.getStandardVersion());

        ReportGenerateCommand invalidFormat = new ReportGenerateCommand();
        ReportGenerateCommand.TimeRange badRange = new ReportGenerateCommand.TimeRange();
        badRange.setFrom("not-a-time");
        invalidFormat.setTimeRange(badRange);
        RsmsException e1 = assertThrows(RsmsException.class, () -> service.generate(invalidFormat, "tester"));
        assertEquals("610001", e1.getErrorCode().getCode());

        ReportGenerateCommand reversed = command(TO, FROM);
        RsmsException e2 = assertThrows(RsmsException.class, () -> service.generate(reversed, "tester"));
        assertEquals("610001", e2.getErrorCode().getCode());

        ReportGenerateCommand millis = new ReportGenerateCommand();
        ReportGenerateCommand.TimeRange millisRange = new ReportGenerateCommand.TimeRange();
        millisRange.setFrom(String.valueOf(FROM.toEpochMilli()));
        millisRange.setTo(String.valueOf(TO.toEpochMilli()));
        millis.setTimeRange(millisRange);
        millis.setIncludeSimulator(false);
        Map<String, Object> response = service.generate(millis, "tester");
        assertNotNull(response.get("reportId"));

        // includeSimulator 显式为 null 时按默认 true 处理（产生 simulator case）
        ReportGenerateCommand nullSimulator = command(FROM, TO);
        nullSimulator.setIncludeSimulator(null);
        Map<String, Object> r2 = service.generate(nullSimulator, "tester");
        InspectionReport report2 = reportRepo.findById((String) r2.get("reportId")).orElseThrow();
        assertTrue(caseStatuses(report2).containsKey("SIMULATOR_SELF_CHECK"));
    }

    @Test
    @DisplayName("Controller：POST /reports/generate 权限复用 report:add、返回 reportId/result/summary，详情 reportView 含 items/environment/cases/evidence/defects")
    void controllerGenerateAndReportView() throws Exception {
        Method method = ReportController.class.getMethod("generate", ReportGenerateCommand.class);
        RequiresPermissions permission = method.getAnnotation(RequiresPermissions.class);
        assertNotNull(permission);
        assertEquals(1, permission.value().length);
        assertEquals("iov:rsms:report:add", permission.value()[0]);

        seedFullPassData();
        ReportController controller = new ReportController(reportAppService, service);
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();

        MvcResult result = mockMvc.perform(post("/api/mpt/rsms/v1/reports/generate")
                        .contentType("application/json")
                        .content("{\"vin\":\"" + VIN + "\",\"timeRange\":{\"from\":\"" + FROM
                                + "\",\"to\":\"" + TO + "\"},\"includeSimulator\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportId").exists())
                .andExpect(jsonPath("$.data.result").value("PASS"))
                .andExpect(jsonPath("$.data.summary.reportId").exists())
                .andExpect(jsonPath("$.data.summary.standardVersion").value("GB/T 32960.4-2025"))
                .andExpect(jsonPath("$.data.summary.messageCount").value(4))
                .andReturn();
        JsonNode body = JsonUtils.mapper().readTree(result.getResponse().getContentAsString());
        String reportId = body.get("data").get("reportId").asText();

        mockMvc.perform(get("/api/mpt/rsms/v1/reports/" + reportId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportId").value(reportId))
                .andExpect(jsonPath("$.data.reportType").value("INTERNAL"))
                .andExpect(jsonPath("$.data.result").value("PASS"))
                .andExpect(jsonPath("$.data.environment").exists())
                .andExpect(jsonPath("$.data.cases").exists())
                .andExpect(jsonPath("$.data.evidence").exists())
                .andExpect(jsonPath("$.data.defects").exists())
                .andExpect(jsonPath("$.data.items[0].itemCategory").exists())
                .andExpect(jsonPath("$.data.itemCount").value(18));

        mockMvc.perform(post("/api/mpt/rsms/v1/reports/generate")
                        .contentType("application/json")
                        .content("{\"timeRange\":{\"from\":\"bad-time\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("批量化与证据控制：批量一次异常查询、TopN 聚合、evidence 不包含原始明细/报文")
    void batchAnomalyAndEvidenceSizeControl() {
        seedFullPassData();
        String[] types = {"MISSING_REQUIRED", "INVALID_VALUE", "FIELD_OUT_OF_RANGE", "ABNORMAL_VALUE",
                "DATA_QUALITY", "TIME_DRIFT", "VIN_INVALID"};
        for (int i = 0; i < 120; i++) {
            messageRepo.insertAnomaly(MessageAnomaly.builder().anomalyId("A" + i)
                    .messageId("M-LOGIN").vin(VIN).protocolVersion("2025")
                    .anomalyType(types[i % types.length]).fieldName("field" + (i % 30))
                    .rawValue("RAW_VALUE_SECRET_" + i).rawHex("CAFEBABE" + i)
                    .detail("RAW_DETAIL_SHOULD_NOT_APPEAR_" + i).build());
        }
        ReportGenerateCommand command = command(FROM, TO);
        command.setVin(VIN);
        command.setIncludeSimulator(false);
        Map<String, Object> response = service.generate(command, "tester");
        assertEquals("PARTIAL", response.get("result"));
        assertEquals(1, messageRepo.anomalyBatchCalls);
        InspectionReport report = reportRepo.findById((String) response.get("reportId")).orElseThrow();
        Map<String, Object> evidence = parseObject(report.getEvidence());
        @SuppressWarnings("unchecked")
        Map<String, Object> dataQuality = (Map<String, Object>) evidence.get("dataQuality");
        assertEquals(120L, ((Number) dataQuality.get("anomalyCount")).longValue());
        assertEquals(1L, ((Number) dataQuality.get("anomalyFrameCount")).longValue());
        @SuppressWarnings("unchecked")
        Map<String, Object> byType = (Map<String, Object>) dataQuality.get("byAnomalyType");
        @SuppressWarnings("unchecked")
        Map<String, Object> byField = (Map<String, Object>) dataQuality.get("byFieldName");
        assertEquals(7, byType.size());
        assertTrue(byField.size() <= 20, "TopN 字段应 <=20");
        assertTrue(report.getEvidence().length() < 30000, "evidence 应控制大小");
        assertFalse(report.getEvidence().contains("RAW_VALUE_SECRET"));
        assertFalse(report.getEvidence().contains("RAW_DETAIL_SHOULD_NOT_APPEAR"));
        assertFalse(report.getEvidence().contains("CAFEBABE"));
        assertEquals(1, messageRepo.reportRangeCalls);
    }
}
