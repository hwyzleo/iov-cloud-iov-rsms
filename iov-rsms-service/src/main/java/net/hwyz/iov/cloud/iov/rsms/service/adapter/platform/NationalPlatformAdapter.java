package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformType;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 默认国家平台适配器：严格按 GB/T 32960 原始报文投递，不使用地方扩展字段。
 */
@Component
@RequiredArgsConstructor
public class NationalPlatformAdapter implements PlatformAdapter {

    private final HttpPlatformAdapter httpAdapter;
    private final SimulatedPlatformAdapter simulatedAdapter;

    @Override
    public String name() {
        return "NATIONAL";
    }

    @Override
    public boolean supports(PlatformTarget target) {
        if (target == null) return false;
        return PlatformType.NATIONAL.name().equalsIgnoreCase(target.getPlatformType())
                || "SERVER".equalsIgnoreCase(target.getPlatformRole());
    }

    @Override
    public ConnectivityResult testConnectivity(PlatformTarget target) {
        return transport(target).testConnectivity(target);
    }

    @Override
    public AdapterDeliveryResult deliver(PlatformTarget target, DeliveryContext context) {
        return transport(target).deliver(target, context);
    }

    private PlatformAdapter transport(PlatformTarget target) {
        Map<String, Object> mapping = PlatformMappingJson.parse(target.getMessageMapping());
        String adapter = PlatformMappingJson.str(mapping, "adapter", "").toUpperCase();
        return "HTTP".equals(adapter) ? httpAdapter : simulatedAdapter;
    }
}
