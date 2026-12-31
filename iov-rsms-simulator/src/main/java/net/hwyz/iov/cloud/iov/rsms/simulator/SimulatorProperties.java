package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** 国标监管平台模拟服务配置（默认非生产、仅本地监听、独立数据源/表前缀）。 */
@Data
@Component
@ConfigurationProperties(prefix = "rsms.simulator")
public class SimulatorProperties {
    private String host = "127.0.0.1";
    private int port = 13296;
    private boolean tcpEnabled = true;
    private String protocolVersion = "2025";
    private String expectedUniqueCodes = "";
    private String expectedUsername = "";
    private String expectedPassword = "";
    private String responsePolicy = "SUCCESS";
    private long responseDelayMs = 0L;
    private String invalidFrameAction = "IGNORE";
    private int rateLimitMaxPerWindow = 0;
    private long rateLimitWindowMs = 1000L;
    private boolean persistenceEnabled = true;
    private String tablePrefix = "tb_rsms_sim_";
    private int retentionDays = 30;
    private String apiToken = "";
    private boolean expectBatteryMonitoring = false;
    private long samplingPeriodMaxMs = 30000L;
}
