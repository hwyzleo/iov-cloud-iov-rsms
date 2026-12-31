package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/**
 * 适配器选择：messageMapping.adapter 支持 SIMULATED/HTTP；未配置或 TCP 时默认使用平台间 TCP 适配器。
 */
@Component
public class PlatformAdapterRegistry {

    private final List<PlatformAdapter> adapters;

    public PlatformAdapterRegistry(List<PlatformAdapter> adapters) {
        this.adapters = adapters;
    }

    public PlatformAdapter select(ClientPlatform client, ServerPlatform server) {
        String adapterName = desired(client);
        for (PlatformAdapter adapter : adapters) {
            if (adapter.name().equalsIgnoreCase(adapterName) && adapter.supports(client, server)) {
                return adapter;
            }
        }
        for (PlatformAdapter adapter : adapters) {
            if (adapter.supports(client, server)) {
                return adapter;
            }
        }
        throw new IllegalStateException("未找到可用的平台适配器: " + adapterName);
    }

    public String desired(ClientPlatform client) {
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        String adapter = PlatformMappingJson.str(mapping, "adapter", "TCP").trim().toUpperCase();
        if (adapter.isEmpty()) return "TCP";
        return adapter;
    }
}
