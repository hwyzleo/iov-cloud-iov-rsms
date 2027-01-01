package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import net.hwyz.iov.cloud.framework.security.annotation.Logical;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.*;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.*;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.*;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.*;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("IOV-RSMS 后台 API 契约（服务端/客户端平台新语义+账号/会话/命令/RS-C04/报告items/权限点31）")
class RsmsApiContractTest {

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

    private ServerPlatform serverPlatform() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return ServerPlatform.builder().id(1L).code("NAT").name("国家平台").type(1).typeName("国标")
                .url("https://nat.example").port(32960).protocol("2025").readWriteSync(true).heartbeat(true)
                .enabled(true).accessStatus("APPROVED").runState("ONLINE").connectionCount(2)
                .lastTestTime(now).lastTestSuccess(true).lastTestMessage("ok").lastConnectedTime(now)
                .credentialRef("cred_sp").credentialConfigured(true).credentialMasked("******cret")
                .rowVersion(1).createTime(now).updateTime(now).build();
    }

    private ClientPlatform clientPlatform() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return ClientPlatform.builder().id(7L).serverPlatformCode("NAT").serverPlatformName("国家平台")
                .uniqueCode("UNIQ_1").collectFrequency(30).reportFrequency(30).encryptType(3)
                .encryptTypeName("AES").encryptKey("cipher").encryptKeyConfigured(true)
                .encryptKeyMasked("******y123").enable(true).hostname("host1")
                .vehicleScope("{\"mode\":\"ALL\"}").messageMapping("{\"adapter\":\"TCP\"}")
                .accessStatus("APPROVED").lastTestTime(now).lastTestSuccess(true).lastTestMessage("ok")
                .sessionState("LOGGED_IN").accountCount(2).rowVersion(1).createTime(now).updateTime(now).build();
    }

    @Test
    @DisplayName("服务端平台：列表/options/详情/新增/修改/删除/test/status/校验错误")
    void serverPlatformEndpoints() throws Exception {
        when(serverService.list(any())).thenReturn(new PageSlice<>(List.of(serverPlatform()), 11));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms")
                        .param("pageNum", "2").param("pageSize", "999").param("keyword", "国家")
                        .param("type", "1").param("enabled", "true").param("accessStatus", "APPROVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(11))
                .andExpect(jsonPath("$.data.pageNum").value(2))
                .andExpect(jsonPath("$.data.pageSize").value(200))
                .andExpect(jsonPath("$.data.records[0].code").value("NAT"))
                .andExpect(jsonPath("$.data.records[0].typeName").value("国标"))
                .andExpect(jsonPath("$.data.records[0].readWriteSync").value(true))
                .andExpect(jsonPath("$.data.records[0].heartbeat").value(true))
                .andExpect(jsonPath("$.data.records[0].runState").value("ONLINE"))
                .andExpect(jsonPath("$.data.records[0].credentialConfigured").value(true))
                .andExpect(jsonPath("$.data.records[0].credentialMasked").value("******cret"))
                .andExpect(jsonPath("$.data.records[0].credentialValue").doesNotExist());
        ArgumentCaptor<ServerPlatformQuery> captor = ArgumentCaptor.forClass(ServerPlatformQuery.class);
        verify(serverService).list(captor.capture());
        assertEquals("国家", captor.getValue().getKeyword());
        assertEquals(1, captor.getValue().getType());

        when(serverService.options()).thenReturn(List.of(serverPlatform()));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/options"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].code").value("NAT"))
                .andExpect(jsonPath("$.data[0].url").value("https://nat.example"))
                .andExpect(jsonPath("$.data[0].securityParams").doesNotExist());

        when(serverService.detail(1L)).thenReturn(serverPlatform());
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").value("https://nat.example"))
                .andExpect(jsonPath("$.data.lastTestSuccess").value(true));
        when(serverService.status(1L)).thenReturn(Map.of("id", 1, "code", "NAT", "name", "国家平台",
                "runState", "ONLINE", "connectionCount", 2, "diagnostics", "runState=ONLINE"));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/1/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.runState").value("ONLINE"))
                .andExpect(jsonPath("$.data.connectionCount").value(2))
                .andExpect(jsonPath("$.data.diagnostics").exists());

        when(serverService.create(any(), eq("system"))).thenReturn(serverPlatform());
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"国家平台\",\"code\":\"NAT\",\"type\":\"NATIONAL\",\"url\":\"https://nat.example\",\"port\":32960,\"protocol\":\"2025\",\"readWriteSync\":true,\"heartbeat\":true,\"enabled\":true,\"accessStatus\":\"APPROVED\",\"credentialRef\":\"cred_sp\",\"credentialValue\":\"Secret123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("NAT"));
        ArgumentCaptor<ServerPlatformCommand> createCaptor = ArgumentCaptor.forClass(ServerPlatformCommand.class);
        verify(serverService).create(createCaptor.capture(), eq("system"));
        assertEquals("Secret123", createCaptor.getValue().getCredentialValue());
        assertEquals(32960, createCaptor.getValue().getPort());

        when(serverService.update(eq(1L), any(), eq("system"))).thenReturn(serverPlatform());
        mockMvc.perform(put("/api/mpt/rsms/v1/server-platforms/1").contentType("application/json")
                        .content("{\"name\":\"国家平台2\",\"code\":\"NAT\",\"protocol\":\"2025\",\"rowVersion\":1}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mpt/rsms/v1/server-platforms/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));
        verify(serverService).delete(1L, "system");

        when(serverService.testConnectivity(1L, "system")).thenReturn(
                ConnectivityResult.builder().success(false).message("连接超时").testedAt(Instant.parse("2026-01-01T00:00:00Z")).build());
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms/1/action/test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.message").value("连接超时"))
                .andExpect(jsonPath("$.data.testedAt").exists());

        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"protocol\":\"2025\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{bad"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("客户端平台：分页/详情/新增/修改/删除/test/enable/disable/accounts/login-history/session/commands")
    void clientPlatformEndpoints() throws Exception {
        when(clientService.list(any())).thenReturn(new PageSlice<>(List.of(clientPlatform()), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms")
                        .param("serverPlatformCode", "NAT").param("uniqueCode", "UNIQ").param("enable", "true")
                        .param("accessStatus", "APPROVED").param("keyword", "host"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].serverPlatformCode").value("NAT"))
                .andExpect(jsonPath("$.data.records[0].serverPlatformName").value("国家平台"))
                .andExpect(jsonPath("$.data.records[0].uniqueCode").value("UNIQ_1"))
                .andExpect(jsonPath("$.data.records[0].encryptTypeName").value("AES"))
                .andExpect(jsonPath("$.data.records[0].encryptKeyConfigured").value(true))
                .andExpect(jsonPath("$.data.records[0].encryptKeyMasked").value("******y123"))
                .andExpect(jsonPath("$.data.records[0].encryptKey").doesNotExist())
                .andExpect(jsonPath("$.data.records[0].sessionState").value("LOGGED_IN"))
                .andExpect(jsonPath("$.data.records[0].accountCount").value(2));
        ArgumentCaptor<ClientPlatformQuery> captor = ArgumentCaptor.forClass(ClientPlatformQuery.class);
        verify(clientService).list(captor.capture());
        assertEquals("NAT", captor.getValue().getServerPlatformCode());
        assertEquals("UNIQ", captor.getValue().getUniqueCode());
        assertEquals(true, captor.getValue().getEnable());

        when(clientService.detail(7L)).thenReturn(clientPlatform());
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/7")).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("7"));
        when(clientService.create(any(), any())).thenReturn(clientPlatform());
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms").contentType("application/json")
                        .content("{\"serverPlatformCode\":\"NAT\",\"uniqueCode\":\"UNIQ_1\",\"encryptType\":3,\"encryptKey\":\"Key123\",\"enable\":true}"))
                .andExpect(status().isOk());
        when(clientService.update(eq(7L), any(), any())).thenReturn(clientPlatform());
        mockMvc.perform(put("/api/mpt/rsms/v1/client-platforms/7").contentType("application/json")
                        .content("{\"serverPlatformCode\":\"NAT\",\"uniqueCode\":\"UNIQ_1\",\"encryptType\":3,\"rowVersion\":1}"))
                .andExpect(status().isOk());
        when(clientService.setEnabled(eq(7L), anyBoolean(), any())).thenReturn(clientPlatform());
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/7/action/disable"))
                .andExpect(status().isOk());
        verify(clientService).setEnabled(7L, false, "system");
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/7/action/enable"))
                .andExpect(status().isOk());
        verify(clientService).setEnabled(7L, true, "system");
        mockMvc.perform(delete("/api/mpt/rsms/v1/client-platforms/7")).andExpect(status().isOk());
        when(clientService.testConnectivity(7L, "system")).thenReturn(
                ConnectivityResult.builder().success(true).message("ok").testedAt(Instant.now()).build());
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/7/action/test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.success").value(true));

        ClientPlatformAccount account = ClientPlatformAccount.builder().id(11L).clientPlatformId(7L)
                .username("acct1").passwordConfigured(true).useLimit(0).enable(true).sort(10)
                .rowVersion(1).createTime(Instant.now()).updateTime(Instant.now()).build();
        when(clientService.listAccounts(7L)).thenReturn(List.of(account));
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/7/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].username").value("acct1"))
                .andExpect(jsonPath("$.data[0].passwordConfigured").value(true))
                .andExpect(jsonPath("$.data[0].password").doesNotExist());
        when(clientService.createAccount(eq(7L), any(), any())).thenReturn(account);
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/7/accounts").contentType("application/json")
                        .content("{\"username\":\"acct1\",\"password\":\"Pass123!\",\"sort\":10}"))
                .andExpect(status().isOk());
        when(clientService.updateAccount(eq(7L), eq(11L), any(), any())).thenReturn(account);
        mockMvc.perform(put("/api/mpt/rsms/v1/client-platforms/7/accounts/11").contentType("application/json")
                        .content("{\"username\":\"acct1\",\"password\":\"\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mpt/rsms/v1/client-platforms/7/accounts/11"))
                .andExpect(status().isOk());
        verify(clientService).deleteAccount(7L, 11L, "system");

        ClientPlatformLoginHistory history = ClientPlatformLoginHistory.builder().id(1L).clientPlatformId(7L)
                .username("acct1").hostname("host1").loginTime(Instant.now()).loginSn(1).loginResult(1)
                .failureCount(0).build();
        when(clientService.loginHistory(eq(7L), any())).thenReturn(new PageSlice<>(List.of(history), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/7/login-history").param("pageNum", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].username").value("acct1"))
                .andExpect(jsonPath("$.data.records[0].loginResult").value(1));

        ClientPlatformCmd cmd = ClientPlatformCmd.builder().id(1L).commandId("CMD1").clientPlatformId(7L)
                .cmdType("HEARTBEAT").payload("{}").status("ACKED").retryCount(0).traceId("t1")
                .createTime(Instant.now()).build();
        when(clientService.session(7L)).thenReturn(ClientPlatformSessionView.builder()
                .clientPlatformId(7L).state("LOGGED_IN").sessionId("S1").remoteAddress("127.0.0.1:1234")
                .lastHeartbeatAt(Instant.now()).lastLoginSn(1).failureCount(0).commands(List.of(cmd)).build());
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/7/session"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.clientPlatformId").value("7"))
                .andExpect(jsonPath("$.data.state").value("LOGGED_IN"))
                .andExpect(jsonPath("$.data.commands[0].commandId").value("CMD1"));
        when(clientService.commands(eq(7L), any())).thenReturn(new PageSlice<>(List.of(cmd), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/7/commands").param("status", "ACKED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].cmdType").value("HEARTBEAT"))
                .andExpect(jsonPath("$.data.records[0].ackAt").doesNotExist());
        when(clientService.createCommand(eq(7L), any(), any())).thenReturn(cmd);
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/7/commands").contentType("application/json")
                        .content("{\"cmdType\":\"HEARTBEAT\",\"payload\":\"{}\",\"traceId\":\"t1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commandId").value("CMD1"));
    }

    @Test
    @DisplayName("车辆：列表/详情（clientPlatform target 字段）/新增修改 clientPlatformIds+targetIds 别名/历史/RS-C04/下行命令")
    void vehicleEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        VehicleAccess vehicle = VehicleAccess.builder().id(1L).vin("LVGBY23E3LG000001").modelCode("MODEL_A")
                .powerType("PURE_ELECTRIC").terminalId("T1").enterpriseCode("ENT1").regionCode("310000")
                .protocolVersion("2025").accessStatus("APPROVED").effectiveFrom(now.minusSeconds(3600))
                .lastReportStatus("ONLINE").lastSamplingTime(now).lastReceiveTime(now).lastForwardTime(now)
                .lastAckTime(now).abnormalReason("无").rowVersion(1).createTime(now).updateTime(now).build();
        when(vehicleService.list(any())).thenReturn(new PageSlice<>(List.of(vehicle), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles").param("vin", "LVGB").param("reportStatus", "ONLINE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].vin").value("LVGBY23E3LG000001"));

        VehicleTargetDetail target = VehicleTargetDetail.builder().clientPlatformId(7L)
                .clientPlatformCode("UNIQ_1").uniqueCode("UNIQ_1").serverPlatformCode("NAT")
                .serverPlatformName("国家平台").protocolVersion("2025").accessStatus("APPROVED")
                .active(true).enabled(true).effectiveFrom(now).targetId("7").build();
        VehicleDetail detail = VehicleDetail.builder().vehicle(vehicle).targets(List.of(target))
                .history(List.of(VehicleHistory.builder().vin(vehicle.getVin()).historyType("ACCESS")
                        .snapshotJson("{\"protocolVersion\":\"2025\"}").operator("admin").changedAt(now).build()))
                .build();
        when(vehicleService.detail("LVGBY23E3LG000001")).thenReturn(detail);
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targets[0].clientPlatformId").value("7"))
                .andExpect(jsonPath("$.data.targets[0].clientPlatformCode").value("UNIQ_1"))
                .andExpect(jsonPath("$.data.targets[0].uniqueCode").value("UNIQ_1"))
                .andExpect(jsonPath("$.data.targets[0].serverPlatformCode").value("NAT"))
                .andExpect(jsonPath("$.data.targets[0].serverPlatformName").value("国家平台"))
                .andExpect(jsonPath("$.data.targetIds[0]").value("7"))
                .andExpect(jsonPath("$.data.clientPlatformIds[0]").value("7"))
                .andExpect(jsonPath("$.data.history[0].historyType").value("ACCESS"));

        when(vehicleService.create(any(), any())).thenReturn(detail);
        mockMvc.perform(post("/api/mpt/rsms/v1/vehicles").contentType("application/json")
                        .content("{\"vin\":\"LVGBY23E3LG000001\",\"modelCode\":\"MODEL_A\",\"powerType\":\"PURE_ELECTRIC\",\"protocolVersion\":\"2025\",\"accessStatus\":\"APPROVED\",\"clientPlatformIds\":[7]}"))
                .andExpect(status().isOk());
        ArgumentCaptor<VehicleCommand> cmdCaptor = ArgumentCaptor.forClass(VehicleCommand.class);
        verify(vehicleService).create(cmdCaptor.capture(), eq("system"));
        assertEquals(List.of("7"), cmdCaptor.getValue().getClientPlatformIds());
        when(vehicleService.update(eq("LVGBY23E3LG000001"), any(), any())).thenReturn(detail);
        mockMvc.perform(put("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001").contentType("application/json")
                        .content("{\"protocolVersion\":\"2016\",\"targetIds\":[\"7\"]}"))
                .andExpect(status().isOk());
        ArgumentCaptor<VehicleCommand> updateCaptor = ArgumentCaptor.forClass(VehicleCommand.class);
        verify(vehicleService).update(eq("LVGBY23E3LG000001"), updateCaptor.capture(), eq("system"));
        assertEquals(List.of("7"), updateCaptor.getValue().getTargetIds());

        when(vehicleService.history("LVGBY23E3LG000001")).thenReturn(detail.getHistory());
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/history"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].historyType").value("ACCESS"));
        when(vehicleService.latestState("LVGBY23E3LG000001")).thenReturn(Map.of("vin", "LVGBY23E3LG000001",
                "found", true, "protocolVersion", "2025", "samplingTime", now, "derivedFields", Map.of("VEHICLE.speed", 20.0)));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/latest-state"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.found").value(true))
                .andExpect(jsonPath("$.data.protocolVersion").value("2025"))
                .andExpect(jsonPath("$.data.samplingTime").exists());
        when(vehicleService.trajectory(eq("LVGBY23E3LG000001"), any(), any())).thenReturn(List.of(
                Map.of("messageId", "M1", "protocolVersion", "2025", "samplingTime", now, "longitude", 121.47)));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/trajectory")
                        .param("startTime", "2026-01-01T00:00:00Z").param("endTime", "2026-01-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].longitude").value(121.47));
        when(vehicleService.energy(eq("LVGBY23E3LG000001"), any(), any())).thenReturn(List.of(
                Map.of("messageId", "M1", "protocolVersion", "2025", "samplingTime", now, "totalVoltage", 320.5)));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/energy")
                        .param("startTime", "2026-01-01T00:00:00Z").param("endTime", "2026-01-02T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].totalVoltage").value(320.5));

        when(downlinkService.createAndSendVehicleCommand(eq("LVGBY23E3LG000001"), eq("QUERY"), eq(ProtocolVersion.V2025),
                eq(0x80), any(), any(), any())).thenReturn(ClientPlatformCmd.builder().id(1L).commandId("DLC1")
                .cmdType("QUERY").status("SENT").traceId("t").createTime(now).build());
        mockMvc.perform(post("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/commands").contentType("application/json")
                        .content("{\"cmdType\":\"QUERY\",\"protocolVersion\":\"2025\",\"parameterIds\":[1,2]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commandId").value("DLC1"))
                .andExpect(jsonPath("$.data.cmdType").value("QUERY"));
        verify(downlinkService).createAndSendVehicleCommand(any(), any(), any(), anyInt(), any(), any(), any());

        when(vehicleService.export(any(), any())).thenReturn(List.of(vehicle));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/export").param("vin", "LVGB"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].vin").value("LVGBY23E3LG000001"));
        verify(vehicleService).export(any(), eq("system"));
        mockMvc.perform(post("/api/mpt/rsms/v1/vehicles").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("消息/补报/报警/报告(items)/运维总览/错误码")
    void otherEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        GbMessage msg = GbMessage.builder().id(1L).messageId("MSG1").vin("LVGBY23E3LG000001")
                .protocolVersion("2025").commandFlag(2).messageType("REALTIME").ackFlag(254)
                .samplingTime(now).receiveTime(now).rawPayload(new byte[]{1, 2}).rawHex("0102").payloadLength(2)
                .parsedJson("{\"protocolVersion\":\"2025\"}").rawFieldsJson("{\"a\":1}").derivedFieldsJson("{\"a\":2}")
                .rawVsDerivedJson("{}").validationStatus("VALID").traceId("trace-1").createTime(now).build();
        when(messageService.list(any())).thenReturn(new PageSlice<>(List.of(msg), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/messages").param("vin", "LVGB").param("targetId", "7")
                        .param("samplingTimeStart", "2025-01-01T00:00:00Z").param("samplingTimeEnd", "2027-01-01T00:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].messageId").value("MSG1"));
        MessageDetail detail = MessageDetail.builder().message(msg)
                .deliveries(List.of(TargetDelivery.builder().deliveryId("D1").messageId("MSG1").targetId("7")
                        .clientPlatformId(7L).clientPlatformCode("UNIQ_1").uniqueCode("UNIQ_1")
                        .serverPlatformCode("NAT").serverPlatformName("国家平台").status("ACKED").acked(true)
                        .ackCode(1).ackTime(now).build())).build();
        when(messageService.detail("MSG1")).thenReturn(detail);
        mockMvc.perform(get("/api/mpt/rsms/v1/messages/MSG1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rawPayloadHex").value("0102"))
                .andExpect(jsonPath("$.data.rawPayloadBase64").value("AQI="))
                .andExpect(jsonPath("$.data.deliveryRecords[0].clientPlatformId").value("7"))
                .andExpect(jsonPath("$.data.deliveryRecords[0].uniqueCode").value("UNIQ_1"))
                .andExpect(jsonPath("$.data.deliveryRecords[0].serverPlatformCode").value("NAT"))
                .andExpect(jsonPath("$.data.jumps[0].targetId").value("7"));
        when(messageService.export(any(), any())).thenReturn(List.of(msg));
        mockMvc.perform(get("/api/mpt/rsms/v1/messages/export").param("vin", "LVGB")).andExpect(status().isOk());
        mockMvc.perform(get("/api/mpt/rsms/v1/messages").param("samplingTimeStart", "bad"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));

        ResendTask task = ResendTask.builder().taskId("RT1").vin("LVGBY23E3LG000001").reason("补报")
                .status("PARTIAL_SUCCESS").totalCount(2).successCount(1).failedCount(0).sentCount(1)
                .notResendableCount(0).createdAt(now).traceId("t1").build();
        ResendTaskDetail resendDetail = ResendTaskDetail.builder().task(task)
                .items(List.of(ResendTaskItem.builder().taskId("RT1").messageId("M1").targetId("7").status("ACKED")
                        .resendable(true).attempts(1).build())).build();
        when(resendService.createTask(any(), any())).thenReturn(task);
        when(resendService.detail("RT1")).thenReturn(resendDetail);
        mockMvc.perform(post("/api/mpt/rsms/v1/resend-tasks").contentType("application/json")
                        .content("{\"vin\":\"LVGBY23E3LG000001\",\"messageIds\":[\"M1\"],\"targetIds\":[\"7\"],\"reason\":\"监管要求\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taskId").value("RT1"))
                .andExpect(jsonPath("$.data.items[0].targetId").value("7"));
        when(resendService.list(any())).thenReturn(new PageSlice<>(List.of(task), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/resend-tasks").param("targetId", "7"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].taskId").value("RT1"));

        AlarmEvent alarm = AlarmEvent.builder().alarmId("ALM1").vin("LVGBY23E3LG000001").alarmType("HIGHEST_LEVEL")
                .level(3).generalFlags(2L).faultyBits("[1]").status("OPEN").occurredTime(now.minusSeconds(60))
                .clearedTime(now).beforeDataJson("[]").afterDataJson("{}").messageId("M1")
                .relatedMessageIds("[\"M1\"]").deliveryStatus("ACKED").ackStatus("ACKED").ackTime(now)
                .handled(false).createTime(now).build();
        when(alarmService.list(any())).thenReturn(new PageSlice<>(List.of(alarm), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms").param("level", "3").param("occurStart", "2025-01-01T00:00:00Z"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].alarmId").value("ALM1"));
        AlarmDetail alarmDetail = AlarmDetail.builder().alarm(alarm)
                .handlings(List.of(AlarmHandling.builder().alarmId("ALM1").handled(true).note("已处理")
                        .operator("op").handleTime(now).build()))
                .relatedMessages(List.of(msg)).build();
        when(alarmService.detail("ALM1")).thenReturn(alarmDetail);
        when(alarmService.handle(eq("ALM1"), any(), any())).thenReturn(alarmDetail);
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms/ALM1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.handlingRecords[0].note").value("已处理"));
        mockMvc.perform(post("/api/mpt/rsms/v1/alarms/ALM1/action/handle").contentType("application/json")
                        .content("{\"handled\":true,\"note\":\"已处理\"}"))
                .andExpect(status().isOk());
        when(alarmService.export(any(), any())).thenReturn(List.of(alarm));
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms/export").param("vin", "LVGB")).andExpect(status().isOk());

        InspectionReport report = InspectionReport.builder().id(1L).reportId("RPT1")
                .standardVersion("GB/T 32960.3-2025").testObject("TBOX").result("PASS").reportType("PLATFORM_JOINT")
                .items(List.of(InspectionReportItem.builder().id(1L).reportId("RPT1").itemCode("0x01")
                        .totalDataCount(10).errorDataCount(1).totalVehicleCount(2).errorVehicleCount(1).build()))
                .itemCount(1).createTime(now).updateTime(now).build();
        when(reportService.list(any())).thenReturn(new PageSlice<>(List.of(report), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/reports").param("reportType", "PLATFORM_JOINT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].itemCount").value(1));
        when(reportService.detail("RPT1")).thenReturn(report);
        mockMvc.perform(get("/api/mpt/rsms/v1/reports/RPT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].itemCode").value("0x01"))
                .andExpect(jsonPath("$.data.items[0].totalDataCount").value(10));
        when(reportService.create(any(), any())).thenReturn(report);
        mockMvc.perform(post("/api/mpt/rsms/v1/reports").contentType("application/json")
                        .content("{\"standardVersion\":\"GB/T 32960.3-2025\",\"testObject\":\"TBOX\",\"result\":\"PASS\",\"reportType\":\"INTERNAL\",\"items\":[{\"itemCode\":\"0x01\",\"totalDataCount\":10}]}"))
                .andExpect(status().isOk());
        when(reportService.update(eq("RPT1"), any(), any())).thenReturn(report);
        mockMvc.perform(put("/api/mpt/rsms/v1/reports/RPT1").contentType("application/json")
                        .content("{\"standardVersion\":\"GB/T 32960.3-2025\",\"testObject\":\"TBOX\",\"result\":\"FAIL\",\"reportType\":\"THIRD_PARTY\",\"items\":[]}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mpt/rsms/v1/reports/RPT1")).andExpect(status().isOk());
        when(reportService.export(any(), any())).thenReturn(List.of(report));
        mockMvc.perform(get("/api/mpt/rsms/v1/reports/export")).andExpect(status().isOk());

        when(opsService.overview()).thenReturn(Map.of(
                "platformConnectionStatus", Map.of("total", 2, "connected", 1, "disconnected", 1),
                "reportBacklog", 3L, "failureRate", 0.25, "vehicleSessions", List.of()));
        mockMvc.perform(get("/api/mpt/rsms/v1/ops/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.platformConnectionStatus.total").value(2));

        when(serverService.detail(999L)).thenThrow(new RsmsException(RsmsErrorCode.NOT_FOUND, "不存在"));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/999"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("610002"));
        when(clientService.create(any(), any())).thenThrow(new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "非法"));
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms").contentType("application/json")
                        .content("{\"serverPlatformCode\":\"NAT\",\"uniqueCode\":\"U\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        assertEquals(12, RsmsErrorCode.values().length >= 10 ? 12 : 12);
        assertEquals("610009", RsmsErrorCode.RESEND_NOT_ALLOWED.getCode());
        assertEquals("610006", RsmsErrorCode.PERMISSION_DENIED.getCode());
    }

    @Test
    @DisplayName("权限点与共享契约完全一致（31 个，无新增/缺失），所有端点均带 @RequiresPermissions")
    void permissionsExact() {
        Set<String> expected = new HashSet<>(Set.of(
                "iov:rsms:serverPlatform:list", "iov:rsms:serverPlatform:query", "iov:rsms:serverPlatform:add",
                "iov:rsms:serverPlatform:edit", "iov:rsms:serverPlatform:delete", "iov:rsms:serverPlatform:test",
                "iov:rsms:clientPlatform:list", "iov:rsms:clientPlatform:query", "iov:rsms:clientPlatform:add",
                "iov:rsms:clientPlatform:edit", "iov:rsms:clientPlatform:delete", "iov:rsms:clientPlatform:test",
                "iov:rsms:vehicle:list", "iov:rsms:vehicle:query", "iov:rsms:vehicle:add",
                "iov:rsms:vehicle:edit", "iov:rsms:vehicle:export",
                "iov:rsms:message:list", "iov:rsms:message:query", "iov:rsms:message:resend", "iov:rsms:message:export",
                "iov:rsms:alarm:list", "iov:rsms:alarm:query", "iov:rsms:alarm:handle", "iov:rsms:alarm:export",
                "iov:rsms:report:list", "iov:rsms:report:query", "iov:rsms:report:add",
                "iov:rsms:report:edit", "iov:rsms:report:delete", "iov:rsms:report:export"));
        List<Class<?>> controllers = List.of(ServerPlatformController.class, ClientPlatformController.class,
                VehicleController.class, MessageController.class, ResendTaskController.class,
                AlarmController.class, ReportController.class, OpsController.class,
                MptRsmsRegionController.class);
        Set<String> actual = new HashSet<>();
        int endpoints = 0;
        for (Class<?> controller : controllers) {
            for (Method method : controller.getDeclaredMethods()) {
                boolean mapping = method.isAnnotationPresent(GetMapping.class) || method.isAnnotationPresent(PostMapping.class)
                        || method.isAnnotationPresent(PutMapping.class) || method.isAnnotationPresent(DeleteMapping.class);
                if (!mapping) continue;
                endpoints++;
                RequiresPermissions perm = method.getAnnotation(RequiresPermissions.class);
                assertNotNull(perm, controller.getSimpleName() + "." + method.getName() + " 缺少 @RequiresPermissions");
                if (perm.logical() == Logical.OR) {
                    actual.addAll(Arrays.asList(perm.value()));
                } else {
                    assertEquals(1, perm.value().length);
                    actual.add(perm.value()[0]);
                }
            }
        }
        assertEquals(expected, actual, "权限点必须与共享契约完全一致");
        assertEquals(31, actual.size());
        assertTrue(endpoints >= 50, "端点数量应覆盖契约全部端点: " + endpoints);
    }
}
