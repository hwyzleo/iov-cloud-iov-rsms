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
 * 地方平台可配置适配器：不臆造地方字段；地方差异经 messageMapping/扩展映射承载，
 * 未取得地方契约时仅按标准原始报文投递或使用模拟行为。
 */
@Component
@RequiredArgsConstructor
public class ConfigurableLocalPlatformAdapter implements PlatformAdapter {

    private final HttpPlatformAdapter httpAdapter;
    private final SimulatedPlatformAdapter simulatedAdapter;

    @Override
    public String name() {
        return "LOCAL_CONFIGURABLE";
    }

    @Override
    public boolean supports(PlatformTarget target) {
        return target != null && PlatformType.LOCAL.name().equalsIgnoreCase(target.getPlatformType());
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
