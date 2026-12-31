package net.hwyz.iov.cloud.iov.rsms.simulator;

import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("模拟服务端平台：协议应答/错误注入/字段校验/落库统计")
class SimulatorFrameProcessorTest {

    private SimulatorProperties props;
    private SimulatorRuntimeConfig runtime;
    private InMemorySimulatorStore store;
    private SimulatorFrameProcessor processor;
    private SimSession session;

    @BeforeEach
    void setUp() {
        props = new SimulatorProperties();
        props.setProtocolVersion("2025");
        props.setExpectedUsername("user");
        props.setExpectedPassword("pass");
        runtime = new SimulatorRuntimeConfig(props);
        store = new InMemorySimulatorStore();
        processor = new SimulatorFrameProcessor(props, runtime, new SimulatorValidator(), store);
        session = SimulatorTestSupport.newSession("127.0.0.1");
        store.saveSession(session);
    }

    private GbPacket parseAck(FrameProcessResult result) {
        assertEquals(1, result.getResponses().size());
        GbPacket ack = new Gb32960Parser().parse(result.getResponses().get(0));
        assertTrue(ack.isChecksumValid());
        assertTrue(ack.isParseSuccess());
        return ack;
    }

    @Test
    @DisplayName("平台登入 0x05 成功/失败/未登入转发拒绝/心跳/登出 0x06；应答帧 0x01/0x02 及时间保留")
    void loginSessionLifecycle() {
        // 未登入直接实时 -> 0x02 错误
        FrameProcessResult pre = processor.process(session, "127.0.0.1", SimulatorTestSupport.realtimeFrame(
                SimulatorTestSupport.TIME, SimulatorTestSupport.vehicleItem()), SimulatorTestSupport.TIME);
        assertEquals(0x02, parseAck(pre).getAckFlag());
        assertTrue(pre.getRecord().getIssuesJson().contains("NOT_LOGGED_IN"));

        FrameProcessResult login = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.loginFrame("UNIQ001", "user", "pass", 1), SimulatorTestSupport.TIME);
        GbPacket loginAck = parseAck(login);
        assertEquals(0x05, loginAck.getCommandFlag());
        assertEquals(0x01, loginAck.getAckFlag());
        assertEquals(SimulatorTestSupport.TIME, loginAck.getSamplingTime());
        assertTrue(session.getLoggedIn());
        assertEquals("LOGGED_IN", session.getStatus());
        assertEquals("UNIQ001", login.getRecord().getVin());
        assertEquals("VALID", login.getRecord().getValidationStatus());

        FrameProcessResult wrong = processor.process(SimulatorTestSupport.newSession("wrong"), "127.0.0.1",
                SimulatorTestSupport.loginFrame("UNIQ001", "user", "bad", 1), SimulatorTestSupport.TIME);
        assertEquals(0x02, parseAck(wrong).getAckFlag());
        assertEquals("INVALID", wrong.getRecord().getValidationStatus());
        assertTrue(wrong.getRecord().getIssuesJson().contains("PASSWORD_MISMATCH"));

        FrameProcessResult rt = processor.process(session, "127.0.0.1", SimulatorTestSupport.realtimeFrame(
                SimulatorTestSupport.TIME, SimulatorTestSupport.vehicleItem()), SimulatorTestSupport.TIME);
        GbPacket rtAck = parseAck(rt);
        assertEquals(0x02, rtAck.getCommandFlag());
        assertEquals(0x01, rtAck.getAckFlag());
        assertEquals(SimulatorTestSupport.TIME, rtAck.getSamplingTime());

        FrameProcessResult hb = processor.process(session, "127.0.0.1", SimulatorTestSupport.heartbeatFrame(),
                SimulatorTestSupport.TIME.plusSeconds(1));
        assertEquals(0x01, parseAck(hb).getAckFlag());

        FrameProcessResult logout = processor.process(session, "127.0.0.1", SimulatorTestSupport.logoutFrame(),
                SimulatorTestSupport.TIME.plusSeconds(2));
        GbPacket logoutAck = parseAck(logout);
        assertEquals(0x06, logoutAck.getCommandFlag());
        assertEquals(0x01, logoutAck.getAckFlag());
        assertFalse(session.getLoggedIn());
        assertEquals("LOGGED_OUT", session.getStatus());
        assertNotNull(session.getLogoutAt());
    }

    @Test
    @DisplayName("应答策略/错误注入：ERROR/VIN_DUPLICATE/NO_RESPONSE/INVALID_ACK/DELAY/REJECT/DISCONNECT/限流")
    void responsePolicies() {
        FrameProcessResult login = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.loginFrame("UNIQ001", "user", "pass", 1), SimulatorTestSupport.TIME);
        assertEquals(0x01, parseAck(login).getAckFlag());
        byte[] rt = SimulatorTestSupport.realtimeFrame(SimulatorTestSupport.TIME, SimulatorTestSupport.vehicleItem());

        runtime.setPolicyForTest(SimulatorPolicy.ERROR);
        assertEquals(0x02, parseAck(processor.process(session, "127.0.0.1", rt, TIME())).getAckFlag());
        runtime.setPolicyForTest(SimulatorPolicy.REJECT);
        assertEquals(0x02, parseAck(processor.process(session, "127.0.0.1", rt, TIME())).getAckFlag());
        runtime.setPolicyForTest(SimulatorPolicy.VIN_DUPLICATE);
        assertEquals(0x03, parseAck(processor.process(session, "127.0.0.1", rt, TIME())).getAckFlag());
        runtime.setPolicyForTest(SimulatorPolicy.NO_RESPONSE);
        FrameProcessResult noResp = processor.process(session, "127.0.0.1", rt, TIME());
        assertTrue(noResp.getResponses().isEmpty());
        assertFalse(noResp.getRecord().getResponseSent());
        runtime.setPolicyForTest(SimulatorPolicy.INVALID_ACK);
        FrameProcessResult invalidAck = processor.process(session, "127.0.0.1", rt, TIME());
        assertEquals(1, invalidAck.getResponses().size());
        assertFalse(GbFrameUtils.bccValid(invalidAck.getResponses().get(0)), "无效应答应为 BCC 损坏帧");
        runtime.setPolicyForTest(SimulatorPolicy.DELAY);
        runtime.update(SimulatorPolicy.DELAY, 120, null, null, null);
        FrameProcessResult delayed = processor.process(session, "127.0.0.1", rt, TIME());
        assertEquals(1, delayed.getResponses().size());
        assertEquals(120, delayed.getDelayMs());
        runtime.setPolicyForTest(SimulatorPolicy.DISCONNECT);
        FrameProcessResult disc = processor.process(session, "127.0.0.1", rt, TIME());
        assertTrue(disc.isCloseConnection());
        assertTrue(disc.getResponses().isEmpty());
        runtime.setPolicyForTest(SimulatorPolicy.IGNORE);
        assertTrue(processor.process(session, "127.0.0.1", rt, TIME()).getResponses().isEmpty());

        // 限流：窗口内仅允许 1 帧
        runtime.setPolicyForTest(SimulatorPolicy.SUCCESS);
        runtime.update(SimulatorPolicy.SUCCESS, 0, 1, 60000L, null);
        FrameProcessResult firstAllowed = processor.process(session, "127.0.0.1", rt, TIME());
        assertEquals(1, firstAllowed.getResponses().size());
        FrameProcessResult limited = processor.process(session, "127.0.0.1", rt, TIME());
        assertTrue(limited.getResponses().isEmpty());
        assertEquals("RATE_LIMIT", limited.getRecord().getResponsePolicy());
    }

    @Test
    @DisplayName("非法帧（BCC/长度/版本/加密标记）按配置 IGNORE/DISCONNECT 并留痕")
    void invalidFrames() {
        processor.process(session, "127.0.0.1", SimulatorTestSupport.loginFrame("UNIQ001", "user", "pass", 1),
                SimulatorTestSupport.TIME);
        byte[] badBcc = SimulatorTestSupport.realtimeFrame(SimulatorTestSupport.TIME,
                SimulatorTestSupport.vehicleItem());
        badBcc[badBcc.length - 1] ^= 0xFF;
        FrameProcessResult ignored = processor.process(session, "127.0.0.1", badBcc, TIME());
        assertTrue(ignored.getResponses().isEmpty());
        assertEquals("INVALID", ignored.getRecord().getValidationStatus());
        assertTrue(ignored.getRecord().getIssuesJson().contains("INVALID_BCC"));

        runtime.update(SimulatorPolicy.SUCCESS, 0, null, null, "DISCONNECT");
        FrameProcessResult disconnected = processor.process(session, "127.0.0.1", badBcc, TIME());
        assertTrue(disconnected.isCloseConnection());
        assertEquals("INVALID", disconnected.getRecord().getValidationStatus());

        // 2016 帧 vs 配置 2025 -> 版本不匹配
        byte[] frame2016 = net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder.encode(
                net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2016, 0x07, 0xFE,
                "UNIQ001", 0x01, new byte[0]);
        FrameProcessResult versionMismatch = processor.process(SimulatorTestSupport.newSession("v"), "127.0.0.1",
                frame2016, TIME());
        assertTrue(versionMismatch.getRecord().getIssuesJson().contains("PROTOCOL_VERSION_MISMATCH"));
    }

    @Test
    @DisplayName("字段校验：特殊值 0xFE/0xFF、采样周期、3/4 级报警完整性、下高压电池数据缺失（不猜测车况）与统计/最新状态")
    void fieldValidationAndStats() {
        processor.process(session, "127.0.0.1", SimulatorTestSupport.loginFrame("UNIQ001", "user", "pass", 1),
                SimulatorTestSupport.TIME);
        // 特殊值 0xFE 速度（WORD 0xFFFE） -> ABNORMAL_VALUE WARN
        ByteArrayOutputStreamHolder body = new ByteArrayOutputStreamHolder();
        byte[] specialVehicle = body.vehicleWithSpeed(0xFF, 0xFE);
        FrameProcessResult special = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.realtimeFrame(SimulatorTestSupport.TIME, specialVehicle), TIME());
        assertTrue(special.getRecord().getIssuesJson().contains("ABNORMAL_VALUE"));
        assertEquals("WARNING", special.getRecord().getValidationStatus());

        // 采样周期超 30s
        FrameProcessResult late = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.realtimeFrame(SimulatorTestSupport.TIME.plusSeconds(35),
                        SimulatorTestSupport.vehicleItem()), TIME().plusSeconds(35));
        assertTrue(late.getRecord().getIssuesJson().contains("SAMPLE_PERIOD_EXCEEDED"));

        // 3/4 级报警缺少位置/电池数据 -> ALARM_DATA_INCOMPLETE
        Instant t2 = SimulatorTestSupport.TIME.plusSeconds(60);
        FrameProcessResult alarmIncomplete = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.realtimeFrame(t2, SimulatorTestSupport.vehicleItem(),
                        SimulatorTestSupport.alarmItem(3, 0x2L)), t2);
        assertTrue(alarmIncomplete.getRecord().getIssuesJson().contains("ALARM_DATA_INCOMPLETE"));
        assertTrue(alarmIncomplete.getRecord().getIssuesJson().contains("LOW_VOLTAGE_BATTERY_DATA_MISSING"));

        // 3/4 级报警带电池数据 -> 无电池缺失（仍可能缺位置 -> 记录）
        Instant t3 = t2.plusSeconds(1);
        FrameProcessResult alarmWithBattery = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.realtimeFrame(t3, SimulatorTestSupport.vehicleItem(),
                        SimulatorTestSupport.batteryVoltageItem(),
                        SimulatorTestSupport.alarmItem(3, 0x2L)), t3);
        assertFalse(alarmWithBattery.getRecord().getIssuesJson().contains("LOW_VOLTAGE_BATTERY_DATA_MISSING"));

        // expectBatteryMonitoring 配置开启，普通帧缺电池 -> LOW_VOLTAGE_BATTERY_DATA_MISSING
        props.setExpectBatteryMonitoring(true);
        FrameProcessResult monitor = processor.process(session, "127.0.0.1",
                SimulatorTestSupport.realtimeFrame(t3.plusSeconds(1), SimulatorTestSupport.vehicleItem()),
                t3.plusSeconds(1));
        assertTrue(monitor.getRecord().getIssuesJson().contains("LOW_VOLTAGE_BATTERY_DATA_MISSING"));
        props.setExpectBatteryMonitoring(false);

        // 统计与每 VIN 最新状态
        java.util.Map<String, Object> stats = store.statistics();
        assertEquals((long) store.countFrames(), ((Number) stats.get("totalReceived")).longValue());
        assertTrue(stats.containsKey("byType"));
        assertTrue(stats.containsKey("byVersion"));
        assertTrue(stats.containsKey("emptyRate"));
        @SuppressWarnings("unchecked")
        List<java.util.Map<String, Object>> latest = (List<java.util.Map<String, Object>>) stats.get("latestByVin");
        assertFalse(latest.isEmpty());
        assertTrue(latest.stream().anyMatch(m -> SimulatorTestSupport.VIN.equals(m.get("vin"))));
        assertNotNull(store.latestStateByVin().get(SimulatorTestSupport.VIN));
    }

    private Instant TIME() {
        return SimulatorTestSupport.TIME;
    }

    private static class ByteArrayOutputStreamHolder {
        byte[] vehicleWithSpeed(int hi, int lo) {
            byte[] base = SimulatorTestSupport.vehicleItem();
            base[4] = (byte) hi;
            base[5] = (byte) lo;
            return base;
        }
    }

    @Test
    @DisplayName("2016 兼容：## 起始符平台登入 0x05/心跳 0x07 正确接收并返回 ## 应答")
    void compatible2016() {
        props.setProtocolVersion("2016");
        SimulatorFrameProcessor processor2016 = new SimulatorFrameProcessor(props, runtime, new SimulatorValidator(), store);
        SimSession session2016 = SimulatorTestSupport.newSession("2016");
        byte[] loginData = net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils.platformLoginData(
                net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder.time6(SimulatorTestSupport.TIME),
                1, "user", "pass", 1);
        byte[] login = net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder.encode(
                net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2016, 0x05, 0xFE,
                "UNIQ001", 0x01, loginData);
        FrameProcessResult loginResult = processor2016.process(session2016, "127.0.0.1", login, SimulatorTestSupport.TIME);
        assertEquals(1, loginResult.getResponses().size());
        assertTrue(loginResult.getResponses().get(0)[0] == '#' && loginResult.getResponses().get(0)[1] == '#');
        GbPacket loginAck = new Gb32960Parser().parse(loginResult.getResponses().get(0));
        assertEquals(0x01, loginAck.getAckFlag());
        assertEquals("2016", loginResult.getRecord().getProtocolVersion());
        byte[] heartbeat = net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder.encode(
                net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2016, 0x07, 0xFE,
                "UNIQ001", 0x01, new byte[0]);
        FrameProcessResult hb = processor2016.process(session2016, "127.0.0.1", heartbeat,
                SimulatorTestSupport.TIME.plusSeconds(1));
        assertEquals(0x01, new Gb32960Parser().parse(hb.getResponses().get(0)).getAckFlag());
        assertTrue(store.statistics().get("byVersion").toString().contains("2016"));
    }
}
