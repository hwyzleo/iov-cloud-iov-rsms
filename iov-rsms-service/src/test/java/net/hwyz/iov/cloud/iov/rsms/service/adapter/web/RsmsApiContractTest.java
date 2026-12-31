package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.*;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.*;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.*;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformRole;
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

@DisplayName("IOV-RSMS 后台管理 API 契约/权限点/错误码/分页导出")
class RsmsApiContractTest {

    private PlatformAppService platformService;
    private VehicleAppService vehicleService;
    private MessageAppService messageService;
    private ResendService resendService;
    private AlarmAppService alarmService;
    private ReportAppService reportService;
    private OpsAppService opsService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        platformService = mock(PlatformAppService.class);
        vehicleService = mock(VehicleAppService.class);
        messageService = mock(MessageAppService.class);
        resendService = mock(ResendService.class);
        alarmService = mock(AlarmAppService.class);
        reportService = mock(ReportAppService.class);
        opsService = mock(OpsAppService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new ServerPlatformController(platformService),
                        new ClientPlatformController(platformService),
                        new VehicleController(vehicleService),
                        new MessageController(messageService),
                        new ResendTaskController(resendService),
                        new AlarmController(alarmService),
                        new ReportController(reportService),
                        new OpsController(opsService))
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();
    }

    private PlatformTarget platform(String role, String type) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return PlatformTarget.builder().id(1L).targetId("PT1").platformRole(role).platformType(type)
                .name("国家平台").code("NAT").regionCode("310000").protocolVersion("2025")
                .endpointUrl("https://nat.example").credentialRef("cred_secret").credentialConfigured(true)
                .credentialMasked("******cret").accessStatus("APPROVED").enabled(true)
                .vehicleScope("{\"mode\":\"ALL\"}").messageMapping("{}")
                .lastTestTime(now).lastTestSuccess(true).lastTestMessage("ok").rowVersion(1)
                .createTime(now).updateTime(now).build();
    }

    @Test
    @DisplayName("服务端平台：分页参数/响应信封/详情/新增/修改/删除/测试/校验错误")
    void serverPlatformEndpoints() throws Exception {
        when(platformService.list(eq(PlatformRole.SERVER), any())).thenReturn(
                new PageSlice<>(List.of(platform("SERVER", null)), 11));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms")
                        .param("pageNum", "2").param("pageSize", "999").param("keyword", "国家")
                        .param("regionCode", "310000").param("enabled", "true").param("accessStatus", "APPROVED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").exists())
                .andExpect(jsonPath("$.data.total").value(11))
                .andExpect(jsonPath("$.data.pageNum").value(2))
                .andExpect(jsonPath("$.data.pageSize").value(200))
                .andExpect(jsonPath("$.data.records[0].targetId").value("PT1"))
                .andExpect(jsonPath("$.data.records[0].credentialConfigured").value(true))
                .andExpect(jsonPath("$.data.records[0].credentialMasked").value("******cret"))
                .andExpect(jsonPath("$.data.records[0].credentialRef").doesNotExist())
                .andExpect(jsonPath("$.data.records[0].credentialValue").doesNotExist());
        ArgumentCaptor<PlatformQuery> captor = ArgumentCaptor.forClass(PlatformQuery.class);
        verify(platformService).list(eq(PlatformRole.SERVER), captor.capture());
        assertEquals(2, captor.getValue().getPageNum());
        assertEquals(200, captor.getValue().getPageSize());
        assertEquals("国家", captor.getValue().getKeyword());
        assertEquals("310000", captor.getValue().getRegionCode());
        assertEquals(true, captor.getValue().getEnabled());
        assertEquals("APPROVED", captor.getValue().getAccessStatus());

        when(platformService.detail(PlatformRole.SERVER, "PT1")).thenReturn(platform("SERVER", null));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/PT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.endpointUrl").value("https://nat.example"))
                .andExpect(jsonPath("$.data.lastTestSuccess").value(true));

        when(platformService.create(eq(PlatformRole.SERVER), any(), eq("system"))).thenReturn(platform("SERVER", null));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"国家平台\",\"code\":\"NAT\",\"regionCode\":\"310000\",\"protocolVersion\":\"2025\",\"endpointUrl\":\"https://nat.example\",\"credentialRef\":\"cred_secret\",\"vehicleScope\":\"{\\\"mode\\\":\\\"ALL\\\"}\",\"messageMapping\":\"{}\",\"enabled\":true,\"accessStatus\":\"APPROVED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetId").value("PT1"));
        when(platformService.update(eq(PlatformRole.SERVER), eq("PT1"), any(), eq("system")))
                .thenReturn(platform("SERVER", null));
        mockMvc.perform(put("/api/mpt/rsms/v1/server-platforms/PT1").contentType("application/json")
                        .content("{\"name\":\"国家平台2\",\"code\":\"NAT\",\"protocolVersion\":\"2025\",\"rowVersion\":1}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mpt/rsms/v1/server-platforms/PT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));
        verify(platformService).delete(PlatformRole.SERVER, "PT1", "system");

        when(platformService.testConnectivity(PlatformRole.SERVER, "PT1", "system")).thenReturn(
                ConnectivityResult.builder().success(false).message("连接超时").testedAt(Instant.parse("2026-01-01T00:00:00Z")).build());
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms/PT1/action/test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.success").value(false))
                .andExpect(jsonPath("$.data.message").value("连接超时"))
                .andExpect(jsonPath("$.data.testedAt").exists());

        // 请求体校验失败 -> 610001 + 400
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
        // 非法 JSON -> 610001
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("客户端平台：platformType 过滤与全端点")
    void clientPlatformEndpoints() throws Exception {
        when(platformService.list(eq(PlatformRole.CLIENT), any())).thenReturn(
                new PageSlice<>(List.of(platform("CLIENT", "LOCAL")), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms").param("platformType", "LOCAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].platformType").value("LOCAL"));
        ArgumentCaptor<PlatformQuery> captor = ArgumentCaptor.forClass(PlatformQuery.class);
        verify(platformService).list(eq(PlatformRole.CLIENT), captor.capture());
        assertEquals("LOCAL", captor.getValue().getPlatformType());

        when(platformService.detail(PlatformRole.CLIENT, "PT1")).thenReturn(platform("CLIENT", "LOCAL"));
        mockMvc.perform(get("/api/mpt/rsms/v1/client-platforms/PT1")).andExpect(status().isOk());
        when(platformService.create(eq(PlatformRole.CLIENT), any(), any())).thenReturn(platform("CLIENT", "LOCAL"));
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms").contentType("application/json")
                        .content("{\"name\":\"地方平台\",\"code\":\"LOCAL\",\"platformType\":\"LOCAL\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isOk());
        when(platformService.update(eq(PlatformRole.CLIENT), eq("PT1"), any(), any())).thenReturn(platform("CLIENT", "LOCAL"));
        mockMvc.perform(put("/api/mpt/rsms/v1/client-platforms/PT1").contentType("application/json")
                        .content("{\"name\":\"地方平台2\",\"code\":\"LOCAL\",\"platformType\":\"LOCAL\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mpt/rsms/v1/client-platforms/PT1")).andExpect(status().isOk());
        when(platformService.testConnectivity(PlatformRole.CLIENT, "PT1", "system")).thenReturn(
                ConnectivityResult.builder().success(true).message("ok").testedAt(Instant.now()).build());
        mockMvc.perform(post("/api/mpt/rsms/v1/client-platforms/PT1/action/test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.success").value(true));
    }

    @Test
    @DisplayName("车辆：列表/导出/详情/新增/修改/历史及字段")
    void vehicleEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        VehicleAccess vehicle = VehicleAccess.builder().id(1L).vin("LVGBY23E3LG000001").modelCode("MODEL_A")
                .powerType("PURE_ELECTRIC").terminalId("T1").enterpriseCode("ENT1").regionCode("310000")
                .protocolVersion("2025").accessStatus("APPROVED").effectiveFrom(now.minusSeconds(3600))
                .lastReportStatus("ONLINE").lastSamplingTime(now).lastReceiveTime(now).lastForwardTime(now)
                .lastAckTime(now).abnormalReason("无").rowVersion(1).createTime(now).updateTime(now).build();
        when(vehicleService.list(any())).thenReturn(new PageSlice<>(List.of(vehicle), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles")
                        .param("pageNum", "1").param("pageSize", "20").param("vin", "LVGB")
                        .param("modelCode", "MODEL_A").param("terminalId", "T1").param("regionCode", "310000")
                        .param("accessStatus", "APPROVED").param("reportStatus", "ONLINE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].vin").value("LVGBY23E3LG000001"))
                .andExpect(jsonPath("$.data.records[0].lastSamplingTime").exists())
                .andExpect(jsonPath("$.data.records[0].abnormalReason").value("无"));
        ArgumentCaptor<VehicleQuery> captor = ArgumentCaptor.forClass(VehicleQuery.class);
        verify(vehicleService).list(captor.capture());
        assertEquals("LVGB", captor.getValue().getVin());
        assertEquals("ONLINE", captor.getValue().getReportStatus());

        VehicleDetail detail = VehicleDetail.builder().vehicle(vehicle)
                .targets(List.of(platform("CLIENT", "NATIONAL")))
                .history(List.of(VehicleHistory.builder().vin(vehicle.getVin()).historyType("ACCESS")
                        .snapshotJson("{\"protocolVersion\":\"2025\"}").operator("admin").changedAt(now).build()))
                .build();
        when(vehicleService.detail("LVGBY23E3LG000001")).thenReturn(detail);
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.vin").value("LVGBY23E3LG000001"))
                .andExpect(jsonPath("$.data.targets[0].targetId").value("PT1"))
                .andExpect(jsonPath("$.data.history[0].historyType").value("ACCESS"))
                .andExpect(jsonPath("$.data.abnormalReason").value("无"));

        when(vehicleService.create(any(), any())).thenReturn(detail);
        mockMvc.perform(post("/api/mpt/rsms/v1/vehicles").contentType("application/json")
                        .content("{\"vin\":\"LVGBY23E3LG000001\",\"modelCode\":\"MODEL_A\",\"powerType\":\"PURE_ELECTRIC\",\"terminalId\":\"T1\",\"enterpriseCode\":\"ENT1\",\"regionCode\":\"310000\",\"protocolVersion\":\"2025\",\"accessStatus\":\"APPROVED\",\"effectiveFrom\":\"2026-01-01T00:00:00Z\",\"targetIds\":[\"PT1\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targets[0].targetId").value("PT1"));
        when(vehicleService.update(eq("LVGBY23E3LG000001"), any(), any())).thenReturn(detail);
        mockMvc.perform(put("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001").contentType("application/json")
                        .content("{\"protocolVersion\":\"2016\",\"targetIds\":[\"PT1\"]}"))
                .andExpect(status().isOk());
        when(vehicleService.history("LVGBY23E3LG000001")).thenReturn(detail.getHistory());
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/LVGBY23E3LG000001/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].historyType").value("ACCESS"));
        when(vehicleService.export(any(), any())).thenReturn(List.of(vehicle));
        mockMvc.perform(get("/api/mpt/rsms/v1/vehicles/export").param("vin", "LVGB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].vin").value("LVGBY23E3LG000001"));
        verify(vehicleService).export(any(), eq("system"));

        // 校验失败（缺 vin）
        mockMvc.perform(post("/api/mpt/rsms/v1/vehicles").contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("消息：分页过滤/详情全字段/导出")
    void messageEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        byte[] raw = new byte[]{0x24, 0x24, 1, 2};
        GbMessage msg = GbMessage.builder().id(1L).messageId("MSG1").vin("LVGBY23E3LG000001")
                .protocolVersion("2025").commandFlag(2).messageType("REALTIME").ackFlag(254)
                .samplingTime(now).receiveTime(now).rawPayload(raw).rawHex("24240102").payloadLength(4)
                .parsedJson("{\"protocolVersion\":\"2025\",\"rawFields\":{\"speed\":{\"raw\":1}},\"derivedFields\":{\"speed\":1}}")
                .rawFieldsJson("{\"speed\":1}").derivedFieldsJson("{\"speed\":1}")
                .rawVsDerivedJson("{\"speed\":{\"raw\":1234,\"derived\":123.4,\"quality\":\"VALID\"}}")
                .validationStatus("VALID").traceId("trace-1").createTime(now).build();
        when(messageService.list(any())).thenReturn(new PageSlice<>(List.of(msg), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/messages")
                        .param("pageNum", "1").param("pageSize", "20").param("vin", "LVGB")
                        .param("messageType", "REALTIME").param("protocolVersion", "2025")
                        .param("samplingTimeStart", "2025-01-01T00:00:00Z").param("samplingTimeEnd", "2027-01-01T00:00:00Z")
                        .param("targetId", "PT1").param("deliveryStatus", "ACKED").param("errorCode", "X")
                        .param("keyword", "MSG"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].messageId").value("MSG1"))
                .andExpect(jsonPath("$.data.records[0].rawPayloadHex").value("24240102"));
        ArgumentCaptor<MessageQuery> captor = ArgumentCaptor.forClass(MessageQuery.class);
        verify(messageService).list(captor.capture());
        assertEquals("LVGB", captor.getValue().getVin());
        assertEquals("REALTIME", captor.getValue().getMessageType());
        assertEquals("2025", captor.getValue().getProtocolVersion());
        assertNotNull(captor.getValue().getSamplingTimeStart());
        assertEquals("PT1", captor.getValue().getTargetId());
        assertEquals("ACKED", captor.getValue().getDeliveryStatus());
        assertEquals("X", captor.getValue().getErrorCode());
        assertEquals("MSG", captor.getValue().getKeyword());

        MessageDetail detail = MessageDetail.builder().message(msg)
                .anomalies(List.of(MessageAnomaly.builder().anomalyId("A1").messageId("MSG1")
                        .anomalyType("ABNORMAL_VALUE").severity("WARN").detail("异常").build()))
                .deliveries(List.of(TargetDelivery.builder().deliveryId("D1").messageId("MSG1").targetId("PT1")
                        .status("ACKED").acked(true).ackCode(1).ackTime(now).traceId("trace-1").build()))
                .resendTasks(List.of(ResendTask.builder().taskId("RT1").vin("LVGBY23E3LG000001").status("COMPLETED").build()))
                .build();
        when(messageService.detail("MSG1")).thenReturn(detail);
        mockMvc.perform(get("/api/mpt/rsms/v1/messages/MSG1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.messageId").value("MSG1"))
                .andExpect(jsonPath("$.data.rawPayloadHex").value("24240102"))
                .andExpect(jsonPath("$.data.rawPayloadBase64").value("JCQBAg=="))
                .andExpect(jsonPath("$.data.parsedFields.protocolVersion").value("2025"))
                .andExpect(jsonPath("$.data.rawFields.speed").value(1))
                .andExpect(jsonPath("$.data.derivedFields.speed").value(1))
                .andExpect(jsonPath("$.data.rawVsDerived.speed.raw").value(1234))
                .andExpect(jsonPath("$.data.rawVsDerivedMarked").value(true))
                .andExpect(jsonPath("$.data.anomalies[0].anomalyType").value("ABNORMAL_VALUE"))
                .andExpect(jsonPath("$.data.deliveryRecords[0].status").value("ACKED"))
                .andExpect(jsonPath("$.data.jumps[0].targetId").value("PT1"))
                .andExpect(jsonPath("$.data.resendTasks[0].taskId").value("RT1"));

        when(messageService.export(any(), any())).thenReturn(List.of(msg));
        mockMvc.perform(get("/api/mpt/rsms/v1/messages/export").param("vin", "LVGB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].messageId").value("MSG1"));
        verify(messageService).export(any(), eq("system"));
        // 时间格式非法 -> 610001
        mockMvc.perform(get("/api/mpt/rsms/v1/messages").param("samplingTimeStart", "not-a-time"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("补报任务：新建/列表/详情/校验")
    void resendEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        ResendTask task = ResendTask.builder().taskId("RT1").vin("LVGBY23E3LG000001").reason("补报")
                .status("PARTIAL_SUCCESS").totalCount(2).successCount(1).failedCount(0).sentCount(1)
                .notResendableCount(0).createdAt(now).traceId("t1").build();
        ResendTaskDetail detail = ResendTaskDetail.builder().task(task)
                .items(List.of(
                        ResendTaskItem.builder().taskId("RT1").messageId("M1").targetId("PT1").status("ACKED")
                                .resendable(true).attempts(1).build(),
                        ResendTaskItem.builder().taskId("RT1").messageId("M2").targetId("PT1").status("NOT_RESENDABLE")
                                .resendable(false).notResendableReason("EXCEED_7_DAYS").build()))
                .build();
        when(resendService.createTask(any(), any())).thenReturn(task);
        when(resendService.detail("RT1")).thenReturn(detail);
        mockMvc.perform(post("/api/mpt/rsms/v1/resend-tasks").contentType("application/json")
                        .content("{\"vin\":\"LVGBY23E3LG000001\",\"messageIds\":[\"M1\",\"M2\"],\"targetIds\":[\"PT1\"],\"reason\":\"监管要求\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taskId").value("RT1"))
                .andExpect(jsonPath("$.data.status").value("PARTIAL_SUCCESS"))
                .andExpect(jsonPath("$.data.items[0].status").value("ACKED"))
                .andExpect(jsonPath("$.data.unresendableRanges[0].notResendableReason").value("EXCEED_7_DAYS"));
        ArgumentCaptor<ResendTaskCommand> cmdCaptor = ArgumentCaptor.forClass(ResendTaskCommand.class);
        verify(resendService).createTask(cmdCaptor.capture(), eq("system"));
        assertEquals("LVGBY23E3LG000001", cmdCaptor.getValue().getVin());
        assertEquals(List.of("M1", "M2"), cmdCaptor.getValue().getMessageIds());
        assertEquals("监管要求", cmdCaptor.getValue().getReason());

        when(resendService.list(any())).thenReturn(new PageSlice<>(List.of(task), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/resend-tasks")
                        .param("pageNum", "1").param("pageSize", "20").param("vin", "LVGB")
                        .param("status", "PARTIAL_SUCCESS").param("targetId", "PT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].taskId").value("RT1"));
        ArgumentsCaptorHelper.verifyResendQuery(resendService);

        when(resendService.detail("RT1")).thenReturn(detail);
        mockMvc.perform(get("/api/mpt/rsms/v1/resend-tasks/RT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].messageId").value("M1"));
        // 缺 reason -> 610001
        mockMvc.perform(post("/api/mpt/rsms/v1/resend-tasks").contentType("application/json")
                        .content("{\"vin\":\"LVGBY23E3LG000001\",\"messageIds\":[\"M1\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("报警：分页过滤/详情/处理/导出")
    void alarmEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        AlarmEvent alarm = AlarmEvent.builder().alarmId("ALM1").vin("LVGBY23E3LG000001").alarmType("HIGHEST_LEVEL")
                .level(3).generalFlags(2L).faultyBits("[1]").status("OPEN").occurredTime(now.minusSeconds(60))
                .clearedTime(now).beforeDataJson("{\"b\":1}").afterDataJson("{\"a\":2}").messageId("M1")
                .relatedMessageIds("[\"M1\"]").deliveryStatus("ACKED").ackStatus("ACKED").ackTime(now)
                .handled(false).createTime(now).build();
        when(alarmService.list(any())).thenReturn(new PageSlice<>(List.of(alarm), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms")
                        .param("pageNum", "1").param("pageSize", "20").param("vin", "LVGB")
                        .param("level", "3").param("alarmType", "HIGHEST_LEVEL")
                        .param("occurStart", "2025-01-01T00:00:00Z").param("occurEnd", "2027-01-01T00:00:00Z")
                        .param("clearStart", "2025-01-01T00:00:00Z").param("clearEnd", "2027-01-01T00:00:00Z")
                        .param("deliveryStatus", "ACKED").param("handled", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].alarmId").value("ALM1"))
                .andExpect(jsonPath("$.data.records[0].level").value(3));
        ArgumentCaptor<AlarmQuery> captor = ArgumentCaptor.forClass(AlarmQuery.class);
        verify(alarmService).list(captor.capture());
        assertEquals(3, captor.getValue().getLevel());
        assertEquals("ACKED", captor.getValue().getDeliveryStatus());
        assertEquals(false, captor.getValue().getHandled());
        assertNotNull(captor.getValue().getOccurStart());
        assertNotNull(captor.getValue().getClearEnd());

        AlarmDetail detail = AlarmDetail.builder().alarm(alarm)
                .handlings(List.of(AlarmHandling.builder().alarmId("ALM1").handled(true).note("已处理")
                        .operator("op").handleTime(now).build()))
                .relatedMessages(List.of(GbMessage.builder().messageId("M1").vin("LVGBY23E3LG000001").build()))
                .monitoringWindows(List.of(MonitoringWindow.builder().windowId("W1").vin("LVGBY23E3LG000001")
                        .kind("LOW_VOLTAGE_1H").startTime(now).endTime(now.plusSeconds(3600)).status("CLOSED").build()))
                .build();
        when(alarmService.detail("ALM1")).thenReturn(detail);
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms/ALM1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alarmId").value("ALM1"))
                .andExpect(jsonPath("$.data.beforeData.b").value(1))
                .andExpect(jsonPath("$.data.afterData.a").value(2))
                .andExpect(jsonPath("$.data.handlingRecords[0].note").value("已处理"))
                .andExpect(jsonPath("$.data.handlings[0].handled").value(true))
                .andExpect(jsonPath("$.data.relatedMessages[0].messageId").value("M1"))
                .andExpect(jsonPath("$.data.monitoringWindows[0].kind").value("LOW_VOLTAGE_1H"))
                .andExpect(jsonPath("$.data.deliveryStatus").value("ACKED"));

        when(alarmService.handle(eq("ALM1"), any(), any())).thenReturn(detail);
        mockMvc.perform(post("/api/mpt/rsms/v1/alarms/ALM1/action/handle").contentType("application/json")
                        .content("{\"handled\":true,\"note\":\"已处理\"}"))
                .andExpect(status().isOk());
        ArgumentCaptor<AlarmHandleCommand> handleCaptor = ArgumentCaptor.forClass(AlarmHandleCommand.class);
        verify(alarmService).handle(eq("ALM1"), handleCaptor.capture(), eq("system"));
        assertEquals(true, handleCaptor.getValue().getHandled());
        assertEquals("已处理", handleCaptor.getValue().getNote());

        when(alarmService.export(any(), any())).thenReturn(List.of(alarm));
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms/export").param("vin", "LVGB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].alarmId").value("ALM1"));
        verify(alarmService).export(any(), eq("system"));
        mockMvc.perform(post("/api/mpt/rsms/v1/alarms/ALM1/action/handle").contentType("application/json")
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("检测报告：分页/详情/新增/修改/删除/导出/校验")
    void reportEndpoints() throws Exception {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        InspectionReport report = InspectionReport.builder().id(1L).reportId("RPT1")
                .standardVersion("GB/T 32960.3-2025").testObject("TBOX").modelCode("MODEL_A")
                .environment("台架").cases("[{}]").result("PASS").evidence("e").defects("none")
                .reportFile("file.pdf").reportType("PLATFORM_JOINT").createTime(now).updateTime(now).build();
        when(reportService.list(any())).thenReturn(new PageSlice<>(List.of(report), 1));
        mockMvc.perform(get("/api/mpt/rsms/v1/reports")
                        .param("pageNum", "1").param("pageSize", "20").param("standardVersion", "GB/T 32960.3-2025")
                        .param("testObject", "TBOX").param("modelCode", "MODEL_A")
                        .param("reportType", "PLATFORM_JOINT").param("result", "PASS").param("keyword", "GB"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].reportId").value("RPT1"))
                .andExpect(jsonPath("$.data.records[0].reportType").value("PLATFORM_JOINT"));
        ArgumentCaptor<ReportQuery> captor = ArgumentCaptor.forClass(ReportQuery.class);
        verify(reportService).list(captor.capture());
        assertEquals("GB/T 32960.3-2025", captor.getValue().getStandardVersion());
        assertEquals("PLATFORM_JOINT", captor.getValue().getReportType());

        when(reportService.detail("RPT1")).thenReturn(report);
        mockMvc.perform(get("/api/mpt/rsms/v1/reports/RPT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.testObject").value("TBOX"))
                .andExpect(jsonPath("$.data.standardVersion").value("GB/T 32960.3-2025"));
        when(reportService.create(any(), any())).thenReturn(report);
        mockMvc.perform(post("/api/mpt/rsms/v1/reports").contentType("application/json")
                        .content("{\"standardVersion\":\"GB/T 32960.3-2025\",\"testObject\":\"TBOX\",\"modelCode\":\"MODEL_A\",\"environment\":\"台架\",\"cases\":\"[{}]\",\"result\":\"PASS\",\"evidence\":\"e\",\"defects\":\"none\",\"reportFile\":\"file.pdf\",\"reportType\":\"PLATFORM_JOINT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportId").value("RPT1"));
        when(reportService.update(eq("RPT1"), any(), any())).thenReturn(report);
        mockMvc.perform(put("/api/mpt/rsms/v1/reports/RPT1").contentType("application/json")
                        .content("{\"standardVersion\":\"GB/T 32960.3-2025\",\"testObject\":\"TBOX\",\"result\":\"FAIL\",\"reportType\":\"THIRD_PARTY\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mpt/rsms/v1/reports/RPT1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deleted").value(true));
        when(reportService.export(any(), any())).thenReturn(List.of(report));
        mockMvc.perform(get("/api/mpt/rsms/v1/reports/export").param("reportType", "PLATFORM_JOINT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].reportId").value("RPT1"));
        verify(reportService).export(any(), eq("system"));
        mockMvc.perform(post("/api/mpt/rsms/v1/reports").contentType("application/json")
                        .content("{\"standardVersion\":\"2025\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("运维总览与错误码映射（610001~610010）")
    void opsAndErrorMapping() throws Exception {
        when(opsService.overview()).thenReturn(Map.of(
                "platformConnectionStatus", Map.of("total", 2, "connected", 1, "disconnected", 1),
                "reportBacklog", 3L, "failureRate", 0.25, "offlineVehicleCount", 1L,
                "certificateExpiringCount", 1L, "resendTaskStats", Map.of("total", 2)));
        mockMvc.perform(get("/api/mpt/rsms/v1/ops/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportBacklog").value(3))
                .andExpect(jsonPath("$.data.failureRate").value(0.25))
                .andExpect(jsonPath("$.data.platformConnectionStatus.total").value(2))
                .andExpect(jsonPath("$.data.resendTaskStats.total").value(2));

        // 错误码映射
        when(platformService.detail(PlatformRole.SERVER, "n404")).thenThrow(new RsmsException(RsmsErrorCode.NOT_FOUND, "不存在"));
        mockMvc.perform(get("/api/mpt/rsms/v1/server-platforms/n404"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("610002"));
        when(platformService.create(eq(PlatformRole.SERVER), any(), any())).thenThrow(new RsmsException(RsmsErrorCode.CONFLICT, "冲突"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"a\",\"code\":\"b\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("610003"));
        when(platformService.create(eq(PlatformRole.SERVER), any(), any())).thenThrow(new RsmsException(RsmsErrorCode.DEPENDENCY_UNAVAILABLE, "不可用"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"a\",\"code\":\"b\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("610004"));
        when(platformService.create(eq(PlatformRole.SERVER), any(), any())).thenThrow(new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "凭据无效"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"a\",\"code\":\"b\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610005"));
        when(platformService.create(eq(PlatformRole.SERVER), any(), any())).thenThrow(new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED, "版本不支持"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"a\",\"code\":\"b\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610007"));
        when(platformService.create(eq(PlatformRole.SERVER), any(), any())).thenThrow(new RsmsException(RsmsErrorCode.DUPLICATE, "重复"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"a\",\"code\":\"b\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("610008"));
        when(platformService.create(eq(PlatformRole.SERVER), any(), any())).thenThrow(new RsmsException(RsmsErrorCode.INTERNAL_ERROR, "内部"));
        mockMvc.perform(post("/api/mpt/rsms/v1/server-platforms").contentType("application/json")
                        .content("{\"name\":\"a\",\"code\":\"b\",\"protocolVersion\":\"2025\"}"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("610010"));
        // 参数类型不匹配
        when(alarmService.list(any())).thenReturn(new PageSlice<>(List.of(), 0));
        mockMvc.perform(get("/api/mpt/rsms/v1/alarms").param("level", "abc"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        // 错误码枚举完整
        assertEquals(10, RsmsErrorCode.values().length);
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
                AlarmController.class, ReportController.class, OpsController.class);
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
                assertEquals(1, perm.value().length);
                actual.add(perm.value()[0]);
            }
        }
        assertEquals(expected, actual, "权限点必须与共享契约完全一致");
        assertEquals(31, actual.size());
        assertEquals(35, endpoints);
    }

    private static final class ArgumentsCaptorHelper {
        static void verifyResendQuery(ResendService service) {
            ArgumentCaptor<ResendTaskQuery> captor = ArgumentCaptor.forClass(ResendTaskQuery.class);
            verify(service).list(captor.capture());
            assertEquals(1, captor.getValue().getPageNum());
            assertEquals("LVGB", captor.getValue().getVin());
            assertEquals("PARTIAL_SUCCESS", captor.getValue().getStatus());
            assertEquals("PT1", captor.getValue().getTargetId());
        }
    }
}
