package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * 测试模拟适配器：仅当 messageMapping.adapter=SIMULATED 时启用；可模拟 SENT/ACKED/FAILED/UNKNOWN/REJECTED 等。
 */
@Component
public class SimulatedPlatformAdapter implements PlatformAdapter {

    @Override
    public String name() {
        return "SIMULATED";
    }

    @Override
    public boolean supports(ClientPlatform client, ServerPlatform server) {
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        return "SIMULATED".equalsIgnoreCase(PlatformMappingJson.str(mapping, "adapter", ""));
    }

    @Override
    public ConnectivityResult testConnectivity(ClientPlatform client, ServerPlatform server) {
        Instant now = Instant.now();
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        Boolean success = PlatformMappingJson.bool(mapping, "simulateTestSuccess");
        boolean ok = success == null || success;
        String message = PlatformMappingJson.str(mapping, "simulateTestMessage",
                ok ? "模拟连通性测试成功" : "模拟连通性测试失败: 目标平台不可达");
        return ConnectivityResult.builder().success(ok).message(message).testedAt(now).build();
    }

    @Override
    public AdapterDeliveryResult deliver(ClientPlatform client, ServerPlatform server, DeliveryContext context) {
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        String mode = PlatformMappingJson.str(mapping, "simulateDelivery", "SENT").toUpperCase();
        return switch (mode) {
            case "ACK", "ACKED" -> AdapterDeliveryResult.acked(0x01);
            case "ACK_ERROR", "REJECTED" -> AdapterDeliveryResult.rejected(0x02, "模拟平台拒绝");
            case "INVALID_ACK" -> AdapterDeliveryResult.acked(0x99);
            case "FAILED", "FAIL" -> AdapterDeliveryResult.failed("SIMULATED_FAILURE",
                    PlatformMappingJson.str(mapping, "simulateMessage", "模拟投递失败"), true);
            case "UNKNOWN" -> AdapterDeliveryResult.unknown("模拟投递结果未知", true);
            default -> AdapterDeliveryResult.sentNoAck();
        };
    }
}
