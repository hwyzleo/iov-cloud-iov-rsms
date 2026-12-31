package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.MptRsmsSimulatorController;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.SimulatorGateway;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSimulatorProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.match.MockRestRequestMatchers;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;


import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("模拟器代理 API：frames/detail/check-results/export 的 Long 型 frame id 统一字符串化（19 位不丢精度）")
class SimulatorProxyLongIdTest {

    private static final String TOKEN = "test-sim-token";
    private static final String BASE = "http://sim.local:18089";
    private static final String API = BASE + "/api/rsms-sim/v1";
    private static final long SNOWFLAKE = 2138628737221005313L;
    private static final long SNOWFLAKE_2 = 2138628737221005314L;

    private RsmsSimulatorProperties properties;
    private RestTemplate restTemplate;
    private MockRestServiceServer server;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        properties = new RsmsSimulatorProperties();
        properties.setBaseUrl(BASE);
        properties.setApiToken(TOKEN);
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
        InMemoryRsmsRepositories.Audit auditRepo = new InMemoryRsmsRepositories.Audit();
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new MptRsmsSimulatorController(new SimulatorGateway(properties, restTemplate),
                                new AuditService(auditRepo)))
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();
    }

    private void expectGet(String pathAndQuery, String body) {
        server.expect(MockRestRequestMatchers.requestTo(API + pathAndQuery))
                .andExpect(MockRestRequestMatchers.method(HttpMethod.GET))
                .andExpect(MockRestRequestMatchers.header("X-Simulator-Token", TOKEN))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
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

    @Test
    @DisplayName("frames 列表/详情与 check-results：frame.id 由模拟器 Long 规范化为 string，total/pageNum/pageSize/responseAckCode 保持 number")
    void framesDetailAndCheckResultsIdsAreStrings() throws Exception {
        expectGet("/frames?pageNum=1&pageSize=20",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"records\":["
                        + "{\"id\":" + SNOWFLAKE + ",\"sessionId\":\"S1\",\"sourceIp\":\"10.0.0.1\","
                        + "\"protocolVersion\":\"2025\",\"vin\":\"LVG12345678901234\",\"messageType\":\"REALTIME\","
                        + "\"commandFlag\":2,\"ackFlag\":254,\"encryptionMethod\":1,\"validationStatus\":\"VALID\","
                        + "\"receivedAt\":\"2026-01-01T10:00:00Z\",\"responsePolicy\":\"SUCCESS\","
                        + "\"responseAckCode\":1,\"responseSent\":true}"
                        + "],\"total\":1,\"pageNum\":1,\"pageSize\":20}}");
        MvcResult framesResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/frames"))
                .andExpect(status().isOk()).andReturn();
        JsonNode framesData = json(framesResult).get("data");
        assertTrue(framesData.get("online").asBoolean());
        assertNumber(framesData, "total", 1);
        assertNumber(framesData, "pageNum", 1);
        assertNumber(framesData, "pageSize", 20);
        JsonNode record = framesData.get("records").get(0);
        assertStringId(record, "id", String.valueOf(SNOWFLAKE));
        assertEquals("S1", record.get("sessionId").asText());
        assertEquals("LVG12345678901234", record.get("vin").asText());
        assertNumber(record, "commandFlag", 2);
        assertNumber(record, "ackFlag", 254);
        assertNumber(record, "responseAckCode", 1);
        assertTrue(record.get("responseSent").isBoolean());
        server.verify();
        server.reset();

        // 使用字符串 19 位 ID 调 GET /frames/{id}，路径转发保持精确值，frame.id 输出字符串
        expectGet("/frames/" + SNOWFLAKE,
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"id\":" + SNOWFLAKE + ","
                        + "\"sessionId\":\"S1\",\"sourceIp\":\"10.0.0.1\",\"protocolVersion\":\"2025\","
                        + "\"vin\":\"LVG12345678901234\",\"messageType\":\"REALTIME\",\"commandFlag\":2,"
                        + "\"ackFlag\":254,\"encryptionMethod\":1,\"validationStatus\":\"VALID\","
                        + "\"receivedAt\":\"2026-01-01T10:00:00Z\",\"responsePolicy\":\"SUCCESS\","
                        + "\"responseAckCode\":0,\"responseSent\":true,\"rawHex\":\"2424\","
                        + "\"parsedFields\":{\"speed\":20.5,\"id\":99},\"validationIssues\":[]}}");
        MvcResult detailResult = mockMvc.perform(
                        get("/api/mpt/rsms/v1/simulator/frames/" + SNOWFLAKE))
                .andExpect(status().isOk()).andReturn();
        JsonNode frame = json(detailResult).get("data").get("frame");
        assertStringId(frame, "id", String.valueOf(SNOWFLAKE));
        assertEquals("S1", frame.get("sessionId").asText());
        assertNumber(frame, "responseAckCode", 0);
        assertNumber(frame.get("parsedFields"), "speed", 20.5);
        assertNumber(frame.get("parsedFields"), "id", 99);
        server.verify();
        server.reset();

        expectGet("/validation",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":["
                        + "{\"id\":" + SNOWFLAKE_2 + ",\"vin\":\"LVG12345678901234\","
                        + "\"protocolVersion\":\"2025\",\"messageType\":\"REALTIME\","
                        + "\"validationStatus\":\"VALID\",\"issues\":[],\"receivedAt\":\"2026-01-01T10:00:00Z\"}]}");
        MvcResult checkResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/check-results"))
                .andExpect(status().isOk()).andReturn();
        JsonNode checkRecord = json(checkResult).get("data").get("records").get(0);
        assertStringId(checkRecord, "id", String.valueOf(SNOWFLAKE_2));
        assertEquals("VALID", checkRecord.get("validationStatus").asText());
        server.verify();
    }

    @Test
    @DisplayName("export：records[].id 字符串化且过滤仍生效，普通数值字段保持 number")
    void exportIdsAreStrings() throws Exception {
        expectGet("/export",
                "{\"code\":\"000000\",\"message\":\"成功\",\"data\":["
                        + "{\"id\":" + SNOWFLAKE + ",\"vin\":\"LVG12345678901234\",\"messageType\":\"REALTIME\","
                        + "\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T10:00:00Z\","
                        + "\"responseAckCode\":1,\"responseSent\":true,\"rawHex\":\"2424\"},"
                        + "{\"id\":" + SNOWFLAKE_2 + ",\"vin\":\"LVG12345678901234\",\"messageType\":\"REALTIME\","
                        + "\"protocolVersion\":\"2025\",\"sourceIp\":\"10.0.0.1\",\"receivedAt\":\"2026-01-01T11:00:00Z\","
                        + "\"responseAckCode\":0,\"responseSent\":true,\"rawHex\":\"2425\"}]}");
        MvcResult exportResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/export")
                        .param("protocolVersion", "2025").param("sourceIp", "10.0.0.1"))
                .andExpect(status().isOk()).andReturn();
        JsonNode data = json(exportResult).get("data");
        assertTrue(data.get("online").asBoolean());
        JsonNode records = data.get("records");
        assertEquals(2, records.size());
        assertStringId(records.get(0), "id", String.valueOf(SNOWFLAKE));
        assertStringId(records.get(1), "id", String.valueOf(SNOWFLAKE_2));
        assertNumber(records.get(0), "responseAckCode", 1);
        assertNumber(records.get(1), "responseAckCode", 0);
        assertEquals("LVG12345678901234", records.get(0).get("vin").asText());
        server.verify();
    }

    @Test
    @DisplayName("config/stats：普通数值字段（port/delayMs/rateLimit*/retentionDays/totalFrames）保持 number")
    void configAndStatsNumbersRemainNumbers() throws Exception {
        expectGet("/config", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{"
                + "\"policy\":\"SUCCESS\",\"delayMs\":250,\"rateLimitMaxPerWindow\":5,"
                + "\"rateLimitWindowMs\":2000,\"invalidFrameAction\":\"IGNORE\",\"host\":\"127.0.0.1\","
                + "\"port\":13296,\"protocolVersion\":\"2025\",\"expectedPasswordConfigured\":false,"
                + "\"persistenceEnabled\":true,\"tablePrefix\":\"tb_rsms_sim_\",\"retentionDays\":30}}");
        MvcResult configResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/config"))
                .andExpect(status().isOk()).andReturn();
        JsonNode config = json(configResult).get("data").get("config");
        assertNumber(config, "delayMs", 250);
        assertNumber(config, "rateLimitMaxPerWindow", 5);
        assertNumber(config, "rateLimitWindowMs", 2000);
        assertNumber(config, "port", 13296);
        assertNumber(config, "retentionDays", 30);
        server.verify();
        server.reset();

        expectGet("/stats", "{\"code\":\"000000\",\"message\":\"成功\",\"data\":{"
                + "\"totalFrames\":9,\"totalReceived\":5,\"warningCount\":1}}");
        MvcResult statsResult = mockMvc.perform(get("/api/mpt/rsms/v1/simulator/stats"))
                .andExpect(status().isOk()).andReturn();
        JsonNode stats = json(statsResult).get("data").get("stats");
        assertNumber(stats, "totalFrames", 9);
        assertNumber(stats, "totalReceived", 5);
        assertNumber(stats, "warningCount", 1);
        server.verify();
    }
}
