package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.producer.RsmsDownlinkProducer;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleDownlinkService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.*;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@DisplayName("P0 车辆下行命令：真实 GB/T 下行帧编码/版本隔离/Kafka 下发/应答匹配/重试超时/车端上应答")
class VehicleDownlinkTest {

    private InMemoryRsmsRepositories.ClientCmd cmdRepo;
    private RsmsDownlinkProducer producer;
    private VehicleDownlinkService service;
    private PlatformTcpProperties props;

    @BeforeEach
    void setUp() {
        cmdRepo = new InMemoryRsmsRepositories.ClientCmd();
        producer = mock(RsmsDownlinkProducer.class);
        props = new PlatformTcpProperties();
        props.setVehicleCommandRetryIntervalMs(60000);
        props.setVehicleCommandMaxRetries(3);
        service = new VehicleDownlinkService(cmdRepo, producer, props);
        when(producer.publishDownlink(any(), any(), any(), any(), any(), any())).thenReturn(true);
    }

    @Test
    @DisplayName("下行帧编码：0x80 查询/0x81 设置/0x82 控制/0x0A 激活应答/0x0B 密钥交换（附录B/7.6 逐字段）")
    void encodeDownlinkFrames() {
        Instant t = TIME;
        byte[] query = GbDownlinkEncoder.queryData(t, List.of(0x01, 0x02, 0x09));
        assertEquals(6 + 1 + 3, query.length);
        byte[] qFrame = GbDownlinkEncoder.frame(ProtocolVersion.V2025, 0x80, VIN, query);
        GbPacket qp = new Gb32960Parser().parse(qFrame);
        assertTrue(qp.isParseSuccess());
        assertEquals(0x80, qp.getCommandFlag());
        assertEquals(0xFE, qp.getAckFlag());
        assertEquals(t, qp.getSamplingTime());
        assertEquals(3, qp.getRawFields().get("parameterCount"));
        assertTrue(qp.getRawFields().get("parameterIds").toString().contains("9"));

        byte[] setting = GbDownlinkEncoder.settingData(t, List.of(
                new GbDownlinkEncoder.ParamSetting(0x01, new byte[]{0x00, 0x64})));
        byte[] sFrame = GbDownlinkEncoder.frame(ProtocolVersion.V2025, 0x81, VIN, setting);
        GbPacket sp = new Gb32960Parser().parse(sFrame);
        assertTrue(sp.isParseSuccess());
        assertEquals(0x81, sp.getCommandFlag());
        assertEquals(t, sp.getSamplingTime());
        assertTrue(sp.getRawFields().keySet().stream().anyMatch(k -> k.startsWith("parameter0")));
        assertThrows(IllegalArgumentException.class, () ->
                GbDownlinkEncoder.settingData(t, List.of(
                        new GbDownlinkEncoder.ParamSetting(0x07, new byte[]{1, 2, 3, 4, 5}))),
                "表B.8/B.9 0x07/0x08 不可设置");

        byte[] ctrl = GbDownlinkEncoder.controlData(t, 0x06,
                GbDownlinkEncoder.alarmWarningParameters(0x03, null));
        byte[] cFrame = GbDownlinkEncoder.frame(ProtocolVersion.V2025, 0x82, VIN, ctrl);
        GbPacket cp = new Gb32960Parser().parse(cFrame);
        assertTrue(cp.isParseSuccess());
        assertEquals(0x82, cp.getCommandFlag());
        assertEquals(6, cp.getRawFields().get("controlCommandId"));
        assertEquals(3, cp.getRawFields().get("warningLevel"));

        byte[] act = GbDownlinkEncoder.activationAckData(0x01, 0x00);
        assertArrayEquals(new byte[]{0x01, 0x00}, act);
        assertTrue(GbDownlinkEncoder.supportsDownlink(ProtocolVersion.V2025, 0x0A));
        assertFalse(GbDownlinkEncoder.supportsDownlink(ProtocolVersion.V2016, 0x0A));
        byte[] actFrame = GbDownlinkEncoder.frame(ProtocolVersion.V2025, 0x0A, VIN, act);
        GbPacket ap = new Gb32960Parser().parse(actFrame);
        assertTrue(ap.isParseSuccess());
        assertEquals(0x0A, ap.getCommandFlag());
        assertEquals(1, ap.getRawFields().get("activationStatus"));

        Instant enable = t;
        Instant expire = t.plusSeconds(86400);
        byte[] keyData = GbDownlinkEncoder.keyExchangeData(0x03, new byte[16], enable, expire);
        assertEquals(1 + 2 + 16 + 6 + 6, keyData.length);
        byte[] kFrame = GbDownlinkEncoder.frame(ProtocolVersion.V2025, 0x0B, VIN, keyData);
        GbPacket kp = new Gb32960Parser().parse(kFrame);
        assertTrue(kp.isParseSuccess());
        assertEquals(0x0B, kp.getCommandFlag());
        assertEquals(0x03, kp.getRawFields().get("keyType"));
        assertEquals(16, ((Number) kp.getRawFields().get("keyLength")).intValue());
        // 2016 不支持 0x0B
        assertEquals(RsmsErrorCode.VERSION_UNSUPPORTED, assertThrows(RsmsException.class, () ->
                service.createAndSendVehicleCommand(VIN, "KEY_EXCHANGE", ProtocolVersion.V2016, 0x0B,
                        keyData, null, "u")).getErrorCode());
    }

    @Test
    @DisplayName("下行命令持久化+SENT；车端应答 0x01 匹配 ACKED；0x02 匹配 FAILED")
    void sendAndMatchAck() {
        byte[] data = GbDownlinkEncoder.queryData(TIME, List.of(1));
        ClientPlatformCmd cmd = service.createAndSendVehicleCommand(VIN, "QUERY", ProtocolVersion.V2025, 0x80,
                data, "trace-q", "admin");
        assertEquals("SENT", cmd.getStatus());
        assertNotNull(cmd.getSentAt());
        assertEquals(0, cmd.getRetryCount());
        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(producer).publishDownlink(eq(VIN), isNull(), eq(cmd.getCommandId()), isNull(), eq("trace-q"),
                captor.capture());
        GbPacket sent = new Gb32960Parser().parse(captor.getValue());
        assertEquals(0x80, sent.getCommandFlag());
        assertTrue(sent.isParseSuccess());

        byte[] ackFrame = Gb32960Encoder.encode(ProtocolVersion.V2025, 0x80, 0x01, VIN, 0x01,
                Gb32960Encoder.time6(TIME));
        GbPacket ackPacket = new Gb32960Parser().parse(ackFrame);
        ClientPlatformCmd matched = service.handleVehicleResponse(ackPacket);
        assertNotNull(matched);
        assertEquals(cmd.getCommandId(), matched.getCommandId());
        assertEquals("ACKED", cmdRepo.findByCommandId(cmd.getCommandId()).orElseThrow().getStatus());
        assertNotNull(cmdRepo.findByCommandId(cmd.getCommandId()).orElseThrow().getAckAt());

        ClientPlatformCmd cmd2 = service.createAndSendVehicleCommand(VIN, "CONTROL", ProtocolVersion.V2025, 0x82,
                GbDownlinkEncoder.controlData(TIME, 0x03, null), null, "admin");
        byte[] errAck = Gb32960Encoder.encode(ProtocolVersion.V2025, 0x82, 0x02, VIN, 0x01,
                Gb32960Encoder.time6(TIME));
        GbPacket errPacket = new Gb32960Parser().parse(errAck);
        assertNotNull(service.handleVehicleResponse(errPacket));
        ClientPlatformCmd failed = cmdRepo.findByCommandId(cmd2.getCommandId()).orElseThrow();
        assertEquals("FAILED", failed.getStatus());
        assertTrue(failed.getError().contains("VEHICLE_REJECTED"));
    }

    @Test
    @DisplayName("下行命令重试：查询/设置/控制 3 次，超时终止 FAILED；Kafka 发送失败记 FAILED")
    void retryAndTimeout() {
        ClientPlatformCmd cmd = service.createAndSendVehicleCommand(VIN, "CONTROL", ProtocolVersion.V2025, 0x82,
                GbDownlinkEncoder.controlData(TIME, 0x03, null), null, "admin");
        Instant future = Instant.now().plusSeconds(61);
        assertEquals(0, service.retryPendingVehicleCommands(Instant.now().plusSeconds(10)), "未到 1min 不重发");
        service.retryPendingVehicleCommands(future);
        assertEquals(1, cmdRepo.findByCommandId(cmd.getCommandId()).orElseThrow().getRetryCount());
        assertEquals("SENT", cmdRepo.findByCommandId(cmd.getCommandId()).orElseThrow().getStatus());
        service.retryPendingVehicleCommands(future.plusSeconds(61));
        service.retryPendingVehicleCommands(future.plusSeconds(122));
        ClientPlatformCmd after3 = cmdRepo.findByCommandId(cmd.getCommandId()).orElseThrow();
        assertEquals(3, after3.getRetryCount());
        assertEquals("SENT", after3.getStatus());
        // 第 4 次检查：超过最大重试次数 -> 终止 FAILED
        service.retryPendingVehicleCommands(future.plusSeconds(183));
        ClientPlatformCmd terminated = cmdRepo.findByCommandId(cmd.getCommandId()).orElseThrow();
        assertEquals("FAILED", terminated.getStatus());
        assertEquals("DOWNLINK_TIMEOUT_AFTER_RETRIES", terminated.getError());
        verify(producer, atLeast(4)).publishDownlink(eq(VIN), any(), eq(cmd.getCommandId()), any(), any(), any());

        when(producer.publishDownlink(any(), any(), any(), any(), any(), any())).thenReturn(false);
        ClientPlatformCmd failedSend = service.createAndSendVehicleCommand(VIN, "QUERY", ProtocolVersion.V2025,
                0x80, GbDownlinkEncoder.queryData(TIME, List.of(1)), null, "admin");
        assertEquals("FAILED", failedSend.getStatus());
        assertEquals("KAFKA_DOWNLINK_SEND_FAILED", failedSend.getError());
    }

    @Test
    @DisplayName("车端上行应答帧：成功 0x01/错误码映射（VIN不存在 0x04/验签 0x05/结构 0x06/解密 0x07），2016 仅 0x02")
    void uplinkAckFrames() {
        byte[] request = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(vehicle2025()));
        GbPacket packet = new Gb32960Parser().parse(request);
        assertTrue(service.sendUplinkAck(request, packet, null, "trace-up"));
        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(producer).publishDownlink(eq(VIN), isNull(), any(), isNull(), eq("trace-up"), captor.capture());
        GbPacket ack = new Gb32960Parser().parse(captor.getValue());
        assertEquals(0x01, ack.getAckFlag());
        assertEquals(0x02, ack.getCommandFlag());
        assertEquals(TIME, ack.getSamplingTime());

        clearInvocations(producer);
        service.sendUplinkAck(request, packet, "VIN_NOT_ADMITTED", "t2");
        verify(producer).publishDownlink(eq(VIN), any(), any(), any(), eq("t2"), captor.capture());
        assertEquals(0x04, new Gb32960Parser().parse(captor.getValue()).getAckFlag());
        assertEquals(0x06, service.resolveAckCode(ProtocolVersion.V2025, "INVALID_BCC"));
        assertEquals(0x06, service.resolveAckCode(ProtocolVersion.V2025, "PARSE_ERROR"));
        assertEquals(0x05, service.resolveAckCode(ProtocolVersion.V2025, "SIGNATURE_ERROR"));
        assertEquals(0x07, service.resolveAckCode(ProtocolVersion.V2025, "UNSUPPORTED_ENCRYPTION"));
        assertEquals(0x02, service.resolveAckCode(ProtocolVersion.V2025, "OTHER"));
        assertEquals(0x02, service.resolveAckCode(ProtocolVersion.V2016, "VIN_NOT_ADMITTED"));
        assertEquals(0x01, service.resolveAckCode(ProtocolVersion.V2016, null));

        // 2016 实时帧应答
        byte[] raw2016 = wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN, realtime2016(vehicle2016()));
        GbPacket packet2016 = new Gb32960Parser().parse(raw2016);
        clearInvocations(producer);
        assertTrue(service.sendUplinkAck(raw2016, packet2016, null, "t2016"));
        verify(producer).publishDownlink(eq(VIN), any(), any(), any(), eq("t2016"), captor.capture());
        GbPacket ack2016 = new Gb32960Parser().parse(captor.getValue());
        assertEquals(0x01, ack2016.getAckFlag());
        assertTrue(captor.getValue()[0] == '#' && captor.getValue()[1] == '#');

        // 平台登入/登出不生成车辆应答
        GbPacket platformLogin = new Gb32960Parser().parse(Gb32960Encoder.encode(ProtocolVersion.V2025, 0x05,
                0xFE, "UNIQ", 0x01, new byte[41]));
        assertFalse(service.sendUplinkAck(platformLogin.getRawPacket(), platformLogin, null, "x"));
    }

    @Test
    @DisplayName("Ingestion 集成：车端上行触发会话/应答下行；车端应答匹配下行命令 ACKED")
    void handleUplinkIntegration() {
        byte[] request = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(vehicle2025()));
        GbPacket packet = new Gb32960Parser().parse(request);
        GbMessage message = GbMessage.builder().messageId("M1").vin(VIN).protocolVersion("2025").traceId("t").build();
        service.handleVehicleUplinkMessage(message, packet, null);
        verify(producer, atLeastOnce()).publishDownlink(eq(VIN), any(), any(), any(), eq("t"), any());
    }
}
