package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import net.hwyz.iov.cloud.framework.kafka.topic.KafkaTopicDefinition;
import net.hwyz.iov.cloud.framework.kafka.topic.KafkaTopicDefinitionProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

/**
 * IOV-RSMS 生产 Topic 定义提供者（IOV-RSMS-DSN-CR-001）：
 * 下行 iov.rsms.downlink 与双向 DLQ（vagw.rsms.dlq.up / vagw.rsms.dlq.down）。
 * 消费的 vagw.rsms.uplink 由 VAGW 作为生产者声明，不在本服务重复声明。
 */
@Component
public class RsmsTopicDefinitionProvider implements KafkaTopicDefinitionProvider {

    private final RsmsKafkaProperties kafkaProperties;
    private final int partitions;
    private final short replicationFactor;

    public RsmsTopicDefinitionProvider(RsmsKafkaProperties kafkaProperties,
                                       @Value("${iov.kafka.topic-provisioning.defaults.partitions:3}") int partitions,
                                       @Value("${iov.kafka.topic-provisioning.defaults.replication-factor:1}") short replicationFactor) {
        this.kafkaProperties = kafkaProperties;
        this.partitions = partitions;
        this.replicationFactor = replicationFactor;
    }

    @Override
    public Collection<KafkaTopicDefinition> topicDefinitions() {
        return List.of(
                new KafkaTopicDefinition(kafkaProperties.getDownlinkTopic(), partitions, replicationFactor),
                new KafkaTopicDefinition(kafkaProperties.getDlqUpTopic(), partitions, replicationFactor),
                new KafkaTopicDefinition(kafkaProperties.getDlqDownTopic(), partitions, replicationFactor)
        );
    }
}
