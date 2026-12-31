package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.DeliveryService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleDownlinkService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleSessionService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ResendService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 持久投递记录驱动的退避重试/断点恢复调度器（重启后从持久状态恢复）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "rsms.delivery.scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class DeliveryRetryScheduler {

    private final DeliveryService deliveryService;
    private final ResendService resendService;
    private final ResendRepository resendRepository;
    private final VehicleDownlinkService vehicleDownlinkService;
    private final VehicleSessionService vehicleSessionService;

    @Value("${rsms.delivery.retry-batch-size:100}")
    private int batchSize;

    @Scheduled(fixedDelayString = "${rsms.delivery.retry-interval-ms:60000}")
    public void retryPendingDeliveries() {
        try {
            int attempted = deliveryService.retryDue(batchSize <= 0 ? 100 : batchSize);
            if (attempted > 0) {
                log.info("RSMS 投递重试完成: attempted={}", attempted);
            }
            int downlinkRetried = vehicleDownlinkService.retryPendingVehicleCommands(java.time.Instant.now());
            if (downlinkRetried > 0) {
                log.info("RSMS 车辆下行命令重试完成: retried={}", downlinkRetried);
            }
            vehicleSessionService.checkTimeouts(java.time.Instant.now());
            List<ResendTask> tasks = resendRepository.listAllTasks();
            for (ResendTask task : tasks) {
                if ("COMPLETED".equals(task.getStatus()) || "NO_RESENDABLE".equals(task.getStatus())) {
                    continue;
                }
                try {
                    resendService.refreshTask(task.getTaskId());
                } catch (RuntimeException e) {
                    log.warn("RSMS 补报任务状态同步失败: taskId={}, error={}", task.getTaskId(),
                            e.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException e) {
            log.error("RSMS 投递重试调度异常（下一周期继续）", e);
        }
    }
}
