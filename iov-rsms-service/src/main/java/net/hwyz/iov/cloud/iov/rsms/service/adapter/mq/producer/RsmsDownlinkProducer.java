package net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.producer;

import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support.RsmsEnvelopeCodec;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsKafkaProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * 下行/ DLQ Kafka 生产者：Key=VIN，Value=VehicleMessageEnvelope Protobuf bytes。
 */
@Slf4j
@Component
public class RsmsDownlinkProducer {

    private final KafkaTemplate<String, byte[]> rsmsKafkaTemplate;
    private final RsmsKafkaProperties kafkaProperties;

    public RsmsDownlinkProducer(@Qualifier("rsmsKafkaTemplate") KafkaTemplate<String, byte[]> rsmsKafkaTemplate,
                                RsmsKafkaProperties kafkaProperties) {
        this.rsmsKafkaTemplate = rsmsKafkaTemplate;
        this.kafkaProperties = kafkaProperties;
    }

    public boolean publishDownlink(String vin, String deviceId, String messageId, String correlationId,
                                   String traceId, byte[] gbPayload) {
        byte[] envelope = RsmsEnvelopeCodec.encodeDownlink(vin, deviceId, messageId, correlationId,
                traceId, gbPayload, Instant.now(), 0L);
        return send(kafkaProperties.getDownlinkTopic(), vin, envelope);
    }

    public boolean publishDlq(String topic, String vin, byte[] envelopeBytes, String reason) {
        try {
            rsmsKafkaTemplate.send(topic, vin == null ? "" : vin, envelopeBytes == null ? new byte[0] : envelopeBytes);
            log.warn("RSMS 消息已投递 DLQ: topic={}, reason={}", topic, reason);
            return true;
        } catch (RuntimeException e) {
            log.error("RSMS DLQ 投递失败: topic={}, error={}", topic, e.getClass().getSimpleName());
            return false;
        }
    }

    public boolean publishUplinkDlq(String vin, byte[] envelopeBytes, String reason) {
        return publishDlq(kafkaProperties.getDlqUpTopic(), vin, envelopeBytes, reason);
    }

    public boolean publishDownlinkDlq(String vin, byte[] envelopeBytes, String reason) {
        return publishDlq(kafkaProperties.getDlqDownTopic(), vin, envelopeBytes, reason);
    }

    private boolean send(String topic, String key, byte[] value) {
        try {
            rsmsKafkaTemplate.send(topic, key, value);
            log.info("RSMS Kafka 已发送: topic={}, key={}, bytes={}", topic, maskVin(key), value.length);
            return true;
        } catch (RuntimeException e) {
            log.error("RSMS Kafka 发送失败: topic={}, key={}, error={}", topic, maskVin(key),
                    e.getClass().getSimpleName());
            return false;
        }
    }

    private String maskVin(String vin) {
        if (vin == null || vin.length() <= 7) return "***";
        return vin.substring(0, 3) + "***" + vin.substring(vin.length() - 4);
    }
}
