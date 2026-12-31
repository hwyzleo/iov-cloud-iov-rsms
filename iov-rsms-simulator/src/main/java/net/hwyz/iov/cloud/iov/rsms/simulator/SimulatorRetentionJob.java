package net.hwyz.iov.cloud.iov.rsms.simulator;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class SimulatorRetentionJob {
    private final SimulatorProperties properties;
    private final SimulatorStore store;

    public SimulatorRetentionJob(SimulatorProperties properties, SimulatorStore store) {
        this.properties = properties;
        this.store = store;
    }

    @Scheduled(fixedDelayString = "${rsms.simulator.purge-interval-ms:3600000}")
    public void purge() {
        if (properties.getRetentionDays() > 0) {
            store.purgeOlderThan(Instant.now().minusSeconds(86400L * properties.getRetentionDays()));
        }
    }
}
