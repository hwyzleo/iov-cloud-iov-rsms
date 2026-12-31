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
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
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

    private final MessageRepository messageRepository;
    private final DeliveryRepository deliveryRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final ResendRepository resendRepository;
    private final AuditService auditService;
    private final OpsProperties opsProperties;

    public PageSlice<GbMessage> list(MessageQuery query) {
        validateTimeRange(query);
        return messageRepository.pageMessages(query);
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
        List<TargetDelivery> deliveries = deliveryRepository.listByMessageId(message.getMessageId());
        for (TargetDelivery d : deliveries) {
            try {
                clientPlatformRepository.findById(Long.parseLong(d.getTargetId())).ifPresent(client -> {
                    d.setClientPlatformId(client.getId());
                    d.setClientPlatformCode(client.getUniqueCode());
                    d.setUniqueCode(client.getUniqueCode());
                    d.setServerPlatformCode(client.getServerPlatformCode());
                    serverPlatformRepository.findByCode(client.getServerPlatformCode())
                            .ifPresent(server -> d.setServerPlatformName(server.getName()));
                });
            } catch (RuntimeException ignored) {
                // 兼容非 numeric 旧 target_id
            }
        }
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
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("filter", query);
        audit.put("count", records.size());
        auditService.success(operator, "MESSAGE_EXPORT", "MESSAGE", null, null, audit);
        return records;
    }

    private void validateTimeRange(MessageQuery query) {
        if (query.getSamplingTimeStart() != null && query.getSamplingTimeEnd() != null
                && query.getSamplingTimeStart().isAfter(query.getSamplingTimeEnd())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "samplingTimeStart 不能晚于 samplingTimeEnd");
        }
    }
}
