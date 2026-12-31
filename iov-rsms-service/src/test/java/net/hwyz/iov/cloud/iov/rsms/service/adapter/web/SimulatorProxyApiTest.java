package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import net.hwyz.iov.cloud.framework.audit.annotation.Log;
import net.hwyz.iov.cloud.framework.audit.enums.BusinessType;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.framework.web.context.SecurityContextHolder;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.MptRsmsSimulatorController;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.SimulatorGateway;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSimulatorProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("管理后台模拟器代理 API：在线/离线/脱敏/校验/审计/导出过滤")
class SimulatorProxyApiTest {

    private static final String TOKEN = "test-sim-token";
    private static final String BASE = "http://sim.local:18089";
    private static final String API = BASE + "/api/rsms-sim/v1";

    private RsmsSimulatorProperties properties;
    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        properties = new RsmsSimulatorProperties();
        properties.setBaseUrl(BASE);
        properties.setApiToken(TOKEN);
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        mockMvc = buildMvc(new SimulatorGateway(properties, restTemplate), new AuditService(auditRepo));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.setLocalMap(new ConcurrentHashMap<>());
    }

    private MockMvc buildMvc(SimulatorGateway gateway, AuditService auditService) {
        return MockMvcBuilders.standaloneSetup(new MptRsmsSimulatorController(gateway, auditService))
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();
    }

    private String rawConfig(String policy, long delayMs, int rateMax, long windowMs, String invalidAction) {
        return "{"
                + "\"policy\":\"" + policy + "\","
                + "\"delayMs\":" + delayMs + ","
                + "\"rateLimitMaxPerWindow\":" + rateMax + ","
                + "\"rateLimitWindowMs\":" + windowMs + ","
                + "\"invalidFrameAction\":\"" + invalidAction + "\","
                + "\"host\":\"127.0.0.1\",\"port\":13296,\"protocolVersion\":\"2025\","
                + "\"expectedUniqueCodes\":\"CODE12345,AB\",\"expectedUsername\":\"operator\","
                + "\"expectedPasswordConfigured\":true,\"persistenceEnabled\":true,"
                + "\"tablePrefix\":\"tb_rsms_sim_\",\"retentionDays\":30,"
                + "\"expectedPassword\":\"PWD_SECRET\",\"password\":\"PWD_SECRET\",\"apiToken\":\"SECRET_TOKEN\""
                + "}";
    }

    private void expectGet(String pathAndQuery, String body) {
        server.expect(MockRestRequestMatchers.requestTo(API + pathAndQuery))
                .andExpect(MockRestRequestMatchers.method(HttpMethod.GET))
                .andExpect(MockRestRequestMatchers.header("X-Simulator-Token", TOKEN))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    @Test
    @DisplayName("在线代理：status/config/stats/frames/详情/check-results/sessions 形状与脱敏")
    void onlineQueryEndpoints() throws Exception {
        expectGet("/config", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":" + rawConfig("SUCCESS", 0, 0, 1000, "IGNORE") + "}");
        expectGet("/stats", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"totalFrames\":5,\"apiToken\":\"SECRET_TOKEN\"}}");
        MvcResult statusResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.config.policy").value("SUCCESS"))
                .andExpect(jsonPath("$.data.config.expectedUniqueCodes").value("C***5,***"))
                .andExpect(jsonPath("$.data.config.expectedUsername").value("o***r"))
                .andExpect(jsonPath("$.data.config.expectedPasswordConfigured").value(true))
                .andExpect(jsonPath("$.data.config.apiToken").doesNotExist())
                .andExpect(jsonPath("$.data.config.password").doesNotExist())
                .andExpect(jsonPath("$.data.config.expectedPassword").doesNotExist())
                .andExpect(jsonPath("$.data.stats.totalFrames").value(5))
                .andExpect(jsonPath("$.data.stats.apiToken").doesNotExist())
                .andExpect(jsonPath("$.data.checkedAt").exists())
                .andReturn();
        String statusJson = statusResult.getResponse().getContentAsString();
        assertFalse(statusJson.contains("SECRET_TOKEN"));
        assertFalse(statusJson.contains("PWD_SECRET"));
        assertFalse(statusJson.contains("CODE12345"));
        assertFalse(statusJson.contains("\"operator\""));
        server.verify();
        server.reset();

        expectGet("/config", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":" + rawConfig("SUCCESS", 0, 0, 1000, "IGNORE") + "}");
        MvcResult configResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.config.host").value("127.0.0.1"))
                .andExpect(jsonPath("$.data.config.port").value(13296))
                .andExpect(jsonPath("$.data.config.protocolVersion").value("2025"))
                .andExpect(jsonPath("$.data.config.expectedUniqueCodes").value("C***5,***"))
                .andExpect(jsonPath("$.data.config.expectedUsername").value("o***r"))
                .andExpect(jsonPath("$.data.config.expectedPasswordConfigured").value(true))
                .andExpect(jsonPath("$.data.config.persistenceEnabled").value(true))
                .andExpect(jsonPath("$.data.config.tablePrefix").value("tb_rsms_sim_"))
                .andExpect(jsonPath("$.data.config.retentionDays").value(30))
                .andExpect(jsonPath("$.data.config.apiToken").doesNotExist())
                .andExpect(jsonPath("$.data.config.password").doesNotExist())
                .andReturn();
        String configJson = configResult.getResponse().getContentAsString();
        assertFalse(configJson.contains("PWD_SECRET"));
        assertFalse(configJson.contains("SECRET_TOKEN"));
        server.verify();
        server.reset();

        expectGet("/stats", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"totalFrames\":9}}");
        mockMvc.perform(get("/api/mpt/rsms/v1/simulator/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.stats.totalFrames").value(9))
                .andExpect(jsonPath("$.data.checkedAt").exists());
        server.verify();
        server.reset();

        expectGet("/frames?pageNum=2&pageSize=50&vin=LVG12345678901234&messageType=REALTIME",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"records\":[{\"id\":11,\"vin\":\"LVG12345678901234\",\"password\":\"PWD_SECRET\"}],\"total\":1,\"pageNum\":2,\"pageSize\":50}}");
        MvcResult framesResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/frames")
                        .param("pageNum", "2").param("pageSize", "50")
                        .param("vin", "LVG12345678901234").param("messageType", "REALTIME"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.pageNum").value(2))
                .andExpect(jsonPath("$.data.pageSize").value(50))
                .andExpect(jsonPath("$.data.records[0].id").value("11"))
                .andExpect(jsonPath("$.data.records[0].password").doesNotExist())
                .andReturn();
        assertFalse(framesResult.getResponse().getContentAsString().contains("PWD_SECRET"));
        server.verify();
        server.reset();

        expectGet("/frames/11",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"id\":11,\"vin\":\"LVG12345678901234\","
                        + "\"rawHex\":\"2424\",\"rawBase64\":\"JCQ=\",\"parsedFields\":{\"ok\":\"v\",\"password\":\"PWD_SECRET\"},"
                        + "\"validationIssues\":[],\"responsePolicy\":\"SUCCESS\",\"responseAckCode\":0,"
                        + "\"responseSent\":true,\"error\":null,\"messageType\":\"REALTIME\",\"protocolVersion\":\"2025\","
                        + "\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T10:00:00Z\",\"apiToken\":\"SECRET_TOKEN\"}}");
        MvcResult detailResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/frames/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.frame.rawHex").value("2424"))
                .andExpect(jsonPath("$.data.frame.parsedFields.ok").value("v"))
                .andExpect(jsonPath("$.data.frame.parsedFields.password").doesNotExist())
                .andExpect(jsonPath("$.data.frame.apiToken").doesNotExist())
                .andReturn();
        String detailJson = detailResult.getResponse().getContentAsString();
        assertFalse(detailJson.contains("PWD_SECRET"));
        assertFalse(detailJson.contains("SECRET_TOKEN"));
        server.verify();
        server.reset();

        expectGet("/validation?vin=LVG12345678901234&validationStatus=VALID&messageType=REALTIME",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":[{\"id\":11,\"vin\":\"LVG12345678901234\",\"validationStatus\":\"VALID\"}]}");
        mockMvc.perform(get("/api/mpt/rsms/v1/simulator/check-results")
                        .param("vin", "LVG12345678901234").param("validationStatus", "VALID").param("messageType", "REALTIME"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.records[0].id").value("11"))
                .andExpect(jsonPath("$.data.records[0].validationStatus").value("VALID"));
        server.verify();
        server.reset();

        expectGet("/sessions",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":["
                        + "{\"sessionId\":\"s1\",\"username\":\"simuser\",\"password\":\"PWD_SECRET\",\"apiToken\":\"SECRET_TOKEN\"},"
                        + "{\"sessionId\":\"s2\",\"username\":\"ab\"},"
                        + "{\"sessionId\":\"s3\",\"username\":\"u***r\"}]}");
        MvcResult sessionsResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/sessions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.records[0].sessionId").value("s1"))
                .andExpect(jsonPath("$.data.records[0].username").value("s***r"))
                .andExpect(jsonPath("$.data.records[0].password").doesNotExist())
                .andExpect(jsonPath("$.data.records[0].apiToken").doesNotExist())
                .andExpect(jsonPath("$.data.records[1].username").value("***"))
                .andExpect(jsonPath("$.data.records[2].username").value("u***r"))
                .andReturn();
        String sessionsJson = sessionsResult.getResponse().getContentAsString();
        assertFalse(sessionsJson.contains("simuser"));
        assertFalse(sessionsJson.contains("PWD_SECRET"));
        assertFalse(sessionsJson.contains("SECRET_TOKEN"));
        server.verify();
    }

    @Test
    @DisplayName("frames 详情 404/4xx 返回 online=true frame=null notFound=true 且 HTTP 200")
    void frameDetailNotFound() throws Exception {
        server.expect(MockRestRequestMatchers.requestTo(API + "/frames/404"))
                .andExpect(MockRestRequestMatchers.header("X-Simulator-Token", TOKEN))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"610002\",\"message\":\"报文不存在: 404\",\"data\":null}"));
        mockMvc.perform(get("/api/mpt/rsms/v1/simulator/frames/404"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.frame").doesNotExist())
                .andExpect(jsonPath("$.data.notFound").value(true))
                .andExpect(jsonPath("$.data.message").value("报文不存在: 404"));
        server.verify();
        server.reset();

        server.expect(MockRestRequestMatchers.requestTo(API + "/frames/400"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"610001\",\"message\":\"参数非法\",\"data\":null}"));
        mockMvc.perform(get("/api/mpt/rsms/v1/simulator/frames/400"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.frame").doesNotExist())
                .andExpect(jsonPath("$.data.notFound").value(true))
                .andExpect(jsonPath("$.data.message").value("参数非法"));
        server.verify();
    }

    @Test
    @DisplayName("export：模拟器仅接收 vin/messageType/validationStatus，proxy 过滤版本/IP/时间")
    void exportFiltering() throws Exception {
        String exportData = "{\"code\":\"000000\",\"message\":\"成功\",\"data\":["
                + "{\"id\":1,\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T11:00:00Z\"},"
                + "{\"id\":2,\"protocolVersion\":\"2016\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T11:00:00Z\"},"
                + "{\"id\":3,\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.2\",\"receivedAt\":\"2026-01-01T11:00:00Z\"},"
                + "{\"id\":4,\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T09:00:00Z\"},"
                + "{\"id\":5,\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T13:00:00Z\"},"
                + "{\"id\":6,\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":null},"
                + "{\"id\":7,\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T10:00:00Z\"}]}";
        expectGet("/export?vin=LVG123&messageType=REALTIME&validationStatus=VALID", exportData);
        mockMvc.perform(get("/api/mpt/rsms/v1/simulator/export")
                        .param("vin", "LVG123").param("messageType", "REALTIME").param("validationStatus", "VALID")
                        .param("protocolVersion", "2025").param("sourceIp", "10.0.0.1")
                        .param("startTime", "2026-01-01T10:00:00Z").param("endTime", "2026-01-01T12:00:00Z"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.records.length()").value(2))
                .andExpect(jsonPath("$.data.records[0].id").value("1"))
                .andExpect(jsonPath("$.data.records[1].id").value("7"));
        server.verify();

        // 非法 ISO 时间：返回 400 业务错（610001），不触发模拟器请求
        mockMvc.perform(get("/api/mpt/rsms/v1/simulator/export").param("startTime", "not-a-time"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("模拟器不可达/超时：各主要接口 HTTP 200 且 online=false，不抛 500、不写审计")
    void offlineEndpointsReturn200() throws Exception {
        RestTemplate down = mock(RestTemplate.class);
        when(down.exchange(any(URI.class), any(HttpMethod.class), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new ResourceAccessException("Connection refused / Read timed out"));
        MockMvc offlineMvc = buildMvc(new SimulatorGateway(properties, down), new AuditService(auditRepo));

        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.message").value("模拟器未运行或不可达"))
                .andExpect(jsonPath("$.data.config").doesNotExist())
                .andExpect(jsonPath("$.data.stats").doesNotExist())
                .andExpect(jsonPath("$.data.checkedAt").exists());
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.message").value("模拟器未运行或不可达"))
                .andExpect(jsonPath("$.data.config").doesNotExist());
        offlineMvc.perform(put("/api/mpt/rsms/v1/simulator/config").contentType("application/json")
                        .content("{\"policy\":\"SUCCESS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.message").value("模拟器未运行或不可达"))
                .andExpect(jsonPath("$.data.config").doesNotExist());
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.stats").doesNotExist());
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/frames").param("pageNum", "3").param("pageSize", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.records.length()").value(0))
                .andExpect(jsonPath("$.data.total").value(0))
                .andExpect(jsonPath("$.data.pageNum").value(3))
                .andExpect(jsonPath("$.data.pageSize").value(10));
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/frames/99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.frame").doesNotExist());
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/check-results"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.records.length()").value(0));
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/sessions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.records.length()").value(0));
        offlineMvc.perform(get("/api/mpt/rsms/v1/simulator/export"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(false))
                .andExpect(jsonPath("$.data.records.length()").value(0));
        assertTrue(auditRepo.logs.isEmpty());
    }

    @Test
    @DisplayName("PUT config：权限注解/@Log、前后脱敏快照审计、非法参数拒绝、不转发密文")
    void putConfigValidationAuditAndAnnotations() throws Exception {
        SecurityContextHolder.setUserName("ctx_operator");
        expectGet("/config", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":"
                + rawConfig("SUCCESS", 0, 0, 1000, "IGNORE") + "}");
        server.expect(MockRestRequestMatchers.requestTo(API + "/config"))
                .andExpect(MockRestRequestMatchers.method(HttpMethod.PUT))
                .andExpect(MockRestRequestMatchers.header("X-Simulator-Token", TOKEN))
                .andExpect(MockRestRequestMatchers.content().json("{\"policy\":\"ERROR\",\"delayMs\":250,"
                        + "\"rateLimitMaxPerWindow\":5,\"rateLimitWindowMs\":2000,"
                        + "\"invalidFrameAction\":\"DISCONNECT\"}", true))
                .andRespond(withSuccess("{\"code\":\"000000\",\"message\":\"成功\",\"data\":"
                        + rawConfig("ERROR", 250, 5, 2000, "DISCONNECT") + "}", MediaType.APPLICATION_JSON));

        MvcResult result = mockMvc.perform(put("/api/mpt/rsms/v1/simulator/config")
                        .contentType("application/json")
                        .content("{\"policy\":\"ERROR\",\"delayMs\":250,\"rateLimitMaxPerWindow\":5,"
                                + "\"rateLimitWindowMs\":2000,\"invalidFrameAction\":\"DISCONNECT\","
                                + "\"token\":\"SHOULD_NOT_FORWARD\",\"apiToken\":\"SECRET_TOKEN\","
                                + "\"password\":\"PWD_SECRET\",\"expectedPassword\":\"PWD_SECRET\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.online").value(true))
                .andExpect(jsonPath("$.data.config.policy").value("ERROR"))
                .andExpect(jsonPath("$.data.config.delayMs").value(250))
                .andExpect(jsonPath("$.data.config.rateLimitMaxPerWindow").value(5))
                .andExpect(jsonPath("$.data.config.rateLimitWindowMs").value(2000))
                .andExpect(jsonPath("$.data.config.invalidFrameAction").value("DISCONNECT"))
                .andExpect(jsonPath("$.data.config.expectedUniqueCodes").value("C***5,***"))
                .andExpect(jsonPath("$.data.config.expectedUsername").value("o***r"))
                .andExpect(jsonPath("$.data.config.apiToken").doesNotExist())
                .andExpect(jsonPath("$.data.config.password").doesNotExist())
                .andExpect(jsonPath("$.data.updatedBy").value("ctx_operator"))
                .andExpect(jsonPath("$.data.updatedAt").exists())
                .andReturn();
        String responseJson = result.getResponse().getContentAsString();
        assertFalse(responseJson.contains("SECRET_TOKEN"));
        assertFalse(responseJson.contains("PWD_SECRET"));
        assertFalse(responseJson.contains("CODE12345"));
        server.verify();

        assertEquals(1, auditRepo.logs.size());
        var log = auditRepo.logs.get(0);
        assertEquals("ctx_operator", log.getOperator());
        assertEquals("SIMULATOR_CONFIG_UPDATE", log.getAction());
        assertEquals("SIMULATOR", log.getObjectType());
        assertEquals("default", log.getObjectId());
        assertEquals("SUCCESS", log.getResult());
        assertTrue(log.getBeforeValue().contains("\"policy\":\"SUCCESS\""));
        assertTrue(log.getBeforeValue().contains("\"rateLimitWindowMs\":1000"));
        assertTrue(log.getAfterValue().contains("\"policy\":\"ERROR\""));
        assertTrue(log.getAfterValue().contains("\"delayMs\":250"));
        for (String auditText : List.of(log.getBeforeValue(), log.getAfterValue())) {
            assertFalse(auditText.contains("SECRET_TOKEN"));
            assertFalse(auditText.contains("PWD_SECRET"));
            assertFalse(auditText.contains("CODE12345"));
            assertFalse(auditText.contains("operator"));
            assertFalse(auditText.contains("expectedUniqueCodes"));
            assertFalse(auditText.contains("expectedUsername"));
            assertFalse(auditText.contains("apiToken"));
            assertFalse(auditText.contains("password"));
        }

        // 非法 policy / 负数 delay / 非法 invalidFrameAction 均返回 400 业务错且不触发模拟器请求
        mockMvc.perform(put("/api/mpt/rsms/v1/simulator/config").contentType("application/json")
                        .content("{\"policy\":\"BAD_POLICY\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        mockMvc.perform(put("/api/mpt/rsms/v1/simulator/config").contentType("application/json")
                        .content("{\"delayMs\":-1}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        mockMvc.perform(put("/api/mpt/rsms/v1/simulator/config").contentType("application/json")
                        .content("{\"rateLimitWindowMs\":0}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        mockMvc.perform(put("/api/mpt/rsms/v1/simulator/config").contentType("application/json")
                        .content("{\"invalidFrameAction\":\"DROP\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("610001"));
        assertEquals(1, auditRepo.logs.size(), "非法参数不写审计");

        assertControllerAnnotations();
    }

    private void assertControllerAnnotations() throws Exception {
        RequestMapping classMapping = MptRsmsSimulatorController.class.getAnnotation(RequestMapping.class);
        assertNotNull(classMapping);
        assertEquals("/api/mpt/rsms/v1/simulator", classMapping.value()[0]);

        Map<String, String> expectedPermissions = Map.of(
                "status", "iov:rsms:simulator:list",
                "config", "iov:rsms:simulator:query",
                "updateConfig", "iov:rsms:simulator:config",
                "stats", "iov:rsms:simulator:query",
                "frames", "iov:rsms:simulator:query",
                "frameDetail", "iov:rsms:simulator:query",
                "checkResults", "iov:rsms:simulator:query",
                "sessions", "iov:rsms:simulator:query",
                "export", "iov:rsms:simulator:query");
        Set<String> mappingMethods = Set.of("status", "config", "updateConfig", "stats", "frames",
                "frameDetail", "checkResults", "sessions", "export");
        int mapped = 0;
        for (Method method : MptRsmsSimulatorController.class.getDeclaredMethods()) {
            boolean hasMapping = method.isAnnotationPresent(GetMapping.class)
                    || method.isAnnotationPresent(PutMapping.class)
                    || method.isAnnotationPresent(PostMapping.class);
            if (!hasMapping) {
                continue;
            }
            mapped++;
            RequiresPermissions permission = method.getAnnotation(RequiresPermissions.class);
            assertNotNull(permission, method.getName() + " 缺少 @RequiresPermissions");
            assertEquals(expectedPermissions.get(method.getName()), permission.value()[0], method.getName());
        }
        assertEquals(9, mapped);
        assertEquals(mappingMethods, expectedPermissions.keySet());

        Method updateMethod = MptRsmsSimulatorController.class.getMethod("updateConfig", Map.class);
        Log log = updateMethod.getAnnotation(Log.class);
        assertNotNull(log, "PUT config 必须保留 @Log 审计注解");
        assertEquals("模拟器配置", log.title());
        assertEquals(BusinessType.UPDATE, log.businessType());
        assertTrue(Arrays.asList(log.excludeParamNames()).containsAll(
                List.of("token", "apiToken", "password", "expectedPassword")));
    }
}
