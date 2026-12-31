package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Data
@Component
public class RsmsKafkaProperties {
    @Value("${rsms.kafka.uplink-topic:vagw.rsms.uplink}")
    private String uplinkTopic = "vagw.rsms.uplink";
    @Value("${rsms.kafka.downlink-topic:iov.rsms.downlink}")
    private String downlinkTopic = "iov.rsms.downlink";
    @Value("${rsms.kafka.dlq-up-topic:vagw.rsms.dlq.up}")
    private String dlqUpTopic = "vagw.rsms.dlq.up";
    @Value("${rsms.kafka.dlq-down-topic:vagw.rsms.dlq.down}")
    private String dlqDownTopic = "vagw.rsms.dlq.down";
    @Value("${rsms.kafka.uplink-group:iov-rsms-uplink}")
    private String uplinkGroup = "iov-rsms-uplink";
    @Value("${rsms.kafka.max-envelope-bytes:1048576}")
    private int maxEnvelopeBytes = 1048576;
}
