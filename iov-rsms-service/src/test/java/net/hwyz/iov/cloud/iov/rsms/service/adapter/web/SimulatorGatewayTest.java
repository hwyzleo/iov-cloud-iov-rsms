package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.SimulatorGateway;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSimulatorProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@DisplayName("模拟器代理网关：header/信封解包/离线/notFound/invalid/超时")
class SimulatorGatewayTest {

    private RsmsSimulatorProperties properties(String baseUrl, String token) {
        RsmsSimulatorProperties p = new RsmsSimulatorProperties();
        p.setBaseUrl(baseUrl);
        p.setApiToken(token);
        p.setConnectTimeoutMs(300);
        p.setReadTimeoutMs(300);
        return p;
    }

    @Test
    @DisplayName("在线 GET：附加 X-Simulator-Token、拼接基础路径与 query、仅取 data；支持直接对象")
    void onlineGetAndEnvelope() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        RsmsSimulatorProperties props = properties("http://sim.local:18089/", "sim-secret-token");
        SimulatorGateway gateway = new SimulatorGateway(props, restTemplate);

        Map<String, String> query = new LinkedHashMap<>();
        query.put("vin", "LVG123");
        query.put("pageNum", "1");
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/frames?vin=LVG123&pageNum=1"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Simulator-Token", "sim-secret-token"))
                .andRespond(withSuccess("{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"records\":[{\"id\":1}]}}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/config"))
                .andExpect(header("X-Simulator-Token", "sim-secret-token"))
                .andRespond(withSuccess("{\"policy\":\"SUCCESS\",\"delayMs\":0}", MediaType.APPLICATION_JSON));

        SimulatorGateway.Result result = gateway.get("/frames", query);
        assertTrue(result.isOnline());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.getData();
        assertTrue(data.containsKey("records"));

        SimulatorGateway.Result direct = gateway.get("/config");
        assertTrue(direct.isOnline());
        @SuppressWarnings("unchecked")
        Map<String, Object> config = (Map<String, Object>) direct.getData();
        assertEquals("SUCCESS", config.get("policy"));
        server.verify();
    }

    @Test
    @DisplayName("在线 PUT：即使 token 为空也带 X-Simulator-Token 空 header，请求体透传")
    void onlinePutWithEmptyToken() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        RsmsSimulatorProperties props = properties("http://sim.local:18089", "");
        SimulatorGateway gateway = new SimulatorGateway(props, restTemplate);

        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/config"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(request -> {
                    assertTrue(request.getHeaders().containsKey("X-Simulator-Token"));
                    assertEquals("", request.getHeaders().getFirst("X-Simulator-Token"));
                })
                .andExpect(content().json("{\"policy\":\"ERROR\",\"delayMs\":100}"))
                .andRespond(withSuccess("{\"code\":\"000000\",\"message\":\"成功\",\"data\":{\"policy\":\"ERROR\"}}",
                        MediaType.APPLICATION_JSON));

        SimulatorGateway.Result result = gateway.put("/config", Map.of("policy", "ERROR", "delayMs", 100));
        assertTrue(result.isOnline());
        @SuppressWarnings("unchecked")
        Map<String, Object> data = (Map<String, Object>) result.getData();
        assertEquals("ERROR", data.get("policy"));
        server.verify();
    }

    @Test
    @DisplayName("4xx：404->notFound、400->invalid；5xx/非 JSON/缺 data/空响应->offline")
    void errorStatusMapping() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        SimulatorGateway gateway = new SimulatorGateway(properties("http://sim.local:18089", "t"), restTemplate);

        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/frames/404"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"610002\",\"message\":\"报文不存在: 404\",\"data\":null}"));
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/frames"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"610001\",\"message\":\"时间格式非法\",\"data\":null}"));
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/stats"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("boom"));
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/sessions"))
                .andRespond(withSuccess("<html>not-json</html>", MediaType.TEXT_HTML));
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/config"))
                .andRespond(withSuccess("{\"code\":\"000000\",\"message\":\"成功\"}", MediaType.APPLICATION_JSON));

        SimulatorGateway.Result notFound = gateway.get("/frames/404");
        assertTrue(notFound.isNotFound());
        assertFalse(notFound.isOnline());
        assertEquals("报文不存在: 404", notFound.getMessage());

        SimulatorGateway.Result invalid = gateway.get("/frames");
        assertTrue(invalid.isInvalid());
        assertFalse(invalid.isOnline());
        assertEquals("时间格式非法", invalid.getMessage());

        assertTrue(gateway.get("/stats").isOffline());
        assertTrue(gateway.get("/sessions").isOffline());
        assertTrue(gateway.get("/config").isOffline());
        server.verify();
    }

    @Test
    @DisplayName("连接拒绝/超时异常统一转换为 offline，不抛出异常")
    void networkExceptionsBecomeOffline() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        when(restTemplate.exchange(any(URI.class), eq(HttpMethod.GET), any(HttpEntity.class), eq(String.class)))
                .thenThrow(new ResourceAccessException("Connection refused"))
                .thenThrow(new ResourceAccessException("Read timed out"));
        SimulatorGateway gateway = new SimulatorGateway(properties("http://127.0.0.1:1", "token"), restTemplate);

        SimulatorGateway.Result refused = gateway.get("/status");
        assertTrue(refused.isOffline());
        assertEquals(SimulatorGateway.OFFLINE_MESSAGE, refused.getMessage());

        SimulatorGateway.Result timeout = gateway.get("/stats");
        assertTrue(timeout.isOffline());
        assertEquals(SimulatorGateway.OFFLINE_MESSAGE, timeout.getMessage());
    }

    @Test
    @DisplayName("响应信封业务失败码 610002->notFound，其他失败码->invalid")
    void envelopeFailureCode() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        SimulatorGateway gateway = new SimulatorGateway(properties("http://sim.local:18089", "t"), restTemplate);
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/frames/1"))
                .andRespond(withSuccess("{\"code\":\"610002\",\"message\":\"不存在\",\"data\":null}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://sim.local:18089/api/rsms-sim/v1/export"))
                .andRespond(withSuccess("{\"code\":\"610001\",\"message\":\"参数非法\",\"data\":null}",
                        MediaType.APPLICATION_JSON));

        SimulatorGateway.Result notFound = gateway.get("/frames/1");
        assertTrue(notFound.isNotFound());
        assertEquals("不存在", notFound.getMessage());
        SimulatorGateway.Result invalid = gateway.get("/export");
        assertTrue(invalid.isInvalid());
        assertEquals("参数非法", invalid.getMessage());
        server.verify();
    }

    @Test
    @DisplayName("配置属性默认值符合契约")
    void propertyDefaults() {
        RsmsSimulatorProperties p = new RsmsSimulatorProperties();
        assertEquals("http://iov-rsms-simulator:18089", p.getBaseUrl());
        assertEquals("", p.getApiToken());
        assertEquals(2000, p.getConnectTimeoutMs());
        assertEquals(3000, p.getReadTimeoutMs());
        assertFalse(p.toString().contains("apiToken"));
    }
}
