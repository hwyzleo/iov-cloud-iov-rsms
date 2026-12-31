package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@Primary
public class PlatformAdapterRegistry {

    private final List<PlatformAdapter> adapters;

    public PlatformAdapterRegistry(List<PlatformAdapter> adapters) {
        this.adapters = adapters;
    }

    public PlatformAdapter select(PlatformTarget target) {
        return adapters.stream()
                .filter(a -> !(a instanceof PlatformAdapterRegistry))
                .filter(a -> a.supports(target))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("未找到可用的平台适配器"));
    }
}
