package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.*;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.*;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.*;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("管理 API Long 型 ID 统一 JSON 字符串输出（19 位雪花 ID 不丢精度）+ 普通数值保持 number")
class LongIdSerializationTest {

    /** 生产 19 位雪花 ID，超出 JS Number 安全整数范围。 */
    private static final long SNOWFLAKE = 2138628737221005313L;
    private static final long SNOWFLAKE_2 = 2138628737221005314L;
    private static final long SNOWFLAKE_3 = 2138628737221005315L;
    private static final long SNOWFLAKE_4 = 2138628737221005316L;
    private static final long SNOWFLAKE_5 = 2138628737221005317L;
    private static final long SNOWFLAKE_6 = 2138628737221005318L;
    private static final long SNOWFLAKE_7 = 2138628737221005319L;
    /** JS 精度丢失后的错误 ID，用于验证不会按错误值查库。 */
    private static final long ROUNDED = 2138628737221005300L;

    private ServerPlatformAppService serverService;
    private ClientPlatformAppService clientService;
    private VehicleAppService vehicleService;
    private VehicleDownlinkService downlinkService;
    private MessageAppService messageService;
    private ResendService resendService;
    private AlarmAppService alarmService;
    private ReportAppService reportService;
    private OpsAppService opsService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        serverService = mock(ServerPlatformAppService.class);
        clientService = mock(ClientPlatformAppService.class);
        vehicleService = mock(VehicleAppService.class);
        downlinkService = mock(VehicleDownlinkService.class);
        messageService = mock(MessageAppService.class);
        resendService = mock(ResendService.class);
        alarmService = mock(AlarmAppService.class);
        reportService = mock(ReportAppService.class);
        opsService = mock(OpsAppService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ServerPlatformController(serverService),
                        new ClientPlatformController(clientService),
                        new VehicleController(vehicleService, downlinkService),
                        new MessageController(messageService),
                        new ResendTaskController(resendService),
                        new AlarmController(alarmService),
                        new ReportController(reportService),
                        new OpsController(opsService))
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return JsonUtils.mapper().readTree(result.getResponse().getContentAsString());
    }

    private static void assertStringId(JsonNode parent, String field, String expected) {
        JsonNode node = parent.get(field);
        assertNotNull(node, field + " 缺失");
        assertTrue(node.isTextual(), field + " 应为 JSON string，实际: " + node);
        assertEquals(expected, node.asText(), field + " 值不正确");
    }

    private static void assertNumber(JsonNode parent, String field, double expected) {
        JsonNode node = parent.get(field);
        assertNotNull(node, field + " 缺失");
        assertTrue(node.isNumber(), field + " 应为 JSON number，实际: " + node);
        assertEquals(expected, node.asDouble(), 0.0001);
    }

    private ServerPlatform serverPlatform() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return ServerPlatform.builder().id(SNOWFLAKE).code("NAT").name("国家平台").type(1).typeName("国标")
                .url("https://nat.example").port(32960).protocol("2025").readWriteSync(true).heartbeat(true)
                .enabled(true).accessStatus("APPROVED").runState("ONLINE").connectionCount(2)
                .lastTestTime(now).lastTestSuccess(true).lastTestMessage("ok").lastConnectedTime(now)
                .credentialRef("cred_sp").credentialConfigured(true).credentialMasked("******cret")
                .rowVersion(1).createTime(now).updateTime(now).build();
    }

    private ClientPlatform clientPlatform() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return ClientPlatform.builder().id(SNOWFLAKE).serverPlatformCode("NAT").serverPlatformName("国家平台")
                .uniqueCode("UNIQ_1").collectFrequency(30).reportFrequency(30).encryptType(3)
                .encryptTypeName("AES").encryptKey("cipher").encryptKeyConfigured(true)
                .encryptKeyMasked("******y123").enable(true).hostname("host1")
                .vehicleScope("{\"mode\":\"ALL\"}").messageMapping("{\"adapter\":\"TCP\"}")
                .accessStatus("APPROVED").lastTestTime(now).lastTestSuccess(true).lastTestMessage("ok")
                .sessionState("LOGGED_IN").accountCount(2).rowVersion(1).createTime(now).updateTime(now)
                .session(ClientPlatformState.builder().id(SNOWFLAKE_2).clientPlatformId(SNOWFLAKE)
                        .state("LOGGED_IN").sessionId("S1").failureCount(0).rowVersion(1).build())
                .build();
    }

    @Test
    @DisplayName("server-platforms：list/options/detail/status/delete 的 id 为 string，port/connectionCount/rowVersion/total 保持 number")
    void serverPlatformIdsAreStrings() throws Exception {
        ServerPlatform platform = serverPlatform();
        when(serverService.list(any())).thenReturn(new PageSlice<>(List.of(platform), 11));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms")
                        .param("pageNum", "2").param("pageSize", "20"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 11);
        assertNumber(listData, "pageNum", 2);
        assertNumber(listData, "pageSize", 20);
        JsonNode record = listData.get("records").get(0);
        assertStringId(record, "id", String.valueOf(SNOWFLAKE));
        assertNumber(record, "port", 32960);
        assertNumber(record, "connectionCount", 2);
        assertNumber(record, "rowVersion", 1);
        assertTrue(record.get("type").isNumber());
        assertTrue(record.get("createTime").isTextual());

        when(serverService.options()).thenReturn(List.of(platform));
        MvcResult optionsResult = mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/options"))
                .andExpect(status().isOk()).andReturn();
        JsonNode option = json(optionsResult).get("data").get(0);
        assertStringId(option, "id", String.valueOf(SNOWFLAKE));
        assertNumber(option, "port", 32960);

        when(serverService.detail(SNOWFLAKE)).thenReturn(platform);
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/" + SNOWFLAKE))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(detailResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        when(serverService.create(any(), eq("system"))).thenReturn(platform);
        MvcResult createResult = mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms")
                        .contentType("application/json")
                        .content("{\"name\":\"国家平台\",\"code\":\"NAT\",\"type\":\"NATIONAL\",\"url\":\"https://nat.example\",\"port\":32960,\"protocol\":\"2025\"}"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(createResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        when(serverService.status(SNOWFLAKE)).thenReturn(Map.of("id", SNOWFLAKE, "code", "NAT", "name", "国家平台",
                "runState", "ONLINE", "connectionCount", 2, "diagnostics", "runState=ONLINE"));
        MvcResult statusResult = mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/" + SNOWFLAKE + "/status"))
                .andExpect(status().isOk()).andReturn();
        JsonNode statusData = json(statusResult).get("data");
        assertStringId(statusData, "id", String.valueOf(SNOWFLAKE));
        assertNumber(statusData, "connectionCount", 2);

        MvcResult deleteResult = mockMvc.perform(delete("/api/mpt/rsms/v1/server-platforms/" + SNOWFLAKE))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(deleteResult).get("data"), "id", String.valueOf(SNOWFLAKE));
        verify(serverService).delete(SNOWFLAKE, "system");
    }

    @Test
    @DisplayName("server-platforms/{id}/action/test：字符串 19 位 ID 正确绑定为 Long，不会按 JS 舍入后的 ...5300 查询")
    void serverPlatformTestActionPreservesSnowflakeId() throws Exception {
        when(serverService.testConnectivity(SNOWFLAKE, "system")).thenReturn(
                ConnectivityResult.builder().success(true).message("ok")
                        .testedAt(Instant.parse("2026-01-01T00:00:00Z")).build());
        MvcResult result = mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms/" + SNOWFLAKE + "/action/test"))
                .andExpect(status().isOk()).andReturn();
        JsonNode data = json(result).get("data");
        assertTrue(data.get("success").isBoolean());
        assertEquals(true, data.get("success").asBoolean());
        assertTrue(data.get("testedAt").isTextual());
        verify(serverService).testConnectivity(eq(SNOWFLAKE), eq("system"));
        verify(serverService, never()).testConnectivity(eq(ROUNDED), any());
    }

    @Test
    @DisplayName("client-platforms：list/detail/enable/accounts/account/login-history/session/commands 的 Long ID 均为 string")
    void clientPlatformIdsAreStrings() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        ClientPlatform platform = clientPlatform();
        when(clientService.list(any())).thenReturn(new PageSlice<>(List.of(platform), 1));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms"))
                .andExpect(status().isOk()).andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 1);
        JsonNode record = listData.get("records").get(0);
        assertStringId(record, "id", String.valueOf(SNOWFLAKE));
        assertNumber(record, "accountCount", 2);
        assertNumber(record, "rowVersion", 1);
        JsonNode sessionState = record.get("session");
        assertStringId(sessionState, "id", String.valueOf(SNOWFLAKE_2));
        assertStringId(sessionState, "clientPlatformId", String.valueOf(SNOWFLAKE));
        assertNumber(sessionState, "failureCount", 0);

        when(clientService.detail(SNOWFLAKE)).thenReturn(platform);
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(detailResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        when(clientService.setEnabled(eq(SNOWFLAKE), eq(true), eq("system"))).thenReturn(platform);
        MvcResult enableResult = mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/action/enable"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(enableResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        ClientPlatformAccount account = ClientPlatformAccount.builder().id(SNOWFLAKE_2).clientPlatformId(SNOWFLAKE)
                .username("acct1").passwordConfigured(true).useLimit(0).enable(true).sort(10)
                .rowVersion(1).createTime(now).updateTime(now).build();
        when(clientService.listAccounts(SNOWFLAKE)).thenReturn(List.of(account));
        MvcResult accountsResult = mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/accounts"))
                .andExpect(status().isOk()).andReturn();
        JsonNode accountNode = json(accountsResult).get("data").get(0);
        assertStringId(accountNode, "id", String.valueOf(SNOWFLAKE_2));
        assertStringId(accountNode, "clientPlatformId", String.valueOf(SNOWFLAKE));
        assertNumber(accountNode, "useLimit", 0);
        assertNumber(accountNode, "sort", 10);
        assertNumber(accountNode, "rowVersion", 1);

        when(clientService.createAccount(eq(SNOWFLAKE), any(), eq("system"))).thenReturn(account);
        MvcResult createAccountResult = mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/accounts")
                        .contentType("application/json").content("{\"username\":\"acct1\",\"password\":\"Pass123!\",\"sort\":10}"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(createAccountResult).get("data"), "id", String.valueOf(SNOWFLAKE_2));

        when(clientService.updateAccount(eq(SNOWFLAKE), eq(SNOWFLAKE_2), any(), eq("system"))).thenReturn(account);
        mockMvc.perform(put("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/accounts/" + SNOWFLAKE_2)
                        .contentType("application/json").content("{\"username\":\"acct1\"}"))
                .andExpect(status().isOk());
        MvcResult deleteAccountResult = mockMvc.perform(delete("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE
                        + "/accounts/" + SNOWFLAKE_2))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(deleteAccountResult).get("data"), "id", String.valueOf(SNOWFLAKE_2));
        verify(clientService).deleteAccount(SNOWFLAKE, SNOWFLAKE_2, "system");

        ClientPlatformLoginHistory history = ClientPlatformLoginHistory.builder().id(SNOWFLAKE_3)
                .clientPlatformId(SNOWFLAKE).username("acct1").hostname("host1").loginTime(now)
                .loginSn(1).loginResult(1).failureCount(0).build();
        when(clientService.loginHistory(eq(SNOWFLAKE), any())).thenReturn(new PageSlice<>(List.of(history), 1));
        MvcResult historyResult = mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/login-history"))
                .andExpect(status().isOk()).andReturn();
        JsonNode historyData = json(historyResult).get("data");
        assertNumber(historyData, "total", 1);
        JsonNode historyNode = historyData.get("records").get(0);
        assertStringId(historyNode, "id", String.valueOf(SNOWFLAKE_3));
        assertStringId(historyNode, "clientPlatformId", String.valueOf(SNOWFLAKE));
        assertNumber(historyNode, "loginSn", 1);
        assertNumber(historyNode, "loginResult", 1);
        assertNumber(historyNode, "failureCount", 0);

        ClientPlatformCmd cmd = ClientPlatformCmd.builder().id(SNOWFLAKE_4).commandId("CMD1")
                .clientPlatformId(SNOWFLAKE).cmdType("HEARTBEAT").payload("{}").status("ACKED")
                .retryCount(0).traceId("t1").createTime(now).build();
        when(clientService.session(SNOWFLAKE)).thenReturn(ClientPlatformSessionView.builder()
                .clientPlatformId(SNOWFLAKE).state("LOGGED_IN").sessionId("S1").remoteAddress("127.0.0.1:1234")
                .lastHeartbeatAt(now).lastLoginSn(1).failureCount(0).commands(List.of(cmd)).build());
        MvcResult sessionResult = mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/session"))
                .andExpect(status().isOk()).andReturn();
        JsonNode sessionData = json(sessionResult).get("data");
        assertStringId(sessionData, "clientPlatformId", String.valueOf(SNOWFLAKE));
        assertEquals("S1", sessionData.get("sessionId").asText());
        JsonNode commandNode = sessionData.get("commands").get(0);
        assertStringId(commandNode, "id", String.valueOf(SNOWFLAKE_4));
        assertStringId(commandNode, "commandId", "CMD1");
        assertStringId(commandNode, "clientPlatformId", String.valueOf(SNOWFLAKE));
        assertNumber(commandNode, "retryCount", 0);

        when(clientService.commands(eq(SNOWFLAKE), any())).thenReturn(new PageSlice<>(List.of(cmd), 1));
        MvcResult commandsResult = mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/commands"))
                .andExpect(status().isOk()).andReturn();
        JsonNode commandsData = json(commandsResult).get("data");
        assertNumber(commandsData, "total", 1);
        assertStringId(commandsData.get("records").get(0), "id", String.valueOf(SNOWFLAKE_4));

        when(clientService.createCommand(eq(SNOWFLAKE), any(), eq("system"))).thenReturn(cmd);
        MvcResult createCommandResult = mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/" + SNOWFLAKE + "/commands")
                        .contentType("application/json").content("{\"cmdType\":\"HEARTBEAT\",\"payload\":\"{}\"}"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(createCommandResult).get("data"), "id", String.valueOf(SNOWFLAKE_4));
    }

    @Test
    @DisplayName("vehicles：list/detail/export/history/latest-state/trajectory/energy 的 ID 为 string 且数值字段不变")
    void vehicleIdsAreStrings() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        VehicleAccess vehicle = VehicleAccess.builder().id(SNOWFLAKE).vin("LVGBY23E3LG000001").modelCode("MODEL_A")
                .powerType("PURE_ELECTRIC").terminalId("T1").enterpriseCode("ENT1").regionCode("310000")
                .protocolVersion("2025").accessStatus("APPROVED").effectiveFrom(now.minusSeconds(3600))
                .lastReportStatus("ONLINE").lastSamplingTime(now).lastReceiveTime(now).lastForwardTime(now)
                .lastAckTime(now).abnormalReason("无").rowVersion(1).createTime(now).updateTime(now).build();
        when(vehicleService.list(any())).thenReturn(new PageSlice<>(List.of(vehicle), 1));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles")).andExpect(status().isOk()).andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 1);
        assertStringId(listData.get("records").get(0), "id", String.valueOf(SNOWFLAKE));
        assertNumber(listData.get("records").get(0), "rowVersion", 1);

        VehicleTargetDetail target = VehicleTargetDetail.builder().clientPlatformId(SNOWFLAKE_2)
                .clientPlatformCode("UNIQ_1").uniqueCode("UNIQ_1").serverPlatformCode("NAT")
                .serverPlatformName("国家平台").protocolVersion("2025").accessStatus("APPROVED")
                .active(true).enabled(true).effectiveFrom(now).targetId(String.valueOf(SNOWFLAKE_2)).build();
        VehicleHistory history = VehicleHistory.builder().id(SNOWFLAKE_3).vin(vehicle.getVin()).historyType("ACCESS")
                .snapshotJson("{\"protocolVersion\":\"2025\",\"clientPlatformIds\":[\"" + SNOWFLAKE_2 + "\"]}")
                .operator("admin").changedAt(now).build();
        VehicleDetail detail = VehicleDetail.builder().vehicle(vehicle).targets(List.of(target))
                .history(List.of(history)).build();
        when(vehicleService.detail("LVGBY23E3LG000001")).thenReturn(detail);
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001"))
                .andExpect(status().isOk()).andReturn();
        JsonNode detailData = json(detailResult).get("data");
        assertStringId(detailData, "id", String.valueOf(SNOWFLAKE));
        assertStringId(detailData.get("targets").get(0), "clientPlatformId", String.valueOf(SNOWFLAKE_2));
        assertStringId(detailData.get("targets").get(0), "targetId", String.valueOf(SNOWFLAKE_2));
        JsonNode targetIds = detailData.get("targetIds");
        assertNotNull(targetIds);
        assertTrue(targetIds.isArray());
        assertTrue(targetIds.get(0).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_2), targetIds.get(0).asText());
        JsonNode clientPlatformIds = detailData.get("clientPlatformIds");
        assertTrue(clientPlatformIds.isArray());
        assertTrue(clientPlatformIds.get(0).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_2), clientPlatformIds.get(0).asText());
        assertStringId(detailData.get("history").get(0), "id", String.valueOf(SNOWFLAKE_3));

        when(vehicleService.export(any(), any())).thenReturn(List.of(vehicle));
        MvcResult exportResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/export"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(exportResult).get("data").get(0), "id", String.valueOf(SNOWFLAKE));

        when(vehicleService.history("LVGBY23E3LG000001")).thenReturn(List.of(history));
        MvcResult historyResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/history"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(historyResult).get("data").get(0), "id", String.valueOf(SNOWFLAKE_3));

        when(vehicleService.latestState("LVGBY23E3LG000001")).thenReturn(Map.of(
                "vin", "LVGBY23E3LG000001", "found", true, "messageId", SNOWFLAKE,
                "protocolVersion", "2025", "samplingTime", now, "speed", 20.5));
        MvcResult latestResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/latest-state"))
                .andExpect(status().isOk()).andReturn();
        JsonNode latestData = json(latestResult).get("data");
        assertStringId(latestData, "messageId", String.valueOf(SNOWFLAKE));
        assertNumber(latestData, "speed", 20.5);

        when(vehicleService.trajectory(eq("LVGBY23E3LG000001"), any(), any())).thenReturn(List.of(
                Map.of("messageId", SNOWFLAKE, "protocolVersion", "2025", "samplingTime", now, "longitude", 121.47)));
        MvcResult trajectoryResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/trajectory"))
                .andExpect(status().isOk()).andReturn();
        JsonNode trajectoryData = json(trajectoryResult).get("data").get(0);
        assertStringId(trajectoryData, "messageId", String.valueOf(SNOWFLAKE));
        assertNumber(trajectoryData, "longitude", 121.47);

        when(vehicleService.energy(eq("LVGBY23E3LG000001"), any(), any())).thenReturn(List.of(
                Map.of("messageId", SNOWFLAKE_2, "protocolVersion", "2025", "samplingTime", now, "totalVoltage", 320.5)));
        MvcResult energyResult = mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/energy"))
                .andExpect(status().isOk()).andReturn();
        JsonNode energyData = json(energyResult).get("data").get(0);
        assertStringId(energyData, "messageId", String.valueOf(SNOWFLAKE_2));
        assertNumber(energyData, "totalVoltage", 320.5);
    }

    @Test
    @DisplayName("messages：列表/详情/导出中的消息/异常/投递/补报任务 ID 与 ID 数组逐项字符串化")
    void messageIdsAreStrings() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        GbMessage msg = GbMessage.builder().id(SNOWFLAKE).messageId("MSG1").vin("LVGBY23E3LG000001")
                .protocolVersion("2025").commandFlag(2).messageType("REALTIME").ackFlag(254)
                .samplingTime(now).receiveTime(now).rawPayload(new byte[]{1, 2}).rawHex("0102")
                .payloadLength(2).parsedJson("{\"protocolVersion\":\"2025\",\"speed\":20.5}")
                .rawFieldsJson("{\"a\":1}").derivedFieldsJson("{\"a\":2}").rawVsDerivedJson("{}")
                .validationStatus("VALID").traceId("trace-1").createTime(now).build();
        when(messageService.list(any())).thenReturn(new PageSlice<>(List.of(msg), 1));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/messages"))
                .andExpect(status().isOk()).andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 1);
        JsonNode messageNode = listData.get("records").get(0);
        assertStringId(messageNode, "id", String.valueOf(SNOWFLAKE));
        assertNumber(messageNode, "payloadLength", 2);
        assertNumber(messageNode, "commandFlag", 2);

        MessageAnomaly anomaly = MessageAnomaly.builder().id(SNOWFLAKE_2).anomalyId("A1").messageId("MSG1")
                .vin("LVGBY23E3LG000001").anomalyType("X").receiveTime(now).build();
        TargetDelivery delivery = TargetDelivery.builder().id(SNOWFLAKE_3).deliveryId("D1").messageId("MSG1")
                .resendTaskId(String.valueOf(SNOWFLAKE_4)).targetId("7").clientPlatformId(SNOWFLAKE_5)
                .clientPlatformCode("UNIQ_1").uniqueCode("UNIQ_1").serverPlatformCode("NAT")
                .serverPlatformName("国家平台").status("ACKED").acked(true).retryCount(0).ackCode(1)
                .ackTime(now).build();
        ResendTask resendTask = ResendTask.builder().id(SNOWFLAKE_4).taskId("RT1").vin("LVGBY23E3LG000001")
                .messageIds("[\"MSG1\"," + SNOWFLAKE_6 + "]").targetIds("[" + SNOWFLAKE_7 + "]")
                .status("PARTIAL_SUCCESS").totalCount(2).successCount(1).failedCount(0).build();
        MessageDetail detail = MessageDetail.builder().message(msg).anomalies(List.of(anomaly))
                .deliveries(List.of(delivery)).resendTasks(List.of(resendTask)).build();
        when(messageService.detail("MSG1")).thenReturn(detail);
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/messages/MSG1"))
                .andExpect(status().isOk()).andReturn();
        JsonNode detailData = json(detailResult).get("data");
        assertStringId(detailData, "id", String.valueOf(SNOWFLAKE));
        assertNumber(detailData.get("parsedFields"), "speed", 20.5);
        assertStringId(detailData.get("anomalies").get(0), "id", String.valueOf(SNOWFLAKE_2));
        JsonNode deliveryNode = detailData.get("deliveryRecords").get(0);
        assertStringId(deliveryNode, "id", String.valueOf(SNOWFLAKE_3));
        assertStringId(deliveryNode, "clientPlatformId", String.valueOf(SNOWFLAKE_5));
        assertStringId(deliveryNode, "resendTaskId", String.valueOf(SNOWFLAKE_4));
        assertNumber(deliveryNode, "retryCount", 0);
        assertNumber(deliveryNode, "ackCode", 1);
        JsonNode resendNode = detailData.get("resendTasks").get(0);
        assertStringId(resendNode, "id", String.valueOf(SNOWFLAKE_4));
        assertTrue(resendNode.get("messageIds").get(0).isTextual());
        assertEquals("MSG1", resendNode.get("messageIds").get(0).asText());
        assertTrue(resendNode.get("messageIds").get(1).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_6), resendNode.get("messageIds").get(1).asText());
        assertTrue(resendNode.get("targetIds").get(0).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_7), resendNode.get("targetIds").get(0).asText());
        assertNumber(resendNode, "totalCount", 2);

        when(messageService.export(any(), any())).thenReturn(List.of(msg));
        MvcResult exportResult = mockMvc.perform(get("/api/mpt/rsms/v1/messages/export"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(exportResult).get("data").get(0), "id", String.valueOf(SNOWFLAKE));
    }

    @Test
    @DisplayName("resend-tasks：create/list/detail 的任务/明细 ID 与 messageIds/targetIds 数组均为 string")
    void resendTaskIdsAreStrings() throws Exception {
        ResendTask task = ResendTask.builder().id(SNOWFLAKE).taskId("RT1").vin("LVGBY23E3LG000001")
                .messageIds("[\"M1\"," + SNOWFLAKE_2 + "]").targetIds("[" + SNOWFLAKE_3 + "]")
                .reason("补报").status("PARTIAL_SUCCESS").totalCount(2).successCount(1).failedCount(0)
                .sentCount(1).notResendableCount(0).build();
        ResendTaskDetail detail = ResendTaskDetail.builder().task(task)
                .items(List.of(ResendTaskItem.builder().id(SNOWFLAKE_4).taskId("RT1").messageId("M1")
                        .targetId(String.valueOf(SNOWFLAKE_3)).deliveryId(String.valueOf(SNOWFLAKE_5))
                        .status("ACKED").resendable(true).attempts(1).build())).build();
        when(resendService.createTask(any(), any())).thenReturn(task);
        when(resendService.detail("RT1")).thenReturn(detail);
        MvcResult createResult = mockMvc.perform(post("/api/mpt/rsms/v1/resend-tasks")
                        .contentType("application/json")
                        .content("{\"vin\":\"LVGBY23E3LG000001\",\"messageIds\":[\"M1\"],\"targetIds\":[\"" + SNOWFLAKE_3 + "\"],\"reason\":\"监管要求\"}"))
                .andExpect(status().isOk()).andReturn();
        JsonNode createData = json(createResult).get("data");
        assertStringId(createData, "id", String.valueOf(SNOWFLAKE));
        assertStringId(createData, "taskId", "RT1");
        assertEquals("M1", createData.get("messageIds").get(0).asText());
        assertTrue(createData.get("messageIds").get(1).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_2), createData.get("messageIds").get(1).asText());
        assertTrue(createData.get("targetIds").get(0).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_3), createData.get("targetIds").get(0).asText());
        assertNumber(createData, "totalCount", 2);
        assertNumber(createData, "successCount", 1);
        JsonNode item = createData.get("items").get(0);
        assertStringId(item, "id", String.valueOf(SNOWFLAKE_4));
        assertStringId(item, "targetId", String.valueOf(SNOWFLAKE_3));
        assertStringId(item, "deliveryId", String.valueOf(SNOWFLAKE_5));
        assertNumber(item, "attempts", 1);

        when(resendService.list(any())).thenReturn(new PageSlice<>(List.of(task), 1));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/resend-tasks"))
                .andExpect(status().isOk()).andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 1);
        assertStringId(listData.get("records").get(0), "id", String.valueOf(SNOWFLAKE));
        assertTrue(listData.get("records").get(0).get("targetIds").get(0).isTextual());

        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/resend-tasks/RT1"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(detailResult).get("data"), "id", String.valueOf(SNOWFLAKE));
    }

    @Test
    @DisplayName("alarms：list/detail/export 的报警/处理/监控窗口 ID 与 relatedMessageIds/messageIds 数组均为 string，generalFlags/level 保持 number")
    void alarmIdsAreStrings() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        AlarmEvent alarm = AlarmEvent.builder().id(SNOWFLAKE).alarmId("ALM1").vin("LVGBY23E3LG000001")
                .alarmType("HIGHEST_LEVEL").level(3).generalFlags(2L).faultyBits("[1]").status("OPEN")
                .occurredTime(now.minusSeconds(60)).clearedTime(now)
                .beforeDataJson("{\"count\":2}").afterDataJson("{}")
                .messageId("M1").relatedMessageIds("[\"M1\"," + SNOWFLAKE_2 + "]")
                .deliveryStatus("ACKED").ackStatus("ACKED").ackTime(now).handled(false).createTime(now).build();
        when(alarmService.list(any())).thenReturn(new PageSlice<>(List.of(alarm), 1));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/alarms"))
                .andExpect(status().isOk()).andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 1);
        JsonNode alarmNode = listData.get("records").get(0);
        assertStringId(alarmNode, "id", String.valueOf(SNOWFLAKE));
        assertStringId(alarmNode, "messageId", "M1");
        assertNumber(alarmNode, "generalFlags", 2);
        assertNumber(alarmNode, "level", 3);
        JsonNode related = alarmNode.get("relatedMessageIds");
        assertEquals("M1", related.get(0).asText());
        assertTrue(related.get(1).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_2), related.get(1).asText());

        GbMessage relatedMessage = GbMessage.builder().id(SNOWFLAKE_3).messageId("M1").vin("LVGBY23E3LG000001")
                .protocolVersion("2025").commandFlag(2).messageType("REALTIME").payloadLength(2)
                .samplingTime(now).receiveTime(now).createTime(now).build();
        TargetDelivery delivery = TargetDelivery.builder().id(SNOWFLAKE_4).deliveryId("D1").messageId("M1")
                .targetId("7").clientPlatformId(SNOWFLAKE_5).clientPlatformCode("UNIQ_1").uniqueCode("UNIQ_1")
                .serverPlatformCode("NAT").serverPlatformName("国家平台").status("ACKED").acked(true)
                .retryCount(0).ackCode(1).build();
        AlarmDetail detail = AlarmDetail.builder().alarm(alarm)
                .handlings(List.of(AlarmHandling.builder().id(SNOWFLAKE_6).alarmId("ALM1").handled(true)
                        .note("已处理").operator("op").handleTime(now).build()))
                .relatedMessages(List.of(relatedMessage))
                .monitoringWindows(List.of(MonitoringWindow.builder().id(SNOWFLAKE_7).windowId("W1")
                        .vin("LVGBY23E3LG000001").kind("ALARM").alarmEventId("ALM1")
                        .samplingIntervalMs(1000L).messageIds("[\"M1\"," + SNOWFLAKE_2 + "]")
                        .triggeredByMessageId("M1").status("ACTIVE").build()))
                .deliveries(List.of(delivery)).build();
        when(alarmService.detail("ALM1")).thenReturn(detail);
        when(alarmService.handle(eq("ALM1"), any(), any())).thenReturn(detail);
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/alarms/ALM1"))
                .andExpect(status().isOk()).andReturn();
        JsonNode detailData = json(detailResult).get("data");
        assertStringId(detailData, "id", String.valueOf(SNOWFLAKE));
        assertStringId(detailData, "triggeredByMessageId", "M1");
        assertNumber(detailData, "generalFlags", 2);
        assertNumber(detailData.get("beforeData"), "count", 2);
        assertStringId(detailData.get("handlingRecords").get(0), "id", String.valueOf(SNOWFLAKE_6));
        assertStringId(detailData.get("handlingRecords").get(0), "alarmId", "ALM1");
        assertStringId(detailData.get("relatedMessages").get(0), "id", String.valueOf(SNOWFLAKE_3));
        JsonNode window = detailData.get("monitoringWindows").get(0);
        assertStringId(window, "id", String.valueOf(SNOWFLAKE_7));
        assertStringId(window, "alarmEventId", "ALM1");
        assertStringId(window, "triggeredByMessageId", "M1");
        assertNumber(window, "samplingIntervalMs", 1000);
        assertTrue(window.get("messageIds").get(1).isTextual());
        assertEquals(String.valueOf(SNOWFLAKE_2), window.get("messageIds").get(1).asText());
        JsonNode alarmDelivery = detailData.get("deliveries").get(0);
        assertStringId(alarmDelivery, "id", String.valueOf(SNOWFLAKE_4));
        assertStringId(alarmDelivery, "clientPlatformId", String.valueOf(SNOWFLAKE_5));

        MvcResult handleResult = mockMvc.perform(post("/api/mpt/rsms/v1/alarms/ALM1/action/handle")
                        .contentType("application/json").content("{\"handled\":true,\"note\":\"已处理\"}"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(handleResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        when(alarmService.export(any(), any())).thenReturn(List.of(alarm));
        MvcResult exportResult = mockMvc.perform(get("/api/mpt/rsms/v1/alarms/export"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(exportResult).get("data").get(0), "id", String.valueOf(SNOWFLAKE));
    }

    @Test
    @DisplayName("reports：list/detail/create/update/export/delete 的报告与明细 ID 为 string，统计计数保持 number")
    void reportIdsAreStrings() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        InspectionReport report = InspectionReport.builder().id(SNOWFLAKE).reportId("RPT1")
                .standardVersion("GB/T 32960.3-2025").testObject("TBOX").result("PASS")
                .reportType("PLATFORM_JOINT")
                .items(List.of(InspectionReportItem.builder().id(SNOWFLAKE_2).reportId("RPT1").itemCode("0x01")
                        .totalDataCount(10).errorDataCount(1).totalVehicleCount(2).errorVehicleCount(1).build()))
                .itemCount(1).createTime(now).updateTime(now).build();
        when(reportService.list(any())).thenReturn(new PageSlice<>(List.of(report), 1));
        MvcResult listResult = mockMvc.perform(get("/api/mpt/rsms/v1/reports"))
                .andExpect(status().isOk()).andReturn();
        JsonNode listData = json(listResult).get("data");
        assertNumber(listData, "total", 1);
        JsonNode reportNode = listData.get("records").get(0);
        assertStringId(reportNode, "id", String.valueOf(SNOWFLAKE));
        assertStringId(reportNode, "reportId", "RPT1");
        assertNumber(reportNode, "itemCount", 1);

        when(reportService.detail("RPT1")).thenReturn(report);
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/reports/RPT1"))
                .andExpect(status().isOk()).andReturn();
        JsonNode detailData = json(detailResult).get("data");
        assertStringId(detailData, "id", String.valueOf(SNOWFLAKE));
        JsonNode item = detailData.get("items").get(0);
        assertStringId(item, "id", String.valueOf(SNOWFLAKE_2));
        assertNumber(item, "totalDataCount", 10);
        assertNumber(item, "errorDataCount", 1);

        when(reportService.create(any(), any())).thenReturn(report);
        MvcResult createResult = mockMvc.perform(post("/api/mpt/rsms/v1/reports")
                        .contentType("application/json")
                        .content("{\"standardVersion\":\"GB/T 32960.3-2025\",\"testObject\":\"TBOX\",\"result\":\"PASS\",\"reportType\":\"INTERNAL\",\"items\":[{\"itemCode\":\"0x01\",\"totalDataCount\":10}]}"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(createResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        when(reportService.update(eq("RPT1"), any(), any())).thenReturn(report);
        MvcResult updateResult = mockMvc.perform(put("/api/mpt/rsms/v1/reports/RPT1")
                        .contentType("application/json")
                        .content("{\"standardVersion\":\"GB/T 32960.3-2025\",\"testObject\":\"TBOX\",\"result\":\"FAIL\",\"reportType\":\"THIRD_PARTY\",\"items\":[]}"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(updateResult).get("data"), "id", String.valueOf(SNOWFLAKE));

        when(reportService.export(any(), any())).thenReturn(List.of(report));
        MvcResult exportResult = mockMvc.perform(get("/api/mpt/rsms/v1/reports/export"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(exportResult).get("data").get(0), "id", String.valueOf(SNOWFLAKE));

        MvcResult deleteResult = mockMvc.perform(delete("/api/mpt/rsms/v1/reports/RPT1"))
                .andExpect(status().isOk()).andReturn();
        assertStringId(json(deleteResult).get("data"), "id", "RPT1");
    }

    @Test
    @DisplayName("ops/overview：platformConnectionStatus.platforms 与 serverPlatforms 的 Long ID 字符串化，统计保持 number")
    void opsOverviewIdsAreStrings() throws Exception {
        when(opsService.overview()).thenReturn(Map.of(
                "platformConnectionStatus", Map.of(
                        "total", 2, "connected", 1L, "disconnected", 1L,
                        "platforms", List.of(Map.of(
                                "clientPlatformId", SNOWFLAKE,
                                "targetId", String.valueOf(SNOWFLAKE),
                                "connectionCount", 3,
                                "sessionState", "LOGGED_IN"))),
                "serverPlatforms", List.of(Map.of(
                        "id", SNOWFLAKE, "code", "NAT", "connectionCount", 2)),
                "totalDeliveries", 4L,
                "failureRate", 0.25));
        MvcResult result = mockMvc.perform(get("/api/mpt/rsms/v1/ops/overview"))
                .andExpect(status().isOk()).andReturn();
        JsonNode data = json(result).get("data");
        JsonNode conn = data.get("platformConnectionStatus");
        assertNumber(conn, "total", 2);
        assertNumber(conn, "connected", 1);
        assertNumber(conn, "disconnected", 1);
        JsonNode platform = conn.get("platforms").get(0);
        assertStringId(platform, "clientPlatformId", String.valueOf(SNOWFLAKE));
        assertStringId(platform, "targetId", String.valueOf(SNOWFLAKE));
        assertNumber(platform, "connectionCount", 3);
        JsonNode server = data.get("serverPlatforms").get(0);
        assertStringId(server, "id", String.valueOf(SNOWFLAKE));
        assertNumber(server, "connectionCount", 2);
        assertNumber(data, "totalDeliveries", 4);
        assertNumber(data, "failureRate", 0.25);
    }
}
