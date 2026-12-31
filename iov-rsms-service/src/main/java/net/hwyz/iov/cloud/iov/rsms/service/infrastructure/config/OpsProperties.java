package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Data
@Component
public class OpsProperties {
    @Value("${rsms.ops.vehicle-offline-minutes:1440}")
    private long vehicleOfflineMinutes = 1440;
    @Value("${rsms.ops.certificate-expiry-days:30}")
    private long certificateExpiryDays = 30;
    @Value("${rsms.ops.export-max-rows:10000}")
    private int exportMaxRows = 10000;
}
