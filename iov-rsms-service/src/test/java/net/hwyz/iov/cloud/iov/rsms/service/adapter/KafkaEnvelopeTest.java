package net.hwyz.iov.cloud.iov.rsms.service.adapter;

import com.google.protobuf.ByteString;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.consumer.RsmsUplinkConsumer;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.producer.RsmsDownlinkProducer;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support.EnvelopeParseResult;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support.RsmsEnvelopeCodec;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.IngestResult;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.IngestionService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsKafkaProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import vehicle.common.v1.Envelope;

import java.time.Instant;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.Mockito.*;

@DisplayName("VAGW Envelope 编解码/方向校验/Consumer DLQ/应答构造")
class KafkaEnvelopeTest {

    private final RsmsKafkaProperties properties = new RsmsKafkaProperties();

    private byte[] envelope(String service, String protocol, String payloadType, String vin, String messageId,
                            byte[] payload, Long expireAt) {
        Envelope.VehicleMessageEnvelope.Builder b = Envelope.VehicleMessageEnvelope.newBuilder()
                .setRequestId("req-1").setTimestampMs(Instant.now().toEpochMilli())
                .setProtocolVersion(protocol).setDeviceId("dev-1").setVin(vin)
                .setPayloadType(payloadType).setPayload(ByteString.copyFrom(payload))
                .setMessageId(messageId).setMessageKind(Envelope.MessageKind.MESSAGE_KIND_EVENT)
                .setService(service).setTraceContext(Envelope.TraceContext.newBuilder().setTraceId("trace-9").build());
        if (expireAt != null) b.setExpireAtMs(expireAt);
        return b.build().toByteArray();
    }

    @Test
    @DisplayName("上行 Envelope 校验：service/protocol_version/payload_type/方向/VIN Key/过期/空 payload")
    void uplinkValidation() {
        byte[] payload = new byte[]{0x24, 0x24, 1, 2, 3};
        byte[] valid = envelope("vehicle.rsms", "rsms-v1", "rsms.uplink", VIN, "mid-1", payload, null);
        EnvelopeParseResult ok = RsmsEnvelopeCodec.parseUplink(valid, VIN, Instant.now(), properties);
        assertTrue(ok.isValid(), ok.getError());
        assertArrayEquals(payload, ok.getPayload());
        assertEquals(VIN, ok.getVin());
        assertEquals("dev-1", ok.getDeviceId());
        assertEquals("mid-1", ok.getMessageId());
        assertEquals("trace-9", ok.getTraceId());

        assertFalse(RsmsEnvelopeCodec.parseUplink(envelope("vehicle.fota", "rsms-v1", "rsms.uplink", VIN, "m", payload, null), VIN, Instant.now(), properties).isValid());
        assertFalse(RsmsEnvelopeCodec.parseUplink(envelope("vehicle.rsms", "fota-v1", "rsms.uplink", VIN, "m", payload, null), VIN, Instant.now(), properties).isValid());
        EnvelopeParseResult wrongDirection = RsmsEnvelopeCodec.parseUplink(
                envelope("vehicle.rsms", "rsms-v1", "rsms.downlink", VIN, "m", payload, null), VIN, Instant.now(), properties);
        assertFalse(wrongDirection.isValid());
        assertTrue(wrongDirection.getError().contains("payload_type"));
        assertFalse(RsmsEnvelopeCodec.parseUplink(envelope("vehicle.rsms", "rsms-v1", "rsms.uplink", VIN, "m", new byte[0], null), VIN, Instant.now(), properties).isValid());
        EnvelopeParseResult keyMismatch = RsmsEnvelopeCodec.parseUplink(valid, VIN2, Instant.now(), properties);
        assertFalse(keyMismatch.isValid());
        assertTrue(keyMismatch.getError().contains("Key"));
        assertFalse(RsmsEnvelopeCodec.parseUplink(envelope("vehicle.rsms", "rsms-v1", "rsms.uplink", VIN, "", payload, null), VIN, Instant.now(), properties).isValid());
        EnvelopeParseResult expired = RsmsEnvelopeCodec.parseUplink(
                envelope("vehicle.rsms", "rsms-v1", "rsms.uplink", VIN, "m", payload, Instant.now().toEpochMilli() - 1000),
                VIN, Instant.now(), properties);
        assertFalse(expired.isValid());
        assertTrue(expired.getError().contains("过期"));
        assertFalse(RsmsEnvelopeCodec.parseUplink(new byte[]{1, 2, 3}, VIN, Instant.now(), properties).isValid());
        assertFalse(RsmsEnvelopeCodec.parseUplink(new byte[0], VIN, Instant.now(), properties).isValid());
        RsmsKafkaProperties small = new RsmsKafkaProperties();
        small.setMaxEnvelopeBytes(10);
        assertFalse(RsmsEnvelopeCodec.parseUplink(valid, VIN, Instant.now(), small).isValid());
    }

    @Test
    @DisplayName("下行 Envelope 编码：service=vehicle.rsms/protocol_version=rsms-v1/payload_type=rsms.downlink/原始 bytes 不变")
    void downlinkEncode() {
        byte[] gb = GbTestData.wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, GbTestData.realtime2025(GbTestData.vehicle2025()));
        byte[] encoded = RsmsEnvelopeCodec.encodeDownlink(VIN, "dev-1", "dl-1", "req-9", "trace-d",
                gb, Instant.now(), Instant.now().plusSeconds(600).toEpochMilli());
        EnvelopeParseResult parsed = RsmsEnvelopeCodec.parse(encoded, VIN, Instant.now(), properties, "rsms.downlink");
        assertTrue(parsed.isValid(), parsed.getError());
        assertArrayEquals(gb, parsed.getPayload());
        assertEquals("vehicle.rsms", parsed.getService());
        assertEquals("rsms-v1", parsed.getProtocolVersion());
        assertEquals("rsms.downlink", parsed.getPayloadType());
        assertEquals("dl-1", parsed.getMessageId());
        assertEquals("req-9", parsed.getCorrelationId());
        assertFalse(RsmsEnvelopeCodec.parseUplink(encoded, VIN, Instant.now(), properties).isValid());
    }

    @Test
    @DisplayName("Consumer：有效 Envelope 提取原始 GB bytes/元数据；非法 Envelope 记异常队列 + DLQ；处理异常不阻塞")
    void consumerFlow() {
        IngestionService ingestion = mock(IngestionService.class);
        RsmsDownlinkProducer producer = mock(RsmsDownlinkProducer.class);
        RsmsUplinkConsumer consumer = new RsmsUplinkConsumer(ingestion, producer, properties);
        byte[] payload = new byte[]{0x24, 0x24, 9, 8};
        byte[] env = envelope("vehicle.rsms", "rsms-v1", "rsms.uplink", VIN, "mid-1", payload, null);
        Instant now = Instant.parse("2025-06-01T04:00:05Z");
        IngestResult expected = IngestResult.builder().accepted(true).build();
        when(ingestion.ingestRaw(aryEq(payload), eq("trace-9"), eq("mid-1"), eq("dev-1"), eq(now))).thenReturn(expected);
        IngestResult result = consumer.handleRecord(VIN, env, now);
        assertTrue(result.isAccepted());
        verify(ingestion).ingestRaw(aryEq(payload), eq("trace-9"), eq("mid-1"), eq("dev-1"), eq(now));
        verifyNoInteractions(producer);

        byte[] badEnv = envelope("vehicle.rsms", "rsms-v1", "rsms.downlink", VIN, "mid-2", payload, null);
        IngestResult bad = consumer.handleRecord(VIN, badEnv, now);
        assertFalse(bad.isAccepted());
        assertEquals("ENVELOPE_INVALID", bad.getErrorCode());
        verify(ingestion).recordEnvelopeFailure(eq(badEnv), contains("payload_type"), any(), eq(now));
        verify(producer).publishUplinkDlq(eq(VIN), aryEq(badEnv), contains("payload_type"));

        byte[] env3 = envelope("vehicle.rsms", "rsms-v1", "rsms.uplink", VIN, "mid-3", payload, null);
        when(ingestion.ingestRaw(aryEq(payload), eq("trace-9"), eq("mid-3"), eq("dev-1"), eq(now)))
                .thenThrow(new IllegalStateException("boom"));
        IngestResult failed = consumer.handleRecord(VIN, env3, now);
        assertFalse(failed.isAccepted());
        assertEquals("INTERNAL_ERROR", failed.getErrorCode());
        verify(ingestion).recordEnvelopeFailure(aryEq(payload), contains("boom"), eq("trace-9"), eq(now));
        verify(producer).publishUplinkDlq(eq(VIN), aryEq(env3), contains("boom"));
    }

    @Test
    @DisplayName("Downlink Producer：Key=VIN 发往 iov.rsms.downlink；DLQ 发送到配置 topic")
    void producerFlow() {
        @SuppressWarnings("unchecked")
        KafkaTemplate<String, byte[]> template = mock(KafkaTemplate.class);
        RsmsKafkaProperties props = new RsmsKafkaProperties();
        props.setDownlinkTopic("iov.rsms.downlink");
        props.setDlqUpTopic("vagw.rsms.dlq.up");
        RsmsDownlinkProducer producer = new RsmsDownlinkProducer(template, props);
        byte[] gb = new byte[]{0x24, 0x24, 1};
        assertTrue(producer.publishDownlink(VIN, "dev-1", "dl-99", "req-1", "trace-1", gb));
        ArgumentCaptor<byte[]> captor = ArgumentCaptor.forClass(byte[].class);
        verify(template).send(eq("iov.rsms.downlink"), eq(VIN), captor.capture());
        EnvelopeParseResult parsed = RsmsEnvelopeCodec.parse(captor.getValue(), VIN, Instant.now(), props, "rsms.downlink");
        assertTrue(parsed.isValid(), parsed.getError());
        assertArrayEquals(gb, parsed.getPayload());

        assertTrue(producer.publishUplinkDlq(VIN, new byte[]{1, 2}, "bad"));
        verify(template).send(eq("vagw.rsms.dlq.up"), eq(VIN), aryEq(new byte[]{1, 2}));
    }

    @Test
    @DisplayName("服务端应答构造：保留报文时间、变更应答标志、重算 BCC")
    void buildAck() {
        byte[] request = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(vehicle2025()));
        byte[] ack = Gb32960Encoder.buildAck(request, AckFlag.SUCCESS.getCode());
        GbPacket p = new Gb32960Parser().parse(ack);
        assertTrue(p.isParseSuccess());
        assertTrue(p.isChecksumValid());
        assertEquals(0x01, p.getAckFlag());
        assertEquals(AckFlag.SUCCESS.name(), p.getAckName());
        assertEquals(VIN, p.getVin());
        assertEquals(TIME, p.getSamplingTime());
        assertEquals(6, p.getDataLength(), "仅保留 6 字节报文时间");
        assertEquals(0, p.getInfoItems().size());
        assertEquals(0x02, p.getCommandFlag());
    }
}
