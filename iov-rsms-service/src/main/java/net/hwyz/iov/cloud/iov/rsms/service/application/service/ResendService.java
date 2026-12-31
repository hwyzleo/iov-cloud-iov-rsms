package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ResendTaskCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.ResendTaskDetail;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.DeliveryStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ResendItemStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ResendTaskStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ResendTaskQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ResendEligibilityPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.RoutingService;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 补报任务服务：manual/按范围补报，持久状态机 + 逐报文/目标结果；
 * 不把内部发送成功/重复/超期数据误记为平台已接收（仅 ACKED 计入 successCount）。
 */
@Service
@RequiredArgsConstructor
public class ResendService {

    private final ResendRepository resendRepository;
    private final MessageRepository messageRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final VehicleRepository vehicleRepository;
    private final DeliveryRepository deliveryRepository;
    private final DeliveryService deliveryService;
    private final RoutingService routingService;
    private final AuditService auditService;

    public ResendTask createTask(ResendTaskCommand command, String operator) {
        validateCommand(command);
        String vin = command.getVin().trim();
        VehicleAccess vehicle = vehicleRepository.findByVin(vin)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "车辆不存在: " + vin));
        Instant now = Instant.now();
        String taskId = IdGenerator.next("RST");
        String traceId = "resend-" + taskId;
        ResendTask task = ResendTask.builder()
                .taskId(taskId)
                .vin(vin)
                .startTime(command.getStartTime())
                .endTime(command.getEndTime())
                .messageIds(command.getMessageIds() == null ? null : JsonUtils.toJson(command.getMessageIds()))
                .targetIds(command.getTargetIds() == null ? null : JsonUtils.toJson(command.getTargetIds()))
                .reason(command.getReason().trim())
                .status(ResendTaskStatus.RUNNING.name())
                .operator(operator)
                .createdAt(now)
                .startedAt(now)
                .traceId(traceId)
                .totalCount(0)
                .successCount(0)
                .failedCount(0)
                .sentCount(0)
                .notResendableCount(0)
                .createTime(now)
                .updateTime(now)
                .build();
        resendRepository.insertTask(task);

        List<VehicleTarget> associations = vehicleRepository.listTargetsByVin(vin);
        List<ClientPlatform> allClients = clientPlatformRepository.listAll();
        List<ServerPlatform> allServers = serverPlatformRepository.list(new net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery());
        List<ResendTaskItem> items = new ArrayList<>();

        if (command.getMessageIds() != null && !command.getMessageIds().isEmpty()) {
            Map<String, GbMessage> found = new LinkedHashMap<>();
            for (GbMessage m : messageRepository.listByIds(command.getMessageIds())) {
                found.put(m.getMessageId(), m);
            }
            for (String messageId : command.getMessageIds()) {
                GbMessage message = found.get(messageId);
                if (message == null) {
                    items.add(notResendableItem(taskId, messageId, null,
                            messageId == null || messageId.isBlank() ? ResendEligibilityPolicy.MESSAGE_NOT_FOUND
                                    : ResendEligibilityPolicy.MESSAGE_NOT_FOUND));
                    continue;
                }
                items.addAll(processMessageTargets(task, message, vehicle, associations, allClients, allServers,
                        command.getTargetIds(), now));
            }
        } else {
            List<GbMessage> messages = messageRepository.listByVinAndSamplingRange(vin, command.getStartTime(),
                    command.getEndTime());
            if (messages.isEmpty()) {
                items.add(notResendableItem(taskId, "-", null, ResendEligibilityPolicy.NO_MESSAGES_IN_RANGE));
            }
            for (GbMessage message : messages) {
                items.addAll(processMessageTargets(task, message, vehicle, associations, allClients, allServers,
                        command.getTargetIds(), now));
            }
        }
        for (ResendTaskItem item : items) {
            resendRepository.insertItem(item);
        }
        recalculateTask(task, items, now);
        resendRepository.updateTask(task);
        auditService.success(operator, "RESEND_CREATE", "RESEND_TASK", taskId, null, summary(task));
        return task;
    }

    private List<ResendTaskItem> processMessageTargets(ResendTask task, GbMessage message, VehicleAccess vehicle,
                                                       List<VehicleTarget> associations,
                                                       List<ClientPlatform> allClients,
                                                       List<ServerPlatform> allServers,
                                                       List<String> requestedTargetIds, Instant now) {
        List<ResendTaskItem> items = new ArrayList<>();
        List<TargetRef> targets = new ArrayList<>();
        boolean requested = requestedTargetIds != null && !requestedTargetIds.isEmpty();
        if (requested) {
            for (String requestedId : requestedTargetIds) {
                ClientPlatform client = null;
                try {
                    client = clientPlatformRepository.findById(Long.parseLong(requestedId.trim())).orElse(null);
                } catch (RuntimeException ignored) {
                    // 非 numeric 目标 ID 视为不存在
                }
                targets.add(new TargetRef(requestedId, client,
                        client == null ? null : findServer(client, allServers)));
            }
        } else {
            for (ClientPlatform client : routingService.selectTargets(message, vehicle, associations, allClients, allServers)) {
                targets.add(new TargetRef(String.valueOf(client.getId()), client, findServer(client, allServers)));
            }
        }
        if (targets.isEmpty()) {
            items.add(notResendableItem(task.getTaskId(), message.getMessageId(), null,
                    ResendEligibilityPolicy.NO_TARGET));
            return items;
        }
        List<TargetDelivery> existingDeliveries = deliveryRepository.listByMessageId(message.getMessageId());
        List<ResendTaskItem> existingItems = resendRepository.listItemsByMessageId(message.getMessageId());
        for (TargetRef ref : targets) {
            String reason = ResendEligibilityPolicy.evaluate(task.getVin(), message, ref.client(), ref.server(),
                    existingDeliveries, existingItems, now);
            if (reason != null) {
                items.add(notResendableItem(task.getTaskId(), message.getMessageId(), ref.targetId(), reason));
                continue;
            }
            ResendTaskItem item = ResendTaskItem.builder()
                    .taskId(task.getTaskId())
                    .messageId(message.getMessageId())
                    .targetId(ref.targetId())
                    .resendable(true)
                    .status(ResendItemStatus.PENDING.name())
                    .attempts(0)
                    .createTime(now)
                    .updateTime(now)
                    .build();
            try {
                TargetDelivery delivery = deliveryService.deliverResend(message, ref.client(), ref.server(), task);
                item.setDeliveryId(delivery.getDeliveryId());
                item.setStatus(mapDeliveryStatus(delivery.getStatus()));
                item.setErrorMessage(delivery.getErrorMessage());
                item.setAttempts(delivery.getRetryCount() == null ? 1 : Math.max(1, delivery.getRetryCount()));
                item.setLastAttemptTime(delivery.getLastAttemptTime());
            } catch (RuntimeException e) {
                item.setStatus(ResendItemStatus.FAILED.name());
                item.setErrorMessage("补报投递异常: " + e.getClass().getSimpleName());
                item.setAttempts(1);
                item.setLastAttemptTime(now);
            }
            items.add(item);
        }
        return items;
    }

    private ServerPlatform findServer(ClientPlatform client, List<ServerPlatform> servers) {
        if (client == null) return null;
        return servers.stream().filter(s -> client.getServerPlatformCode() != null
                && client.getServerPlatformCode().equals(s.getCode())).findFirst().orElse(null);
    }

    private record TargetRef(String targetId, ClientPlatform client, ServerPlatform server) {
    }

    public ResendTaskDetail detail(String taskId) {
        ResendTask task = resendRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "补报任务不存在: " + taskId));
        return ResendTaskDetail.builder().task(task)
                .items(resendRepository.listItemsByTaskId(taskId)).build();
    }

    public net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice<ResendTask> list(ResendTaskQuery query) {
        return resendRepository.pageTasks(query);
    }

    /**
     * 重启/重试后同步任务明细与统计（以持久投递记录状态为准）。
     */
    public ResendTask refreshTask(String taskId) {
        ResendTask task = resendRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "补报任务不存在: " + taskId));
        List<ResendTaskItem> items = resendRepository.listItemsByTaskId(taskId);
        for (ResendTaskItem item : items) {
            if (item.getDeliveryId() == null) continue;
            deliveryRepository.findByDeliveryId(item.getDeliveryId()).ifPresent(delivery -> {
                item.setStatus(mapDeliveryStatus(delivery.getStatus()));
                item.setErrorMessage(delivery.getErrorMessage());
                item.setAttempts(delivery.getRetryCount() == null ? item.getAttempts() : delivery.getRetryCount());
                item.setLastAttemptTime(delivery.getLastAttemptTime());
                item.setUpdateTime(Instant.now());
                resendRepository.updateItem(item);
            });
        }
        recalculateTask(task, items, Instant.now());
        resendRepository.updateTask(task);
        return task;
    }

    private void recalculateTask(ResendTask task, List<ResendTaskItem> items, Instant now) {
        int total = items.size();
        int notResendable = 0;
        int success = 0;
        int sent = 0;
        int failed = 0;
        for (ResendTaskItem item : items) {
            if (!Boolean.TRUE.equals(item.getResendable()) || item.getStatus().equals(ResendItemStatus.NOT_RESENDABLE.name())) {
                notResendable++;
            } else if (item.getStatus().equals(ResendItemStatus.ACKED.name())) {
                success++;
            } else if (item.getStatus().equals(ResendItemStatus.SENT.name())
                    || item.getStatus().equals(ResendItemStatus.UNKNOWN.name())) {
                sent++;
            } else {
                failed++;
            }
        }
        int resendable = total - notResendable;
        task.setTotalCount(total);
        task.setNotResendableCount(notResendable);
        task.setSuccessCount(success);
        task.setSentCount(sent);
        task.setFailedCount(failed);
        if (total == 0 || resendable == 0) {
            task.setStatus(ResendTaskStatus.NO_RESENDABLE.name());
            if (task.getLastError() == null) {
                task.setLastError(notResendable > 0 ? "全部报文/目标不可补，详见明细原因" : "无可补报内容");
            }
        } else if (success == resendable) {
            task.setStatus(ResendTaskStatus.COMPLETED.name());
        } else if (success > 0) {
            task.setStatus(ResendTaskStatus.PARTIAL_SUCCESS.name());
        } else {
            task.setStatus(ResendTaskStatus.FAILED.name());
            if (task.getLastError() == null) {
                task.setLastError(sent > 0 ? "内部发送/未知状态未获平台确认，不计为平台已接收"
                        : "补报投递失败/未获平台确认");
            }
        }
        task.setFinishedAt(now);
        task.setUpdateTime(now);
    }

    private ResendTaskItem notResendableItem(String taskId, String messageId, String targetId, String reason) {
        Instant now = Instant.now();
        return ResendTaskItem.builder()
                .taskId(taskId)
                .messageId(messageId)
                .targetId(targetId)
                .resendable(false)
                .notResendableReason(reason)
                .status(ResendItemStatus.NOT_RESENDABLE.name())
                .attempts(0)
                .createTime(now)
                .updateTime(now)
                .build();
    }

    private String mapDeliveryStatus(String status) {
        if (status == null) return ResendItemStatus.FAILED.name();
        if (DeliveryStatus.ACKED.name().equals(status)) return ResendItemStatus.ACKED.name();
        if (DeliveryStatus.SENT.name().equals(status)) return ResendItemStatus.SENT.name();
        if (DeliveryStatus.REJECTED.name().equals(status)) return ResendItemStatus.REJECTED.name();
        if (DeliveryStatus.UNKNOWN.name().equals(status)) return ResendItemStatus.UNKNOWN.name();
        return ResendItemStatus.FAILED.name();
    }

    private void validateCommand(ResendTaskCommand command) {
        if (command == null || !StringUtils.hasText(command.getVin())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "vin 不能为空");
        }
        if (!StringUtils.hasText(command.getReason())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "reason 不能为空");
        }
        boolean hasIds = command.getMessageIds() != null && !command.getMessageIds().isEmpty();
        boolean hasRange = command.getStartTime() != null && command.getEndTime() != null;
        if (!hasIds && !hasRange) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "messageIds 与 startTime/endTime 至少提供一组完整值");
        }
        if (command.getStartTime() != null && command.getEndTime() != null
                && command.getStartTime().isAfter(command.getEndTime())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "startTime 不能晚于 endTime");
        }
    }

    private Map<String, Object> summary(ResendTask task) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("taskId", task.getTaskId());
        map.put("vin", task.getVin());
        map.put("status", task.getStatus());
        map.put("totalCount", task.getTotalCount());
        map.put("successCount", task.getSuccessCount());
        map.put("failedCount", task.getFailedCount());
        map.put("sentCount", task.getSentCount());
        map.put("notResendableCount", task.getNotResendableCount());
        map.put("reason", task.getReason());
        return map;
    }
}
