package net.hwyz.iov.cloud.iov.rsms.service.domain.port;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;

/**
 * 多平台适配 SPI：国家平台/地方可配置平台/HTTP/模拟适配器实现。
 */
public interface PlatformAdapter {

    String name();

    boolean supports(PlatformTarget target);

    ConnectivityResult testConnectivity(PlatformTarget target);

    AdapterDeliveryResult deliver(PlatformTarget target, DeliveryContext context);
}
