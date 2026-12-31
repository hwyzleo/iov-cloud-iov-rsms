package net.hwyz.iov.cloud.iov.rsms.service.domain.port;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;

/**
 * 客户端平台实例→服务端平台（监管平台）适配 SPI：TCP（默认/生产）、SIMULATED（测试）、HTTP（联调可选）。
 */
public interface PlatformAdapter {

    String name();

    boolean supports(ClientPlatform client, ServerPlatform server);

    ConnectivityResult testConnectivity(ClientPlatform client, ServerPlatform server);

    AdapterDeliveryResult deliver(ClientPlatform client, ServerPlatform server, DeliveryContext context);
}
