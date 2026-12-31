package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import lombok.Data;
import lombok.ToString;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 模拟器代理配置（内网地址/令牌/超时，来自 Nacos 或环境变量，不暴露前端、不落日志）。
 */
@Data
@Component
@ConfigurationProperties(prefix = "rsms.simulator")
public class RsmsSimulatorProperties {

    /** 模拟器内网基础地址（不含 /api/rsms-sim/v1）。 */
    private String baseUrl = "http://iov-rsms-simulator:18089";

    /** 模拟器 API 令牌（通过 X-Simulator-Token 请求头传递，禁止日志/响应输出）。 */
    @ToString.Exclude
    private String apiToken = "";

    private int connectTimeoutMs = 2000;

    private int readTimeoutMs = 3000;
}
