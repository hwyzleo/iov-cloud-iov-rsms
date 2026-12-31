package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Map;

/**
 * 模拟适配器：用于测试与未接真实平台时的连通性/投递行为注入（不臆造平台字段）。
 * 行为由平台 messageMapping 中的 simulate* 配置承载。
 */
@Component
public class SimulatedPlatformAdapter implements PlatformAdapter {

    @Override
    public String name() {
        return "SIMULATED";
    }

    @Override
    public boolean supports(PlatformTarget target) {
        if (target == null) return false;
        Map<String, Object> mapping = PlatformMappingJson.parse(target.getMessageMapping());
        String adapter = PlatformMappingJson.str(mapping, "adapter", "SIMULATED");
        return !"HTTP".equalsIgnoreCase(adapter);
    }

    @Override
    public ConnectivityResult testConnectivity(PlatformTarget target) {
        Instant now = Instant.now();
        Map<String, Object> mapping = PlatformMappingJson.parse(target.getMessageMapping());
        if (!StringUtils.hasText(target.getEndpointUrl()) && !Boolean.TRUE.equals(PlatformMappingJson.bool(mapping, "simulateAllowEmptyEndpoint"))) {
            return ConnectivityResult.builder().success(false)
                    .message("连通性测试失败: endpointUrl 未配置").testedAt(now).build();
        }
        Boolean success = PlatformMappingJson.bool(mapping, "simulateTestSuccess");
        boolean ok = success == null || success;
        String message = PlatformMappingJson.str(mapping, "simulateTestMessage",
                ok ? "模拟连通性测试成功" : "模拟连通性测试失败: 目标平台不可达");
        return ConnectivityResult.builder().success(ok).message(message).testedAt(now).build();
    }

    @Override
    public AdapterDeliveryResult deliver(PlatformTarget target, DeliveryContext context) {
        Map<String, Object> mapping = PlatformMappingJson.parse(target.getMessageMapping());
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
