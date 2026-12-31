package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AlarmType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringSample;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.InfoItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.AlarmRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.MonitoringPolicy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 报警与下高压监测：维护事件发生/持续/解除、前后数据、关联报文与转发确认；
 * 转发状态与人工处理分离；普通实时车况刷新不替代报警事件记录。
 */
@Service
@RequiredArgsConstructor
public class AlarmService {

    private final AlarmRepository alarmRepository;
    private final MessageRepository messageRepository;

    public List<AlarmEvent> processMessage(GbMessage message, GbPacket packet, String beforeSnapshotJson) {
        List<AlarmEvent> changed = new ArrayList<>();
        if (message == null || packet == null) {
            return changed;
        }
        Instant sampleTime = packet.getSamplingTime() != null ? packet.getSamplingTime() : message.getReceiveTime();
        if (sampleTime == null) {
            sampleTime = Instant.now();
        }
        String afterSnapshot = JsonUtils.toJson(packet.getDerivedFields());
        if (!MonitoringPolicy.hasAlarmItem(packet)) {
            return changed;
        }
        // 报警前 30s 数据按历史时间窗 occurredTime-30s ~ occurredTime 查询 rsms_message（不取最近一条 derivedJson）
        String beforeWindowJson = buildBeforeWindowJson(message.getVin(), sampleTime);
        InfoItem alarmItem = MonitoringPolicy.alarmItem(packet);
        int level = MonitoringPolicy.effectiveAlarmLevel(packet);
        boolean thermal = MonitoringPolicy.thermalEvent(packet);
        Object flagsRaw = alarmItem.getRawFields().get("generalAlarmFlags");
        long flags = flagsRaw instanceof Number n ? n.longValue() : 0L;
        Object activeBits = alarmItem.getDerivedFields().get("generalAlarmFlags");
        Object faultCodes = collectFaultCodes(alarmItem);
        String messageId = message.getMessageId();
        String vin = message.getVin();

        List<AlarmEvent> openEvents = alarmRepository.listOpenByVin(vin);
        if (level <= 0 && flags == 0L && isEmptyFaults(faultCodes)) {
            for (AlarmEvent open : openEvents) {
                closeAlarm(open, sampleTime, afterSnapshot, messageId);
                changed.add(open);
            }
            return changed;
        }
        // 关闭不再持续的更高等级/热事件/通用报警事件
        for (AlarmEvent open : openEvents) {
            if (level > 0 && "HIGHEST_LEVEL".equals(open.getAlarmType())
                    && open.getLevel() != null && open.getLevel() > level) {
                closeAlarm(open, sampleTime, afterSnapshot, messageId);
                changed.add(open);
            }
            if (open.getAlarmType().equals(AlarmType.THERMAL_EVENT.name()) && !thermal) {
                closeAlarm(open, sampleTime, afterSnapshot, messageId);
                changed.add(open);
            }
            if (open.getAlarmType().equals(AlarmType.GENERAL_FLAG.name()) && flags == 0L) {
                closeAlarm(open, sampleTime, afterSnapshot, messageId);
                changed.add(open);
            }
            if (open.getAlarmType().equals(AlarmType.FAULT_LIST.name()) && isEmptyFaults(faultCodes)) {
                closeAlarm(open, sampleTime, afterSnapshot, messageId);
                changed.add(open);
            }
        }
        if (level > 0) {
            String type = thermal ? AlarmType.THERMAL_EVENT.name() : AlarmType.HIGHEST_LEVEL.name();
            AlarmEvent event = upsertAlarm(vin, type, level, sampleTime, beforeWindowJson, afterSnapshot,
                    messageId, flags, activeBits, thermal ? null : faultCodes, packet, message.getTraceId());
            changed.add(event);
        }
        if (flags != 0L) {
            AlarmEvent general = upsertAlarm(vin, AlarmType.GENERAL_FLAG.name(), Math.max(1, level), sampleTime,
                    beforeWindowJson, afterSnapshot, messageId, flags, activeBits, faultCodes, packet,
                    message.getTraceId());
            changed.add(general);
        }
        if (!isEmptyFaults(faultCodes)) {
            AlarmEvent fault = upsertAlarm(vin, AlarmType.FAULT_LIST.name(), Math.max(1, level), sampleTime,
                    beforeWindowJson, afterSnapshot, messageId, flags, activeBits, faultCodes, packet,
                    message.getTraceId());
            changed.add(fault);
        }
        return changed;
    }

    private String buildBeforeWindowJson(String vin, Instant occurredTime) {
        if (messageRepository == null || vin == null || occurredTime == null) {
            return "[]";
        }
        List<GbMessage> prior = messageRepository.listByVinAndSamplingRange(vin,
                occurredTime.minusSeconds(MonitoringPolicy.PRE_ALARM_SECONDS), occurredTime);
        List<Map<String, Object>> rows = new ArrayList<>();
        if (prior != null) {
            for (GbMessage m : prior) {
                if (m == null || m.getSamplingTime() == null) continue;
                if (m.getSamplingTime().isBefore(occurredTime.minusSeconds(MonitoringPolicy.PRE_ALARM_SECONDS))
                        || m.getSamplingTime().isAfter(occurredTime)) continue;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("messageId", m.getMessageId());
                row.put("samplingTime", m.getSamplingTime());
                row.put("receiveTime", m.getReceiveTime());
                row.put("messageType", m.getMessageType());
                row.put("protocolVersion", m.getProtocolVersion());
                row.put("derivedFields", JsonUtils.parseObject(m.getDerivedFieldsJson()));
                row.put("rawFields", JsonUtils.parseObject(m.getRawFieldsJson()));
                rows.add(row);
            }
        }
        return JsonUtils.toJson(rows);
    }

    private AlarmEvent upsertAlarm(String vin, String type, int level, Instant sampleTime, String beforeJson,
                                   String afterJson, String messageId, long flags, Object activeBits,
                                   Object faultCodes, GbPacket packet, String traceId) {
        AlarmEvent existing = alarmRepository.findOpenByVinAndTypeAndLevel(vin, type, level).orElse(null);
        if (existing == null) {
            AlarmEvent event = AlarmEvent.builder()
                    .alarmId(IdGenerator.next("ALM"))
                    .vin(vin)
                    .alarmType(type)
                    .level(level)
                    .generalFlags(flags)
                    .faultyBits(JsonUtils.toJson(activeBits))
                    .faultCodes(faultCodes == null ? null : JsonUtils.toJson(faultCodes))
                    .status("OPEN")
                    .occurredTime(sampleTime)
                    .lastSeenTime(sampleTime)
                    .beforeDataJson(beforeJson == null ? "{}" : beforeJson)
                    .afterDataJson(afterJson)
                    .messageId(messageId)
                    .relatedMessageIds(JsonUtils.toJson(List.of(messageId)))
                    .deliveryStatus("PENDING")
                    .handled(false)
                    .rawAlarmJson(JsonUtils.toJson(packet.getDerivedFields()))
                    .traceId(traceId)
                    .createTime(Instant.now())
                    .updateTime(Instant.now())
                    .build();
            alarmRepository.insertAlarm(event);
            return event;
        }
        existing.setLastSeenTime(sampleTime);
        existing.setAfterDataJson(afterJson);
        existing.setGeneralFlags(flags);
        existing.setFaultyBits(JsonUtils.toJson(activeBits));
        if (faultCodes != null) {
            existing.setFaultCodes(JsonUtils.toJson(faultCodes));
        }
        existing.setRelatedMessageIds(appendMessageId(existing.getRelatedMessageIds(), messageId));
        existing.setUpdateTime(Instant.now());
        alarmRepository.updateAlarm(existing);
        return existing;
    }

    private void closeAlarm(AlarmEvent open, Instant clearTime, String afterJson, String messageId) {
        open.setStatus("CLEARED");
        open.setClearedTime(clearTime);
        open.setLastSeenTime(clearTime);
        open.setAfterDataJson(afterJson);
        open.setRelatedMessageIds(appendMessageId(open.getRelatedMessageIds(), messageId));
        open.setUpdateTime(Instant.now());
        alarmRepository.updateAlarm(open);
    }

    @SuppressWarnings("unchecked")
    private String appendMessageId(String relatedJson, String messageId) {
        List<String> ids = new ArrayList<>();
        if (StringUtils.hasText(relatedJson)) {
            Object parsed = JsonUtils.parseObject(relatedJson);
            if (parsed instanceof List<?> list) {
                for (Object o : list) ids.add(String.valueOf(o));
            }
        }
        if (!ids.contains(messageId)) ids.add(messageId);
        return JsonUtils.toJson(ids);
    }

    private Object collectFaultCodes(InfoItem alarmItem) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : List.of("batteryFaultCodes", "motorFaultCodes", "engineFaultCodes", "otherFaultCodes",
                "generalAlarmFaultLevels")) {
            Object value = alarmItem.getRawFields().get(key);
            if (value instanceof List<?> list && !list.isEmpty()) {
                result.put(key, value);
            }
        }
        return result.isEmpty() ? null : result;
    }

    private boolean isEmptyFaults(Object faultCodes) {
        return faultCodes == null || (faultCodes instanceof Map<?, ?> map && map.isEmpty());
    }

    /**
     * 报警转发/确认状态更新：只更新回执相关字段，不改变报警事实、发生/解除时间与人工处理。
     */
    public void applyDeliveryStatus(String messageId, List<TargetDelivery> deliveries) {
        if (!StringUtils.hasText(messageId) || deliveries == null || deliveries.isEmpty()) {
            return;
        }
        List<AlarmEvent> alarms = alarmRepository.listByMessageId(messageId);
        if (alarms.isEmpty()) return;
        boolean anyAcked = false;
        boolean anySent = false;
        boolean anyUnknown = false;
        Instant ackTime = null;
        for (TargetDelivery d : deliveries) {
            if ("ACKED".equals(d.getStatus())) {
                anyAcked = true;
                if (d.getAckTime() != null && (ackTime == null || d.getAckTime().isAfter(ackTime))) {
                    ackTime = d.getAckTime();
                }
            } else if ("SENT".equals(d.getStatus())) {
                anySent = true;
            } else if ("UNKNOWN".equals(d.getStatus())) {
                anyUnknown = true;
            }
        }
        String deliveryStatus = anyAcked ? "ACKED" : anySent ? "SENT" : anyUnknown ? "UNKNOWN" : "FAILED";
        for (AlarmEvent alarm : alarms) {
            alarm.setDeliveryStatus(deliveryStatus);
            alarm.setAckStatus(anyAcked ? "ACKED" : deliveryStatus);
            if (anyAcked) {
                alarm.setAckTime(ackTime);
            }
            alarm.setUpdateTime(Instant.now());
            alarmRepository.updateAlarm(alarm);
        }
    }

    public List<MonitoringWindow> processMonitoring(GbMessage message, GbPacket packet) {
        return processMonitoring(message, packet, null);
    }

    /**
     * @param explicitPowerDownSignal 显式下高压事件/信号（协议 5.2.4 无显式字段，禁止从 vehicleStatus/chargingStatus 猜测）
     */
    public List<MonitoringWindow> processMonitoring(GbMessage message, GbPacket packet,
                                                    Boolean explicitPowerDownSignal) {
        List<MonitoringWindow> changed = new ArrayList<>();
        if (message == null || packet == null || packet.getSamplingTime() == null || message.getVin() == null) {
            return changed;
        }
        Instant sampleTime = packet.getSamplingTime();
        String vin = message.getVin();
        boolean batteryData = MonitoringPolicy.hasBatteryVoltageOrTemperature(packet);
        int alarmLevel = MonitoringPolicy.effectiveAlarmLevel(packet);

        MonitoringWindow lowVoltage = alarmRepository.findOpenWindow(vin, "LOW_VOLTAGE_1H").orElse(null);
        if (MonitoringPolicy.isPowerDown(explicitPowerDownSignal) && lowVoltage == null) {
            lowVoltage = MonitoringWindow.builder()
                    .windowId(IdGenerator.next("MW"))
                    .vin(vin)
                    .kind("LOW_VOLTAGE_1H")
                    .startTime(sampleTime)
                    .endTime(sampleTime.plusSeconds(MonitoringPolicy.LOW_VOLTAGE_WINDOW_SECONDS))
                    .samplingIntervalMs(MonitoringPolicy.SAMPLING_INTERVAL_MS)
                    .requiredSampleCount(1)
                    .actualSampleCount(0)
                    .coverageSatisfied(false)
                    .status("OPEN")
                    .messageIds(JsonUtils.toJson(List.of(message.getMessageId())))
                    .triggeredByMessageId(message.getMessageId())
                    .createTime(Instant.now())
                    .updateTime(Instant.now())
                    .build();
            alarmRepository.insertWindow(lowVoltage);
            changed.add(lowVoltage);
        }
        if (lowVoltage != null) {
            if (sampleTime.isAfter(lowVoltage.getEndTime())) {
                closeWindow(lowVoltage);
                changed.add(lowVoltage);
                lowVoltage = null;
            } else {
                long interval = MonitoringPolicy.intervalMs(lowVoltage.getLastSampleTime(), sampleTime);
                MonitoringSample sample = MonitoringSample.builder()
                        .windowId(lowVoltage.getWindowId())
                        .vin(vin)
                        .messageId(message.getMessageId())
                        .samplingTime(sampleTime)
                        .intervalMs(interval < 0 ? null : interval)
                        .batteryDataJson(batteryData ? extractBatteryData(packet) : null)
                        .temperatureDataJson(batteryData ? extractTemperatureData(packet) : null)
                        .alarmLevel(alarmLevel)
                        .createTime(Instant.now())
                        .build();
                alarmRepository.insertSample(sample);
                lowVoltage.setActualSampleCount((lowVoltage.getActualSampleCount() == null ? 0 : lowVoltage.getActualSampleCount()) + 1);
                if (lowVoltage.getFirstSampleTime() == null || sampleTime.isBefore(lowVoltage.getFirstSampleTime())) {
                    lowVoltage.setFirstSampleTime(sampleTime);
                }
                lowVoltage.setLastSampleTime(sampleTime);
                if (MonitoringPolicy.lowVoltageFinalWindowCovered(lowVoltage.getStartTime(), sampleTime, batteryData)) {
                    lowVoltage.setCoverageSatisfied(true);
                }
                lowVoltage.setMessageIds(appendMessageId(lowVoltage.getMessageIds(), message.getMessageId()));
                lowVoltage.setUpdateTime(Instant.now());
                alarmRepository.updateWindow(lowVoltage);
                changed.add(lowVoltage);
            }
        }

        MonitoringWindow alarmWindow = alarmRepository.findOpenWindow(vin, "ALARM_3_4").orElse(null);
        MonitoringWindow lowVoltageAlarmWindow = alarmRepository.findOpenWindow(vin, "ALARM_3_4_LOW_VOLTAGE").orElse(null);
        if (alarmLevel >= 3) {
            if (lowVoltageAlarmWindow == null && lowVoltage != null) {
                Instant faultTime = lowVoltage.getFirstSampleTime() != null
                        ? lowVoltage.getFirstSampleTime() : lowVoltage.getStartTime();
                lowVoltageAlarmWindow = MonitoringWindow.builder()
                        .windowId(IdGenerator.next("MW"))
                        .vin(vin)
                        .kind("ALARM_3_4_LOW_VOLTAGE")
                        .alarmEventId(null)
                        .startTime(faultTime)
                        .endTime(faultTime.plusSeconds(MonitoringPolicy.POST_ALARM_LOW_VOLTAGE_SECONDS))
                        .samplingIntervalMs(MonitoringPolicy.SAMPLING_INTERVAL_MS)
                        .requiredSampleCount(1)
                        .actualSampleCount(0)
                        .coverageSatisfied(false)
                        .status("OPEN")
                        .messageIds(JsonUtils.toJson(List.of(message.getMessageId())))
                        .triggeredByMessageId(message.getMessageId())
                        .createTime(Instant.now())
                        .updateTime(Instant.now())
                        .build();
                alarmRepository.insertWindow(lowVoltageAlarmWindow);
                changed.add(lowVoltageAlarmWindow);
            } else if (alarmWindow == null && lowVoltage == null) {
                alarmWindow = MonitoringWindow.builder()
                        .windowId(IdGenerator.next("MW"))
                        .vin(vin)
                        .kind("ALARM_3_4")
                        .startTime(sampleTime.minusSeconds(MonitoringPolicy.PRE_ALARM_SECONDS))
                        .endTime(sampleTime)
                        .samplingIntervalMs(MonitoringPolicy.SAMPLING_INTERVAL_MS)
                        .requiredSampleCount(1)
                        .actualSampleCount(0)
                        .coverageSatisfied(false)
                        .status("OPEN")
                        .messageIds(JsonUtils.toJson(List.of(message.getMessageId())))
                        .triggeredByMessageId(message.getMessageId())
                        .createTime(Instant.now())
                        .updateTime(Instant.now())
                        .build();
                alarmRepository.insertWindow(alarmWindow);
                changed.add(alarmWindow);
            }
            if (lowVoltageAlarmWindow != null) {
                recordSampleAndUpdate(lowVoltageAlarmWindow, message, packet, sampleTime, batteryData, alarmLevel);
                if (!sampleTime.isBefore(lowVoltageAlarmWindow.getEndTime())) {
                    closeWindow(lowVoltageAlarmWindow);
                    changed.add(lowVoltageAlarmWindow);
                } else {
                    changed.add(lowVoltageAlarmWindow);
                }
                if (alarmWindow != null) {
                    recordSampleAndUpdate(alarmWindow, message, packet, sampleTime, batteryData, alarmLevel);
                    alarmWindow.setEndTime(sampleTime);
                    changed.add(alarmWindow);
                }
            } else if (alarmWindow != null) {
                recordSampleAndUpdate(alarmWindow, message, packet, sampleTime, batteryData, alarmLevel);
                if (sampleTime.isAfter(alarmWindow.getEndTime())) {
                    alarmWindow.setEndTime(sampleTime);
                }
                changed.add(alarmWindow);
            }
        } else {
            if (lowVoltageAlarmWindow != null) {
                closeWindow(lowVoltageAlarmWindow);
                changed.add(lowVoltageAlarmWindow);
            }
            if (alarmWindow != null) {
                if ("ALARM_3_4".equals(alarmWindow.getKind())) {
                    alarmWindow.setEndTime(sampleTime);
                }
                closeWindow(alarmWindow);
                changed.add(alarmWindow);
            }
        }
        return changed;
    }

    private void recordSampleAndUpdate(MonitoringWindow window, GbMessage message, GbPacket packet,
                                       Instant sampleTime, boolean batteryData, int alarmLevel) {
        long interval = MonitoringPolicy.intervalMs(window.getLastSampleTime(), sampleTime);
        MonitoringSample sample = MonitoringSample.builder()
                .windowId(window.getWindowId())
                .vin(message.getVin())
                .messageId(message.getMessageId())
                .samplingTime(sampleTime)
                .intervalMs(interval < 0 ? null : interval)
                .batteryDataJson(batteryData ? extractBatteryData(packet) : null)
                .temperatureDataJson(batteryData ? extractTemperatureData(packet) : null)
                .alarmLevel(alarmLevel)
                .createTime(Instant.now())
                .build();
        alarmRepository.insertSample(sample);
        window.setActualSampleCount((window.getActualSampleCount() == null ? 0 : window.getActualSampleCount()) + 1);
        if (window.getFirstSampleTime() == null || sampleTime.isBefore(window.getFirstSampleTime())) {
            window.setFirstSampleTime(sampleTime);
        }
        if (window.getLastSampleTime() == null || !sampleTime.isBefore(window.getLastSampleTime())) {
            window.setLastSampleTime(sampleTime);
        }
        if ("ALARM_3_4".equals(window.getKind()) && sampleTime.isAfter(window.getEndTime())) {
            window.setEndTime(sampleTime);
        }
        boolean intervalOk = interval < 0 || interval <= MonitoringPolicy.SAMPLING_INTERVAL_MS;
        window.setCoverageSatisfied(Boolean.TRUE.equals(window.getCoverageSatisfied()) || intervalOk);
        window.setMessageIds(appendMessageId(window.getMessageIds(), message.getMessageId()));
        window.setUpdateTime(Instant.now());
        alarmRepository.updateWindow(window);
    }

    private void closeWindow(MonitoringWindow window) {
        window.setStatus("CLOSED");
        window.setUpdateTime(Instant.now());
        alarmRepository.updateWindow(window);
    }

    private String extractBatteryData(GbPacket packet) {
        List<Object> data = new ArrayList<>();
        for (InfoItem item : packet.getInfoItems()) {
            if (item.getTypeCode() == 0x07 || item.getTypeCode() == 0x08) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("typeCode", item.getTypeCode());
                map.put("typeName", item.getTypeName());
                map.put("raw", item.getRawFields());
                map.put("derived", item.getDerivedFields());
                data.add(map);
            }
        }
        return data.isEmpty() ? null : JsonUtils.toJson(data);
    }

    private String extractTemperatureData(GbPacket packet) {
        List<Object> data = new ArrayList<>();
        for (InfoItem item : packet.getInfoItems()) {
            if (item.getTypeCode() == 0x08 || item.getTypeCode() == 0x09) {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("typeCode", item.getTypeCode());
                map.put("typeName", item.getTypeName());
                map.put("raw", item.getRawFields());
                map.put("derived", item.getDerivedFields());
                data.add(map);
            }
        }
        return data.isEmpty() ? null : JsonUtils.toJson(data);
    }
}
