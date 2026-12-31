package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

/**
 * RSMS 独立 byte[] Kafka 生产者（Envelope Protobuf 原始 bytes，Key=VIN）。
 */
@Configuration
public class RsmsKafkaProducerConfig {

    @Bean
    public ProducerFactory<String, byte[]> rsmsProducerFactory(KafkaProperties kafkaProperties) {
        return new DefaultKafkaProducerFactory<>(kafkaProperties.buildProducerProperties());
    }

    @Bean(name = "rsmsKafkaTemplate")
    public KafkaTemplate<String, byte[]> rsmsKafkaTemplate(ProducerFactory<String, byte[]> rsmsProducerFactory) {
        return new KafkaTemplate<>(rsmsProducerFactory);
    }
}
