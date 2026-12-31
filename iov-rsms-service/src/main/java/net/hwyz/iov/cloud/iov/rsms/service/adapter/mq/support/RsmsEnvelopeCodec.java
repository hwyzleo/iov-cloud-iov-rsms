package net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support;

import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsKafkaProperties;
import vehicle.common.v1.Envelope;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * VAGW ↔ IOV-RSMS Envelope 编解码/校验（共享契约 §2）：
 * service=vehicle.rsms，protocol_version=rsms-v1，上行 payload_type=rsms.uplink，
 * 下行 payload_type=rsms.downlink；payload 为 GB/T 32960 原始 bytes，不修改 bytes；Kafka Key=VIN。
 */
public final class RsmsEnvelopeCodec {

    public static final String SERVICE = "vehicle.rsms";
    public static final String PROTOCOL_VERSION = "rsms-v1";
    public static final String PAYLOAD_UPLINK = "rsms.uplink";
    public static final String PAYLOAD_DOWNLINK = "rsms.downlink";

    private RsmsEnvelopeCodec() {
    }

    public static EnvelopeParseResult parseUplink(byte[] rawEnvelope, String kafkaKeyVin,
                                                  Instant now, RsmsKafkaProperties properties) {
        return parse(rawEnvelope, kafkaKeyVin, now, properties, PAYLOAD_UPLINK);
    }

    public static EnvelopeParseResult parse(byte[] rawEnvelope, String kafkaKeyVin, Instant now,
                                            RsmsKafkaProperties properties, String expectedPayloadType) {
        EnvelopeParseResult.EnvelopeParseResultBuilder builder = EnvelopeParseResult.builder()
                .rawEnvelope(rawEnvelope).valid(false);
        int maxBytes = properties == null ? 1048576 : properties.getMaxEnvelopeBytes();
        if (rawEnvelope == null || rawEnvelope.length == 0) {
            return builder.error("Envelope bytes 为空").build();
        }
        if (rawEnvelope.length > maxBytes) {
            return builder.error("Envelope 超过大小限制: " + rawEnvelope.length + " > " + maxBytes).build();
        }
        Envelope.VehicleMessageEnvelope env;
        try {
            env = Envelope.VehicleMessageEnvelope.parseFrom(rawEnvelope);
        } catch (InvalidProtocolBufferException e) {
            return builder.error("Envelope Protobuf 解析失败: " + e.getMessage()).build();
        }
        builder.payload(env.getPayload().toByteArray())
                .vin(env.getVin())
                .deviceId(env.getDeviceId())
                .messageId(env.getMessageId())
                .requestId(env.getRequestId())
                .correlationId(env.hasCorrelationId() ? env.getCorrelationId() : null)
                .traceId(env.hasTraceContext() && env.getTraceContext().getTraceId() != null
                        && !env.getTraceContext().getTraceId().isBlank()
                        ? env.getTraceContext().getTraceId() : null)
                .service(env.getService())
                .protocolVersion(env.getProtocolVersion())
                .payloadType(env.getPayloadType())
                .timestampMs(env.getTimestampMs())
                .expireAtMs(env.hasExpireAtMs() ? env.getExpireAtMs() : null);
        if (!SERVICE.equals(env.getService())) {
            return builder.error("service 必须为 " + SERVICE).build();
        }
        if (!PROTOCOL_VERSION.equals(env.getProtocolVersion())) {
            return builder.error("protocol_version 必须为 " + PROTOCOL_VERSION).build();
        }
        if (expectedPayloadType != null && !expectedPayloadType.equals(env.getPayloadType())) {
            return builder.error("payload_type 必须为 " + expectedPayloadType + "（方向不匹配）").build();
        }
        if (env.getPayloadType() == null || !env.getPayloadType().startsWith("rsms.")) {
            return builder.error("payload_type 必须以 rsms. 开头").build();
        }
        if (env.getPayload().isEmpty()) {
            return builder.error("payload 不能为空").build();
        }
        if (env.getVin() == null || env.getVin().isBlank()) {
            return builder.error("Envelope.vin 不能为空").build();
        }
        if (kafkaKeyVin != null && !kafkaKeyVin.isBlank() && !kafkaKeyVin.equals(env.getVin())) {
            return builder.error("Kafka Key(VIN) 与 Envelope.vin 不一致").build();
        }
        if (env.getMessageId() == null || env.getMessageId().isBlank()) {
            return builder.error("Envelope.message_id 不能为空").build();
        }
        Instant nowInstant = now == null ? Instant.now() : now;
        if (env.hasExpireAtMs() && env.getExpireAtMs() > 0 && env.getExpireAtMs() <= nowInstant.toEpochMilli()) {
            return builder.error("Envelope 已过期 expire_at_ms=" + env.getExpireAtMs()).build();
        }
        return builder.valid(true).build();
    }

    public static byte[] encodeDownlink(String vin, String deviceId, String messageId, String correlationId,
                                        String traceId, byte[] gbPayload, Instant now, long expireAtMs) {
        if (gbPayload == null || gbPayload.length == 0) {
            throw new IllegalArgumentException("downlink GB payload 不能为空");
        }
        long timestamp = (now == null ? Instant.now() : now).toEpochMilli();
        Envelope.VehicleMessageEnvelope.Builder builder = Envelope.VehicleMessageEnvelope.newBuilder()
                .setRequestId(messageId)
                .setTimestampMs(timestamp)
                .setProtocolVersion(PROTOCOL_VERSION)
                .setDeviceId(deviceId == null ? "" : deviceId)
                .setVin(vin)
                .setPayloadType(PAYLOAD_DOWNLINK)
                .setPayload(ByteString.copyFrom(gbPayload))
                .setMessageId(messageId)
                .setMessageKind(Envelope.MessageKind.MESSAGE_KIND_REQUEST)
                .setService(SERVICE);
        if (correlationId != null && !correlationId.isBlank()) {
            builder.setCorrelationId(correlationId);
        }
        if (expireAtMs > 0) {
            builder.setExpireAtMs(expireAtMs);
        }
        if (traceId != null && !traceId.isBlank()) {
            builder.setTraceContext(Envelope.TraceContext.newBuilder().setTraceId(traceId).build());
        }
        return builder.build().toByteArray();
    }

    public static String decodePayloadUtf8(EnvelopeParseResult result) {
        if (result == null || result.getPayload() == null) {
            return null;
        }
        return new String(result.getPayload(), StandardCharsets.UTF_8);
    }
}
