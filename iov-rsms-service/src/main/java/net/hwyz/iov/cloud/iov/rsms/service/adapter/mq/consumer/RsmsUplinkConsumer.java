package net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.consumer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.producer.RsmsDownlinkProducer;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support.EnvelopeParseResult;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support.RsmsEnvelopeCodec;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.IngestResult;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.IngestionService;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsKafkaProperties;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * VAGW 监管上行消费者（vagw.rsms.uplink）：消费 Envelope bytes，校验 service/protocol_version/payload_type，
 * 提取原始 GB/T bytes 与元数据；无效 Envelope 记录异常队列并投递 DLQ。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rsms.kafka.consumer.enabled", havingValue = "true", matchIfMissing = true)
public class RsmsUplinkConsumer {

    private final IngestionService ingestionService;
    private final RsmsDownlinkProducer downlinkProducer;
    private final RsmsKafkaProperties kafkaProperties;

    @KafkaListener(topics = "${rsms.kafka.uplink-topic:vagw.rsms.uplink}",
            groupId = "${rsms.kafka.uplink-group:iov-rsms-uplink}")
    public void onMessage(ConsumerRecord<String, byte[]> record) {
        handleRecord(record.key(), record.value(), Instant.now());
    }

    public IngestResult handleRecord(String kafkaKeyVin, byte[] envelopeBytes, Instant receiveTime) {
        String keyVin = kafkaKeyVin == null ? null : kafkaKeyVin.trim();
        if (keyVin != null && keyVin.isEmpty()) keyVin = null;
        EnvelopeParseResult envelope = RsmsEnvelopeCodec.parseUplink(envelopeBytes, keyVin, receiveTime,
                kafkaProperties);
        if (!envelope.isValid()) {
            String reason = envelope.getError();
            log.warn("RSMS 上行 Envelope 非法，转异常队列与 DLQ: key={}, reason={}", maskVin(keyVin), reason);
            ingestionService.recordEnvelopeFailure(envelopeBytes, reason,
                    envelope.getTraceId(), receiveTime);
            downlinkProducer.publishUplinkDlq(keyVin, envelopeBytes, reason);
            return IngestResult.builder().accepted(false).errorCode("ENVELOPE_INVALID")
                    .errorMessage(reason).build();
        }
        try {
            IngestResult result = ingestionService.ingestRaw(envelope.getPayload(), envelope.getTraceId(),
                    envelope.getMessageId(), envelope.getDeviceId(), receiveTime);
            return result;
        } catch (RuntimeException e) {
            // 处理异常不静默丢失：原始 GB 报文进入异常队列并 DLQ（保持消费位点不阻塞后续）
            String reason = "消费处理异常: " + e.getClass().getSimpleName() + ": " + e.getMessage();
            log.error("RSMS 上行报文处理异常: key={}, messageId={}", maskVin(keyVin), envelope.getMessageId(), e);
            ingestionService.recordEnvelopeFailure(envelope.getPayload(), reason, envelope.getTraceId(), receiveTime);
            downlinkProducer.publishUplinkDlq(envelope.getVin(), envelopeBytes, reason);
            return IngestResult.builder().accepted(false).errorCode("INTERNAL_ERROR")
                    .errorMessage(reason).build();
        }
    }

    private String maskVin(String vin) {
        if (vin == null || vin.length() <= 7) return "***";
        return vin.substring(0, 3) + "***" + vin.substring(vin.length() - 4);
    }
}
