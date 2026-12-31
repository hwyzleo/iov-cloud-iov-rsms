package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.IngestResult;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AnomalyType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.Sha256Utils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.ValidationIssue;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.MessageValidator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ParsedJsonBuilder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.RoutingService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ValidationOutcome;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 监管报文接收处理：解析→校验→原始/解析落库→异常队列→报警/监测→路由→逐目标投递。
 * 任何失败/异常均保留原始 bytes（或 envelope 原始 bytes 到异常队列），绝不静默丢弃/修改。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IngestionService {

    private final Gb32960Parser parser = new Gb32960Parser();
    private final MessageRepository messageRepository;
    private final VehicleRepository vehicleRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final MessageValidator validator;
    private final ParsedJsonBuilder parsedJsonBuilder;
    private final RoutingService routingService;
    private final DeliveryService deliveryService;
    private final AlarmService alarmService;
    private final VehicleDownlinkService vehicleDownlinkService;
    private final VehicleSessionService vehicleSessionService;

    public IngestResult ingestRaw(byte[] rawPacket, String traceId, String sourceMessageId,
                                  String deviceId, Instant receiveTime) {
        return ingestRaw(rawPacket, traceId, sourceMessageId, deviceId, receiveTime, null);
    }

    public IngestResult ingestRaw(byte[] rawPacket, String traceId, String sourceMessageId,
                                  String deviceId, Instant receiveTime, Boolean explicitPowerDownSignal) {
        Instant now = receiveTime == null ? Instant.now() : receiveTime;
        if (rawPacket == null) {
            rawPacket = new byte[0];
        }
        String rawHex = HexUtils.toHex(rawPacket);
        String dedupKey = Sha256Utils.sha256Hex(rawPacket);
        String effectiveTrace = StringUtils.hasText(traceId) ? traceId
                : (StringUtils.hasText(sourceMessageId) ? sourceMessageId : IdGenerator.next("TRC"));
        GbMessage existing = messageRepository.findByDedupKey(dedupKey).orElse(null);
        if (existing != null) {
            MessageAnomaly anomaly = anomaly(null, existing.getMessageId(), existing.getVin(),
                    existing.getProtocolVersion(), AnomalyType.DUPLICATE_MESSAGE.name(), "INFO", "DUPLICATE",
                    null, dedupKey, "重复报文幂等处理（按原始字节 SHA-256 去重），不新增/覆盖报文",
                    rawPacket, rawHex, effectiveTrace, "IGNORED_IDEMPOTENT", now);
            messageRepository.insertAnomaly(anomaly);
            if (!Boolean.TRUE.equals(existing.getDuplicateFlag())) {
                existing.setDuplicateFlag(true);
                existing.setUpdateTime(now);
                messageRepository.updateMessage(existing);
            }
            return IngestResult.builder().accepted(true).duplicate(true).message(existing)
                    .validationStatus(ValidationStatus.valueOf(existing.getValidationStatus()))
                    .errorCode(existing.getErrorCode()).errorMessage(existing.getErrorMessage())
                    .anomalies(List.of(anomaly)).build();
        }

        GbPacket packet;
        try {
            packet = parser.parse(rawPacket);
        } catch (RuntimeException e) {
            packet = new GbPacket();
            packet.setRawPacket(rawPacket);
            packet.setParseSuccess(false);
            packet.setErrorCode("PARSE_ERROR");
            packet.setErrorMessage(e.getMessage());
            packet.getIssues().add(new ValidationIssue("PARSE_ERROR", "ERROR", "PARSE_ERROR", null, null,
                    e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
        String vin = StringUtils.hasText(packet.getVin()) ? packet.getVin().trim() : null;
        VehicleAccess vehicle = vin == null ? null : vehicleRepository.findByVin(vin).orElse(null);
        ValidationOutcome outcome = validator.validate(packet, vehicle, now);
        List<ValidationIssue> issues = new ArrayList<>(outcome.getIssues());
        String messageId = IdGenerator.next("MSG");
        String messageType = packet.getVersion() != null ? packet.getMessageType() : null;
        String protocolVersion = packet.getVersion() == null ? null : packet.getVersion().getCode();

        boolean outOfOrder = false;
        boolean late = false;
        if (vehicle != null && packet.getSamplingTime() != null && messageType != null) {
            // 按 VIN + 消息类型 + 采样时间判定（同一采样时间不同消息类型互不冲突）
            GbMessage latestSameType = messageRepository.findLatestByVinAndType(vin, messageType).orElse(null);
            Instant baseline = latestSameType == null ? null : latestSameType.getSamplingTime();
            if (baseline != null) {
                if (packet.getSamplingTime().isBefore(baseline)) {
                    outOfOrder = true;
                    late = true;
                    String severity = CommandFlag.RESEND.getCode() == packet.getCommandFlag() ? "INFO" : "WARN";
                    issues.add(new ValidationIssue("OUT_OF_ORDER", severity, "OUT_OF_ORDER", "samplingTime",
                            packet.getSamplingTime().toString(),
                            "迟到/乱序报文（同类型采样时间早于最新采样时间），保留原始记录但不覆盖较新状态"));
                    if ("INFO".equals(severity)) {
                        issues.add(new ValidationIssue("LATE_MESSAGE", "INFO", "LATE_MESSAGE", "samplingTime",
                                packet.getSamplingTime().toString(), "补发迟到报文，不覆盖较新状态"));
                    }
                } else if (packet.getSamplingTime().equals(baseline)) {
                    outOfOrder = true;
                    issues.add(new ValidationIssue("SAME_SAMPLING_TIME_CONFLICT", "WARN", "SAME_SAMPLING_TIME_CONFLICT",
                            "samplingTime", packet.getSamplingTime().toString(),
                            "同一采样时间同类型不同内容报文，保留双方记录但不覆盖较新状态"));
                }
            }
        }
        ValidationStatus status = resolveStatus(issues);
        String errorCode = resolveErrorCode(issues);
        String errorMessage = resolveErrorMessage(issues);
        String sampleKey = (vin == null ? "" : vin) + "|" + (messageType == null ? "" : messageType)
                + "|" + (packet.getSamplingTime() == null ? "" : packet.getSamplingTime().toEpochMilli());

        GbMessage message = GbMessage.builder()
                .messageId(messageId)
                .vin(vin)
                .protocolVersion(protocolVersion)
                .commandFlag(packet.getVersion() != null ? packet.getCommandFlag() : null)
                .messageType(messageType)
                .ackFlag(packet.getVersion() != null ? packet.getAckFlag() : null)
                .encryptionMethod(packet.getVersion() != null ? packet.getEncryptionMethod() : null)
                .samplingTime(packet.getSamplingTime())
                .receiveTime(now)
                .rawPayload(rawPacket)
                .rawHex(rawHex)
                .payloadLength(rawPacket.length)
                .parsedJson(parsedJsonBuilder.parsedJson(packet, rawPacket))
                .rawFieldsJson(parsedJsonBuilder.rawFieldsJson(packet))
                .derivedFieldsJson(parsedJsonBuilder.derivedFieldsJson(packet))
                .rawVsDerivedJson(parsedJsonBuilder.rawVsDerivedJson(packet))
                .validationStatus(status.name())
                .errorCode(errorCode)
                .errorMessage(errorMessage)
                .duplicateFlag(false)
                .outOfOrderFlag(outOfOrder)
                .lateFlag(late)
                .traceId(effectiveTrace)
                .sourceMessageId(sourceMessageId)
                .deviceId(deviceId)
                .dedupKey(dedupKey)
                .sampleKey(sampleKey)
                .createTime(now)
                .updateTime(now)
                .build();
        messageRepository.insertMessage(message);

        List<MessageAnomaly> anomalies = new ArrayList<>();
        for (ValidationIssue issue : issues) {
            MessageAnomaly anomaly = anomaly(null, messageId, vin, protocolVersion, issue.getType(),
                    issue.getSeverity() == null ? "WARN" : issue.getSeverity(), issue.getErrorCode(),
                    issue.getFieldName(), issue.getRawValue(), issue.getDetail(), rawPacket, rawHex,
                    effectiveTrace, "OPEN", now);
            messageRepository.insertAnomaly(anomaly);
            anomalies.add(anomaly);
        }

        String beforeSnapshot = null;
        if (vehicle != null && StringUtils.hasText(vehicle.getLastMessageId())) {
            beforeSnapshot = messageRepository.findByMessageId(vehicle.getLastMessageId())
                    .map(GbMessage::getDerivedFieldsJson).orElse(null);
        }

        List<AlarmEvent> alarms = new ArrayList<>();
        List<MonitoringWindow> windows = new ArrayList<>();
        if (status != ValidationStatus.INVALID) {
            alarms = alarmService.processMessage(message, packet, beforeSnapshot);
            windows = alarmService.processMonitoring(message, packet, explicitPowerDownSignal);
        }

        List<TargetDelivery> deliveries = new ArrayList<>();
        if (status != ValidationStatus.INVALID && vehicle != null) {
            List<ClientPlatform> candidates = clientPlatformRepository.listAll();
            List<ServerPlatform> servers = serverPlatformRepository.list(new ServerPlatformQuery());
            List<VehicleTarget> associations = vehicleRepository.listTargetsByVin(vin);
            List<ClientPlatform> targets = routingService.selectTargets(message, vehicle, associations, candidates, servers);
            deliveries = deliveryService.deliverInitial(message, targets);
            if (!alarms.isEmpty()) {
                alarmService.applyDeliveryStatus(messageId, deliveries);
            }
        }

        if (vehicle != null) {
            Instant previousReceive = vehicle.getLastReceiveTime();
            vehicle.setLastReceiveTime(previousReceive == null || now.isAfter(previousReceive) ? now : previousReceive);
            if (status != ValidationStatus.INVALID && !outOfOrder && packet.getSamplingTime() != null
                    && (vehicle.getLastSamplingTime() == null
                    || !packet.getSamplingTime().isBefore(vehicle.getLastSamplingTime()))) {
                vehicle.setLastSamplingTime(packet.getSamplingTime());
                vehicle.setLastMessageId(messageId);
                vehicle.setLastReportStatus("ONLINE");
                vehicle.setAbnormalReason(null);
            } else if (status == ValidationStatus.INVALID && !outOfOrder) {
                // 非法报文不推进最新有效采样时间/最新报文，但记录异常状态与原因
                vehicle.setLastReportStatus("ABNORMAL");
                vehicle.setAbnormalReason(truncate(errorCode == null ? "报文校验失败" : errorCode + ": " + errorMessage, 500));
            }
            for (TargetDelivery delivery : deliveries) {
                if (delivery.getSentTime() != null && (vehicle.getLastForwardTime() == null
                        || delivery.getSentTime().isAfter(vehicle.getLastForwardTime()))) {
                    vehicle.setLastForwardTime(delivery.getSentTime());
                }
                if ("ACKED".equals(delivery.getStatus()) && delivery.getAckTime() != null
                        && (vehicle.getLastAckTime() == null || delivery.getAckTime().isAfter(vehicle.getLastAckTime()))) {
                    vehicle.setLastAckTime(delivery.getAckTime());
                }
            }
            vehicle.setUpdateTime(now);
            int expectedVersion = vehicle.getRowVersion() == null ? 0 : vehicle.getRowVersion();
            int updated = vehicleRepository.updateVehicle(vehicle, expectedVersion);
            if (updated == 0) {
                log.warn("车辆最近上报状态更新乐观锁冲突（保留报文记录）: vin={}, messageId={}", vin, messageId);
            }
        }

        if (vehicleSessionService != null && vin != null) {
            try {
                if (status == ValidationStatus.INVALID) {
                    vehicleSessionService.onFailure(vin, errorCode == null ? "报文校验失败" : errorCode);
                } else if (packet.getVersion() != null) {
                    int cmd = packet.getCommandFlag();
                    if (cmd == CommandFlag.VEHICLE_LOGIN.getCode()) {
                        vehicleSessionService.onLogin(vin, deviceId, effectiveTrace, messageId, now);
                    } else if (cmd == CommandFlag.VEHICLE_LOGOUT.getCode()) {
                        vehicleSessionService.onLogout(vin, deviceId, now);
                    } else if (cmd == CommandFlag.HEARTBEAT.getCode()) {
                        vehicleSessionService.onHeartbeat(vin, deviceId, now);
                    } else {
                        vehicleSessionService.onMessage(vin, messageType, messageId, deviceId, now);
                    }
                }
            } catch (RuntimeException e) {
                log.warn("车辆会话状态更新失败（保留报文处理结果）: vin={}, error={}", vin, e.getClass().getSimpleName());
            }
        }
        if (vehicleDownlinkService != null) {
            try {
                vehicleDownlinkService.handleVehicleUplinkMessage(message, packet,
                        status == ValidationStatus.INVALID ? errorCode : null);
            } catch (RuntimeException e) {
                log.warn("车辆上行应答/下行命令匹配失败: messageId={}, error={}", messageId, e.getClass().getSimpleName());
            }
        }

        return IngestResult.builder()
                .accepted(true)
                .duplicate(false)
                .message(message)
                .validationStatus(status)
                .errorCode(errorCode)
                .errorMessage(errorMessage)
                .anomalies(anomalies)
                .deliveries(deliveries)
                .alarms(alarms)
                .monitoringWindows(windows)
                .build();
    }

    public MessageAnomaly recordEnvelopeFailure(byte[] envelopeBytes, String detail, String traceId, Instant receiveTime) {
        Instant now = receiveTime == null ? Instant.now() : receiveTime;
        MessageAnomaly anomaly = anomaly(null, null, null, null, AnomalyType.ENVELOPE_INVALID.name(), "ERROR",
                "ENVELOPE_INVALID", null, null, detail, envelopeBytes, HexUtils.toHex(envelopeBytes),
                traceId, "OPEN", now);
        messageRepository.insertAnomaly(anomaly);
        return anomaly;
    }

    private ValidationStatus resolveStatus(List<ValidationIssue> issues) {
        boolean hasError = issues.stream().anyMatch(i -> "ERROR".equalsIgnoreCase(i.getSeverity()));
        if (hasError) return ValidationStatus.INVALID;
        boolean hasWarn = issues.stream().anyMatch(i -> "WARN".equalsIgnoreCase(i.getSeverity()));
        return hasWarn ? ValidationStatus.WARNING : ValidationStatus.VALID;
    }

    private String resolveErrorCode(List<ValidationIssue> issues) {
        return issues.stream().filter(i -> "ERROR".equalsIgnoreCase(i.getSeverity()))
                .map(i -> i.getErrorCode() != null ? i.getErrorCode() : i.getType())
                .findFirst().orElse(null);
    }

    private String resolveErrorMessage(List<ValidationIssue> issues) {
        return issues.stream().filter(i -> "ERROR".equalsIgnoreCase(i.getSeverity()))
                .map(ValidationIssue::getDetail).filter(StringUtils::hasText).findFirst().orElse(null);
    }

    private MessageAnomaly anomaly(String id, String messageId, String vin, String protocolVersion, String type,
                                   String severity, String errorCode, String fieldName, String rawValue,
                                   String detail, byte[] rawPayload, String rawHex, String traceId,
                                   String handlingStatus, Instant receiveTime) {
        return MessageAnomaly.builder()
                .anomalyId(id == null ? IdGenerator.next("ANM") : id)
                .messageId(messageId)
                .vin(vin)
                .protocolVersion(protocolVersion)
                .anomalyType(type)
                .severity(severity == null ? "WARN" : severity)
                .errorCode(errorCode)
                .fieldName(fieldName)
                .rawValue(rawValue == null ? null : truncate(rawValue, 500))
                .detail(detail == null ? null : truncate(detail, 1000))
                .rawPayload(rawPayload)
                .rawHex(rawHex)
                .traceId(traceId)
                .handlingStatus(handlingStatus)
                .receiveTime(receiveTime)
                .createTime(receiveTime)
                .build();
    }

    private String truncate(String text, int max) {
        if (text == null || text.length() <= max) return text;
        return text.substring(0, max);
    }
}
