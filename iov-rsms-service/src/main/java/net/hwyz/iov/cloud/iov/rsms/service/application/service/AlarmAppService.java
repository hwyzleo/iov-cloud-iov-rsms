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
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 国标报警历史查询/详情/人工处理/导出（人工处理不改变原始报警事实/监管回执）。
 */
@Service
@RequiredArgsConstructor
public class AlarmAppService {

    private final AlarmRepository alarmRepository;
    private final MessageRepository messageRepository;
    private final DeliveryRepository deliveryRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final AuditService auditService;
    private final OpsProperties opsProperties;

    public PageSlice<AlarmEvent> list(AlarmQuery query) {
        validateTimeRange(query);
        return alarmRepository.pageAlarms(query);
    }

    public AlarmDetail detail(String alarmId) {
        AlarmEvent alarm = alarmRepository.findByAlarmId(alarmId)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "报警事件不存在: " + alarmId));
        Set<String> messageIds = new LinkedHashSet<>();
        if (StringUtils.hasText(alarm.getMessageId())) messageIds.add(alarm.getMessageId());
        Object parsed = JsonUtils.parseObject(alarm.getRelatedMessageIds());
        if (parsed instanceof List<?> list) {
            for (Object o : list) messageIds.add(String.valueOf(o));
        }
        List<GbMessage> relatedMessages = messageRepository.listByIds(new ArrayList<>(messageIds));
        List<TargetDelivery> deliveries = deliveryRepository.listByMessageIds(new ArrayList<>(messageIds));
        for (TargetDelivery d : deliveries) {
            try {
                Long clientId = Long.parseLong(d.getTargetId());
                clientPlatformRepository.findById(clientId).ifPresent(client -> {
                    d.setClientPlatformId(client.getId());
                    d.setClientPlatformCode(client.getUniqueCode());
                    d.setUniqueCode(client.getUniqueCode());
                    d.setServerPlatformCode(client.getServerPlatformCode());
                    serverPlatformRepository.findByCode(client.getServerPlatformCode())
                            .ifPresent(server -> d.setServerPlatformName(server.getName()));
                });
            } catch (RuntimeException ignored) {
                // 旧 target_id 非 numeric
            }
        }
        return AlarmDetail.builder()
                .alarm(alarm)
                .handlings(alarmRepository.listHandlings(alarmId))
                .relatedMessages(relatedMessages)
                .monitoringWindows(alarmRepository.listWindowsByVin(alarm.getVin()))
                .deliveries(deliveries)
                .build();
    }

    public AlarmDetail handle(String alarmId, AlarmHandleCommand command, String operator) {
        if (command == null || command.getHandled() == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "handled 不能为空");
        }
        AlarmEvent alarm = alarmRepository.findByAlarmId(alarmId)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "报警事件不存在: " + alarmId));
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
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("filter", query);
        audit.put("count", records.size());
        auditService.success(operator, "ALARM_EXPORT", "ALARM", null, null, audit);
        return records;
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
