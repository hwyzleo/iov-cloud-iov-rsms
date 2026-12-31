package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.Getter;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 运行时可调整的应答策略/错误注入配置（默认取自 SimulatorProperties）。 */
@Component
public class SimulatorRuntimeConfig {

    @Getter
    private volatile SimulatorPolicy policy;
    @Getter
    private volatile long delayMs;
    @Getter
    private volatile int rateLimitMaxPerWindow;
    @Getter
    private volatile long rateLimitWindowMs;
    @Getter
    private volatile String invalidFrameAction;
    private volatile Map<String, Object> rawConfig = new LinkedHashMap<>();

    public SimulatorRuntimeConfig(SimulatorProperties properties) {
        this.policy = parsePolicy(properties.getResponsePolicy());
        this.delayMs = properties.getResponseDelayMs();
        this.rateLimitMaxPerWindow = properties.getRateLimitMaxPerWindow();
        this.rateLimitWindowMs = properties.getRateLimitWindowMs();
        this.invalidFrameAction = properties.getInvalidFrameAction() == null ? "IGNORE"
                : properties.getInvalidFrameAction().trim().toUpperCase();
    }

    public static SimulatorPolicy parsePolicy(String value) {
        if (value == null || value.isBlank()) return SimulatorPolicy.SUCCESS;
        try {
            return SimulatorPolicy.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return SimulatorPolicy.SUCCESS;
        }
    }

    public synchronized void update(SimulatorPolicy policy, long delayMs, Integer rateLimitMax,
                                    Long rateLimitWindowMs, String invalidFrameAction) {
        if (policy != null) this.policy = policy;
        this.delayMs = Math.max(0L, delayMs);
        if (rateLimitMax != null) this.rateLimitMaxPerWindow = rateLimitMax;
        if (rateLimitWindowMs != null) this.rateLimitWindowMs = Math.max(1L, rateLimitWindowMs);
        if (invalidFrameAction != null && !invalidFrameAction.isBlank()) {
            this.invalidFrameAction = invalidFrameAction.trim().toUpperCase();
        }
    }

    public SimulatorPolicy policy() {
        return policy;
    }

    public void setPolicyForTest(SimulatorPolicy policy) {
        this.policy = policy;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("policy", policy.name());
        m.put("delayMs", delayMs);
        m.put("rateLimitMaxPerWindow", rateLimitMaxPerWindow);
        m.put("rateLimitWindowMs", rateLimitWindowMs);
        m.put("invalidFrameAction", invalidFrameAction);
        return m;
    }
}
