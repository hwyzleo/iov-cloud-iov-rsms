package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.AlarmHandleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.AlarmDetail;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmHandling;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.AlarmRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.AlarmQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 国标报警历史查询/详情/人工处理/导出（人工处理不改变原始报警事实/监管回执）。
 */
@Service
@RequiredArgsConstructor
public class AlarmAppService {

    private static final Comparator<TargetDelivery> DELIVERY_ORDER = Comparator
            .comparing(TargetDelivery::getCreateTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(TargetDelivery::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private final AlarmRepository alarmRepository;
    private final MessageRepository messageRepository;
    private final DeliveryRepository deliveryRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final AuditService auditService;
    private final OpsProperties opsProperties;

    public PageSlice<AlarmEvent> list(AlarmQuery query) {
        validateTimeRange(query);
        PageSlice<AlarmEvent> page = alarmRepository.pageAlarms(query);
        if (page != null) {
            attachDeliveries(page.getRecords());
        }
        return page;
    }

    public AlarmDetail detail(String key) {
        AlarmEvent alarm = requireAlarm(key);
        String alarmId = alarm.getAlarmId();
        Set<String> messageIds = collectMessageIds(alarm);
        List<GbMessage> relatedMessages = messageRepository.listByIds(new ArrayList<>(messageIds));
        attachDeliveries(List.of(alarm));
        List<TargetDelivery> deliveries = alarm.getDeliveries() == null
                ? new ArrayList<>() : alarm.getDeliveries();
        return AlarmDetail.builder()
                .alarm(alarm)
                .handlings(alarmRepository.listHandlings(alarmId))
                .relatedMessages(relatedMessages)
                .monitoringWindows(alarmRepository.listWindowsByVin(alarm.getVin()))
                .deliveries(deliveries)
                .build();
    }

    public AlarmDetail handle(String key, AlarmHandleCommand command, String operator) {
        if (command == null || command.getHandled() == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "handled 不能为空");
        }
        AlarmEvent alarm = requireAlarm(key);
        String alarmId = alarm.getAlarmId();
        Instant now = Instant.now();
        AlarmEvent before = AlarmEvent.builder().build();
        org.springframework.beans.BeanUtils.copyProperties(alarm, before);
        AlarmHandling handling = AlarmHandling.builder()
                .alarmId(alarmId)
                .handled(command.getHandled())
                .note(command.getNote())
                .operator(operator)
                .handleTime(now)
                .createTime(now)
                .build();
        alarmRepository.insertHandling(handling);
        // 仅更新人工处理标记/时间；不改动 status/occurredTime/clearedTime/before/after/deliveryStatus/ack*
        alarm.setHandled(command.getHandled());
        alarm.setHandledTime(command.getHandled() ? now : null);
        alarm.setUpdateTime(now);
        alarmRepository.updateAlarm(alarm);
        auditService.success(operator, "ALARM_HANDLE", "ALARM", alarmId, before, alarm);
        return detail(alarmId);
    }

    public List<AlarmEvent> export(AlarmQuery query, String operator) {
        validateTimeRange(query);
        List<AlarmEvent> records = alarmRepository.listAlarms(query);
        if (records.size() > opsProperties.getExportMaxRows()) {
            records = new ArrayList<>(records.subList(0, opsProperties.getExportMaxRows()));
        }
        attachDeliveries(records);
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("filter", query);
        audit.put("count", records.size());
        auditService.success(operator, "ALARM_EXPORT", "ALARM", null, null, audit);
        return records;
    }

    /**
     * 批量为报警装配关联投递与目标显示字段：一次批量查询 deliveries，一次批量回填客户端平台，
     * 一次查询服务端平台字典；避免列表/导出/详情逐条查询与逐条目标回查。
     */
    public void attachDeliveries(List<AlarmEvent> alarms) {
        if (alarms == null || alarms.isEmpty()) {
            return;
        }
        Map<AlarmEvent, Set<String>> alarmMessageIds = new LinkedHashMap<>();
        Set<String> unionIds = new LinkedHashSet<>();
        for (AlarmEvent alarm : alarms) {
            if (alarm == null) {
                continue;
            }
            Set<String> messageIds = collectMessageIds(alarm);
            alarmMessageIds.put(alarm, messageIds);
            unionIds.addAll(messageIds);
        }
        if (unionIds.isEmpty()) {
            for (AlarmEvent alarm : alarms) {
                if (alarm != null) {
                    alarm.setDeliveries(new ArrayList<>());
                }
            }
            return;
        }
        List<TargetDelivery> allDeliveries = deliveryRepository.listByMessageIds(new ArrayList<>(unionIds));
        if (allDeliveries == null) {
            allDeliveries = List.of();
        }
        enrichDeliveries(allDeliveries);
        Map<String, List<TargetDelivery>> byMessageId = new LinkedHashMap<>();
        for (TargetDelivery delivery : allDeliveries) {
            if (delivery == null || delivery.getMessageId() == null) {
                continue;
            }
            byMessageId.computeIfAbsent(delivery.getMessageId(), ignored -> new ArrayList<>()).add(delivery);
        }
        for (Map.Entry<AlarmEvent, Set<String>> entry : alarmMessageIds.entrySet()) {
            List<TargetDelivery> deliveries = new ArrayList<>();
            for (String messageId : entry.getValue()) {
                List<TargetDelivery> matched = byMessageId.get(messageId);
                if (matched != null) {
                    deliveries.addAll(matched);
                }
            }
            deliveries.sort(DELIVERY_ORDER);
            entry.getKey().setDeliveries(deliveries);
        }
    }

    private AlarmEvent requireAlarm(String key) {
        String lookup = key == null ? null : key.trim();
        if (StringUtils.hasText(lookup)) {
            Optional<AlarmEvent> byAlarmId = alarmRepository.findByAlarmId(lookup);
            if (byAlarmId.isPresent()) {
                return byAlarmId.get();
            }
            if (lookup.matches("\\d+")) {
                try {
                    Optional<AlarmEvent> byId = alarmRepository.findById(Long.parseLong(lookup));
                    if (byId.isPresent()) {
                        return byId.get();
                    }
                } catch (NumberFormatException ignored) {
                    // 纯数字但超出 Long 范围，按不存在处理
                }
            }
        }
        throw new RsmsException(RsmsErrorCode.NOT_FOUND, "报警事件不存在: " + key);
    }

    private Set<String> collectMessageIds(AlarmEvent alarm) {
        Set<String> messageIds = new LinkedHashSet<>();
        if (alarm == null) {
            return messageIds;
        }
        if (StringUtils.hasText(alarm.getMessageId())) {
            messageIds.add(alarm.getMessageId());
        }
        Object parsed = JsonUtils.parseObject(alarm.getRelatedMessageIds());
        if (parsed instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    String id = String.valueOf(item);
                    if (StringUtils.hasText(id)) {
                        messageIds.add(id);
                    }
                }
            }
        }
        return messageIds;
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
            if (delivery == null) {
                continue;
            }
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
            if (delivery != null && StringUtils.hasText(delivery.getServerPlatformCode())) {
                serverPlatformCodes.add(delivery.getServerPlatformCode());
            }
        }
        if (serverPlatformCodes.isEmpty()) {
            return;
        }
        List<ServerPlatform> servers = serverPlatformRepository.list(new ServerPlatformQuery());
        Map<String, ServerPlatform> serverMap = new LinkedHashMap<>();
        if (servers != null) {
            for (ServerPlatform server : servers) {
                if (server != null && server.getCode() != null) {
                    serverMap.put(server.getCode(), server);
                }
            }
        }
        for (TargetDelivery delivery : deliveries) {
            if (delivery == null || delivery.getServerPlatformCode() == null) {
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
        if (!StringUtils.hasText(targetId)) {
            return null;
        }
        try {
            return Long.parseLong(targetId.trim());
        } catch (NumberFormatException ignored) {
            // 兼容非 numeric 旧 target_id
            return null;
        }
    }

    private void validateTimeRange(AlarmQuery query) {
        if (query.getOccurStart() != null && query.getOccurEnd() != null
                && query.getOccurStart().isAfter(query.getOccurEnd())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "occurStart 不能晚于 occurEnd");
        }
        if (query.getClearStart() != null && query.getClearEnd() != null
                && query.getClearStart().isAfter(query.getClearEnd())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "clearStart 不能晚于 clearEnd");
        }
    }
}
