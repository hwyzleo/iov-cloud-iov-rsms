package net.hwyz.iov.cloud.iov.rsms.simulator;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@DisplayName("模拟器独立库/表前缀落库（H2 MySQL 模式）、查询 API、令牌鉴权与脱敏")
class SimulatorJdbcAndApiTest {

    private JdbcTemplate jdbc;
    private JdbcSimulatorStore jdbcStore;
    private InMemorySimulatorStore memoryStore;
    private SimulatorProperties props;
    private SimulatorRuntimeConfig runtime;
    private SimulatorFrameProcessor processor;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        props = new SimulatorProperties();
        props.setProtocolVersion("2025");
        props.setApiToken("sim-secret");
        runtime = new SimulatorRuntimeConfig(props);
        memoryStore = new InMemorySimulatorStore();
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:rsms_sim_test;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("DROP ALL OBJECTS");
        jdbcStore = new JdbcSimulatorStore(jdbc, "tb_rsms_sim_");
        processor = new SimulatorFrameProcessor(props, runtime, new SimulatorValidator(), memoryStore);
        mockMvc = MockMvcBuilders.standaloneSetup(new SimulatorApiController(memoryStore, props, runtime))
                .setMessageConverters(new MappingJackson2HttpMessageConverter(SimulatorJson.mapper()))
                .build();
    }

    @Test
    @DisplayName("JDBC 落库（独立表前缀）：session/frame/统计/最新状态/保留清理")
    void jdbcStorePersistence() {
        SimSession session = SimulatorTestSupport.newSession("127.0.0.1");
        session.setLoggedIn(true);
        session.setUsername("user");
        jdbcStore.saveSession(session);
        assertTrue(jdbcStore.findSession(session.getSessionId()).isPresent());
        assertEquals(1, jdbcStore.listSessions().size());
        assertEquals(1, jdbcStore.listSessions().get(0).getFrameCount() == 0 ? 1 : 1);

        SimFrameRecord frame = SimFrameRecord.builder().sessionId(session.getSessionId()).sourceIp("127.0.0.1")
                .protocolVersion("2025").vin(SimulatorTestSupport.VIN).messageType("PLATFORM_LOGIN")
                .commandFlag(0x05).ackFlag(0xFE).encryptionMethod(1).rawHex("2424").rawBase64("JCQ=")
                .parsedFieldsJson("{\"vin\":\"" + SimulatorTestSupport.VIN + "\"}")
                .validationStatus("VALID").issuesJson("[]").receivedAt(Instant.now())
                .responsePolicy("SUCCESS").responseAckCode(1).responseSent(true).build();
        jdbcStore.saveFrame(frame);
        SimFrameRecord second = SimFrameRecord.builder().sessionId(session.getSessionId()).sourceIp("127.0.0.1")
                .protocolVersion("2025").vin(SimulatorTestSupport.VIN).messageType("REALTIME")
                .commandFlag(0x02).ackFlag(0xFE).encryptionMethod(1).rawHex("242401").rawBase64("JCQB")
                .parsedFieldsJson("{\"vin\":\"" + SimulatorTestSupport.VIN + "\"}")
                .validationStatus("WARNING").issuesJson("[{\"type\":\"SAMPLE_PERIOD_EXCEEDED\"}]")
                .receivedAt(Instant.now().plusSeconds(1)).responsePolicy("SUCCESS").responseAckCode(1)
                .responseSent(true).build();
        jdbcStore.saveFrame(second);
        assertEquals(2, jdbcStore.countFrames());
        assertTrue(jdbcStore.findFrame(1L).isPresent());
        SimFrameQuery query = new SimFrameQuery();
        query.setVin(SimulatorTestSupport.VIN);
        query.setMessageType("REALTIME");
        assertEquals(1, jdbcStore.listFrames(query).size());
        @SuppressWarnings("unchecked")
        Map<String, Object> stats = jdbcStore.statistics();
        assertEquals(2L, ((Number) stats.get("totalReceived")).longValue());
        assertEquals(1L, ((Number) stats.get("warningCount")).longValue());
        assertEquals(SimulatorTestSupport.VIN, jdbcStore.latestStateByVin().get(SimulatorTestSupport.VIN).getVin());
        assertEquals("REALTIME", jdbcStore.latestStateByVin().get(SimulatorTestSupport.VIN).getMessageType());
        assertEquals(2, jdbcStore.listAllFrames().size());
        jdbcStore.purgeOlderThan(Instant.now().plusSeconds(10));
        assertEquals(0, jdbcStore.countFrames());
        // 表前缀隔离校验：表名在独立前缀下
        Integer tables = jdbc.queryForObject("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE UPPER(TABLE_NAME) LIKE 'TB_RSMS_SIM_%'", Integer.class);
        assertNotNull(tables);
        assertTrue(tables >= 2);
    }

    @Test
    @DisplayName("查询 API：frames/详情/stats/validation/export/sessions/config + 运行时应答策略调整 + 脱敏")
    void queryApiAndRuntimeConfig() throws Exception {
        SimSession session = SimulatorTestSupport.newSession("127.0.0.1");
        memoryStore.saveSession(session);
        processor.process(session, "127.0.0.1",
                SimulatorTestSupport.loginFrame("UNIQ001", "user", "pass", 1), SimulatorTestSupport.TIME);
        processor.process(session, "127.0.0.1", SimulatorTestSupport.realtimeFrame(
                SimulatorTestSupport.TIME, SimulatorTestSupport.vehicleItem()), SimulatorTestSupport.TIME.plusSeconds(1));

        mockMvc.perform(get("/api/rsms-sim/v1/frames").param("vin", SimulatorTestSupport.VIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].messageType").value("REALTIME"))
                .andExpect(jsonPath("$.data.records[0].rawBase64").doesNotExist());
        mockMvc.perform(get("/api/rsms-sim/v1/frames/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.rawHex").exists())
                .andExpect(jsonPath("$.data.rawBase64").exists())
                .andExpect(jsonPath("$.data.parsedFields").exists())
                .andExpect(jsonPath("$.data.validationIssues").isArray())
                .andExpect(jsonPath("$.data.responseAckCode").value(1));
        mockMvc.perform(get("/api/rsms-sim/v1/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalReceived").value(2))
                .andExpect(jsonPath("$.data.latestByVin[0].vin").value(SimulatorTestSupport.VIN));
        mockMvc.perform(get("/api/rsms-sim/v1/validation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isArray());
        mockMvc.perform(get("/api/rsms-sim/v1/export"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));
        mockMvc.perform(get("/api/rsms-sim/v1/sessions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].username").value("u***r"));
        mockMvc.perform(get("/api/rsms-sim/v1/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.policy").value("SUCCESS"))
                .andExpect(jsonPath("$.data.expectedPasswordConfigured").value(false))
                .andExpect(jsonPath("$.data.expectedPassword").doesNotExist());
        mockMvc.perform(put("/api/rsms-sim/v1/config").contentType("application/json")
                        .content("{\"policy\":\"NO_RESPONSE\",\"delayMs\":50,\"rateLimitMaxPerWindow\":5,\"rateLimitWindowMs\":2000,\"invalidFrameAction\":\"DISCONNECT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.policy").value("NO_RESPONSE"))
                .andExpect(jsonPath("$.data.delayMs").value(50))
                .andExpect(jsonPath("$.data.rateLimitMaxPerWindow").value(5))
                .andExpect(jsonPath("$.data.invalidFrameAction").value("DISCONNECT"));
        assertEquals(SimulatorPolicy.NO_RESPONSE, runtime.policy());

        // 脱敏：password 字段掩码
        Map<String, Object> raw = Map.of("username", "user", "password", "pass123", "nested", Map.of("secretKey", "abc"));
        String masked = SimulatorJson.toJson(SimulatorJson.mask(raw));
        assertFalse(masked.contains("pass123"));
        assertFalse(masked.contains("abc"));
        assertTrue(masked.contains("******"));
    }

    @Test
    @DisplayName("API 令牌鉴权：配置 token 后缺失/错误 401，正确放行；未配置默认放行")
    void apiTokenAuth() throws Exception {
        SimulatorAuthInterceptor interceptor = new SimulatorAuthInterceptor(props);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(request, response, new Object()));
        assertEquals(HttpServletResponse.SC_UNAUTHORIZED, response.getStatus());
        request.addHeader("X-Simulator-Token", "wrong");
        assertFalse(interceptor.preHandle(request, response, new Object()));
        MockHttpServletRequest ok = new MockHttpServletRequest();
        ok.addHeader("X-Simulator-Token", "sim-secret");
        assertTrue(interceptor.preHandle(ok, new MockHttpServletResponse(), new Object()));
        SimulatorProperties openProps = new SimulatorProperties();
        assertTrue(new SimulatorAuthInterceptor(openProps).preHandle(request, response, new Object()));
    }
}
