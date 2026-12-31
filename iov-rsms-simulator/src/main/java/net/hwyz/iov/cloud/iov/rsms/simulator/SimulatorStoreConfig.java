package net.hwyz.iov.cloud.iov.rsms.simulator;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration
public class SimulatorStoreConfig {

    @Bean
    @ConditionalOnProperty(name = "rsms.simulator.persistence-enabled", havingValue = "false")
    public SimulatorStore inMemorySimulatorStore() {
        return new InMemorySimulatorStore();
    }

    @Bean
    @ConditionalOnProperty(name = "rsms.simulator.persistence-enabled", havingValue = "true", matchIfMissing = true)
    public SimulatorStore jdbcSimulatorStore(JdbcTemplate jdbcTemplate, SimulatorProperties properties) {
        return new JdbcSimulatorStore(jdbcTemplate, properties.getTablePrefix());
    }
}
