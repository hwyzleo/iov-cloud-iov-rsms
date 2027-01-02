package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.MessageDetail;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.MessageQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 国标消息历史查询/详情/导出（导出必审计）。
 */
@Service
@RequiredArgsConstructor
public class MessageAppService {

    private static final Comparator<TargetDelivery> DELIVERY_ORDER = Comparator
            .comparing(TargetDelivery::getCreateTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(TargetDelivery::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final MessageRepository messageRepository;
    private final DeliveryRepository deliveryRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final ResendRepository resendRepository;
    private final AuditService auditService;
    private final OpsProperties opsProperties;

    public PageSlice<GbMessage> list(MessageQuery query) {
        validateTimeRange(query);
        PageSlice<GbMessage> page = messageRepository.pageMessages(query);
        if (page != null) {
            attachDeliveries(page.getRecords());
        }
        return page;
    }

    public MessageDetail detail(String id) {
        GbMessage message = messageRepository.findByIdOrMessageId(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "报文不存在: " + id));
        List<ResendTaskItem> items = resendRepository.listItemsByMessageId(message.getMessageId());
        Set<String> taskIds = new LinkedHashSet<>();
        for (ResendTaskItem item : items) {
            if (item.getTaskId() != null) taskIds.add(item.getTaskId());
        }
        List<ResendTask> tasks = new ArrayList<>();
        for (String taskId : taskIds) {
            resendRepository.findByTaskId(taskId).ifPresent(tasks::add);
        }
        attachDeliveries(List.of(message));
        List<TargetDelivery> deliveries = message.getDeliveries() == null
                ? new ArrayList<>() : message.getDeliveries();
        return MessageDetail.builder()
                .message(message)
                .anomalies(messageRepository.listAnomaliesByMessageId(message.getMessageId()))
                .deliveries(deliveries)
                .resendTasks(tasks)
                .build();
    }

    public List<GbMessage> export(MessageQuery query, String operator) {
        validateTimeRange(query);
        List<GbMessage> records = messageRepository.listMessages(query);
        if (records.size() > opsProperties.getExportMaxRows()) {
            records = new ArrayList<>(records.subList(0, opsProperties.getExportMaxRows()));
        }
        attachDeliveries(records);
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("filter", query);
        audit.put("count", records.size());
        auditService.success(operator, "MESSAGE_EXPORT", "MESSAGE", null, null, audit);
        return records;
    }

    /**
     * 批量为消息装配投递信息：一次批量查询 deliveries，一次批量回填客户端平台，一次查询服务端平台字典。
     * 无投递消息回填空列表，避免列表/导出/详情逐条查询与逐条目标回查。
     */
    public void attachDeliveries(List<GbMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        Set<String> messageIds = new LinkedHashSet<>();
        for (GbMessage message : messages) {
            if (message != null && message.getMessageId() != null && !message.getMessageId().isBlank()) {
                messageIds.add(message.getMessageId());
            }
        }
        if (messageIds.isEmpty()) {
            for (GbMessage message : messages) {
                if (message != null) {
                    message.setDeliveries(new ArrayList<>());
                }
            }
            return;
        }
        List<TargetDelivery> allDeliveries = deliveryRepository.listByMessageIds(new ArrayList<>(messageIds));
        Map<String, List<TargetDelivery>> grouped = new LinkedHashMap<>();
        if (allDeliveries != null) {
            for (TargetDelivery delivery : allDeliveries) {
                if (delivery == null || delivery.getMessageId() == null
                        || !messageIds.contains(delivery.getMessageId())) {
                    continue;
                }
                grouped.computeIfAbsent(delivery.getMessageId(), key -> new ArrayList<>()).add(delivery);
            }
        }
        for (List<TargetDelivery> deliveries : grouped.values()) {
            deliveries.sort(DELIVERY_ORDER);
        }
        enrichDeliveries(grouped.values().stream().flatMap(List::stream).toList());
        for (GbMessage message : messages) {
            if (message == null) {
                continue;
            }
            List<TargetDelivery> deliveries = message.getMessageId() == null
                    ? null : grouped.get(message.getMessageId());
            message.setDeliveries(deliveries == null ? new ArrayList<>() : deliveries);
        }
    }

    private void enrichDeliveries(Collection<TargetDelivery> deliveries) {
        if (deliveries == null || deliveries.isEmpty()) {
            return;
        }
        Set<Long> clientPlatformIds = new LinkedHashSet<>();
        for (TargetDelivery delivery : deliveries) {
            Long clientPlatformId = resolveClientPlatformId(delivery);
            if (clientPlatformId != null) {
                clientPlatformIds.add(clientPlatformId);
            }
        }
        Map<Long, ClientPlatform> clientMap = new LinkedHashMap<>();
        if (!clientPlatformIds.isEmpty()) {
            List<ClientPlatform> clients = clientPlatformRepository.listByIds(clientPlatformIds);
            if (clients != null) {
                for (ClientPlatform client : clients) {
                    if (client != null && client.getId() != null) {
                        clientMap.put(client.getId(), client);
                    }
                }
            }
        }
        for (TargetDelivery delivery : deliveries) {
            Long clientPlatformId = resolveClientPlatformId(delivery);
            ClientPlatform client = clientPlatformId == null ? null : clientMap.get(clientPlatformId);
            if (client != null) {
                delivery.setClientPlatformId(client.getId());
                delivery.setClientPlatformCode(client.getUniqueCode());
                delivery.setUniqueCode(client.getUniqueCode());
                delivery.setServerPlatformCode(client.getServerPlatformCode());
            }
        }
        Set<String> serverPlatformCodes = new LinkedHashSet<>();
        for (TargetDelivery delivery : deliveries) {
            if (delivery.getServerPlatformCode() != null && !delivery.getServerPlatformCode().isBlank()) {
                serverPlatformCodes.add(delivery.getServerPlatformCode());
            }
        }
        if (serverPlatformCodes.isEmpty()) {
            return;
        }
        Map<String, ServerPlatform> serverMap = new LinkedHashMap<>();
        List<ServerPlatform> servers = serverPlatformRepository.list(new ServerPlatformQuery());
        if (servers != null) {
            for (ServerPlatform server : servers) {
                if (server != null && server.getCode() != null) {
                    serverMap.put(server.getCode(), server);
                }
            }
        }
        for (TargetDelivery delivery : deliveries) {
            if (delivery.getServerPlatformCode() == null) {
                continue;
            }
            ServerPlatform server = serverMap.get(delivery.getServerPlatformCode());
            if (server != null) {
                delivery.setServerPlatformName(server.getName());
            }
        }
    }

    private static Long resolveClientPlatformId(TargetDelivery delivery) {
        if (delivery == null) {
            return null;
        }
        if (delivery.getClientPlatformId() != null) {
            return delivery.getClientPlatformId();
        }
        String targetId = delivery.getTargetId();
        if (targetId == null || targetId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(targetId.trim());
        } catch (NumberFormatException ignored) {
            // 兼容非 numeric 旧 target_id
            return null;
        }
    }

    private void validateTimeRange(MessageQuery query) {
        if (query.getSamplingTimeStart() != null && query.getSamplingTimeEnd() != null
                && query.getSamplingTimeStart().isAfter(query.getSamplingTimeEnd())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "samplingTimeStart 不能晚于 samplingTimeEnd");
        }
    }
}
