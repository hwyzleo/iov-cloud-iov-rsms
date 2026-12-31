package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.FieldValue;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.InfoItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.ValidationIssue;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 报文校验：版本/长度/字段范围/时间合法性/身份及车辆准入/适用性/数据质量。
 * 校验失败或异常仅产生 issue，不修改/丢弃原始报文（由入库流程持久化到异常队列）。
 */
@Component
public class MessageValidator {

    private static final Pattern VIN_PATTERN = Pattern.compile("^[A-HJ-NPR-Z0-9]{17}$");
    private static final long TIME_DRIFT_TOLERANCE_SECONDS = 5L;

    public ValidationOutcome validate(GbPacket packet, VehicleAccess vehicle, Instant receiveTime) {
        List<ValidationIssue> issues = new ArrayList<>();
        if (packet != null) {
            issues.addAll(packet.getIssues());
        }
        if (packet == null) {
            issues.add(new ValidationIssue("PARSE_ERROR", "ERROR", "PARSE_ERROR", null, null, "解析结果为空"));
            return finish(issues);
        }
        if (!packet.isParseSuccess()) {
            boolean hasError = issues.stream().anyMatch(i -> "ERROR".equalsIgnoreCase(i.getSeverity()));
            if (!hasError) {
                issues.add(new ValidationIssue("PARSE_ERROR", "ERROR",
                        packet.getErrorCode() == null ? "PARSE_ERROR" : packet.getErrorCode(),
                        null, null, packet.getErrorMessage() == null ? "报文解析失败" : packet.getErrorMessage()));
            }
        }
        String vin = packet.getVin();
        if (!StringUtils.hasText(vin) || !VIN_PATTERN.matcher(vin).matches()) {
            issues.add(new ValidationIssue("VIN_INVALID", "ERROR", "INVALID_ARGUMENT", "vin", vin,
                    "VIN 缺失或不符合 GB16735 17 位格式"));
        }
        if (vehicle == null) {
            issues.add(new ValidationIssue("VIN_NOT_ADMITTED", "ERROR", "PERMISSION_DENIED", "vin", vin,
                    "车辆未纳入准入名单"));
        } else {
            if (!"APPROVED".equalsIgnoreCase(vehicle.getAccessStatus())) {
                issues.add(new ValidationIssue("ACCESS_DENIED", "ERROR", "PERMISSION_DENIED", "accessStatus",
                        vehicle.getAccessStatus(), "车辆准入状态非 APPROVED"));
            }
            Instant at = packet.getSamplingTime() != null ? packet.getSamplingTime() : receiveTime;
            if (vehicle.getEffectiveFrom() != null && at != null && at.isBefore(vehicle.getEffectiveFrom())) {
                issues.add(new ValidationIssue("ACCESS_DENIED", "ERROR", "PERMISSION_DENIED", "effectiveFrom",
                        vehicle.getEffectiveFrom().toString(), "报文采样时间早于准入生效时间"));
            }
            if (vehicle.getEffectiveTo() != null && at != null && at.isAfter(vehicle.getEffectiveTo())) {
                issues.add(new ValidationIssue("ACCESS_DENIED", "ERROR", "PERMISSION_DENIED", "effectiveTo",
                        vehicle.getEffectiveTo().toString(), "报文采样时间晚于准入失效时间"));
            }
            if (StringUtils.hasText(vehicle.getProtocolVersion()) && packet.getVersion() != null
                    && !vehicle.getProtocolVersion().equalsIgnoreCase(packet.getVersion().getCode())) {
                issues.add(new ValidationIssue("PROTOCOL_VERSION_NOT_ALLOWED", "WARN", "VERSION_UNSUPPORTED",
                        "protocolVersion", packet.getVersion().getCode(),
                        "报文版本与车辆准入协议版本 " + vehicle.getProtocolVersion() + " 不一致（历史报文保留原版本解释）"));
            }
        }
        boolean requiresSamplingTime = packet.getCommandFlag() >= 0x01 && packet.getCommandFlag() <= 0x06
                || packet.getCommandFlag() == 0x09 || packet.getCommandFlag() == 0x80
                || packet.getCommandFlag() == 0x81 || packet.getCommandFlag() == 0x82;
        if (requiresSamplingTime && packet.getSamplingTime() == null
                && issues.stream().noneMatch(i -> "TIME_INVALID".equals(i.getType()))) {
            issues.add(new ValidationIssue("MISSING_REQUIRED", "ERROR", "INVALID_ARGUMENT", "samplingTime", null,
                    "缺少/无法解析数据采集时间"));
        }
        if (packet.getVersion() == net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025
                && packet.getSamplingTime() != null && receiveTime != null
                && packet.getCommandFlag() != 0x03 && packet.getCommandFlag() != 0x04
                && packet.getCommandFlag() != 0x06) {
            long drift = Math.abs(Duration.between(packet.getSamplingTime(), receiveTime).getSeconds());
            if (drift > TIME_DRIFT_TOLERANCE_SECONDS) {
                issues.add(new ValidationIssue("TIME_DRIFT", "WARN", "TIME_DRIFT", "samplingTime",
                        String.valueOf(drift), "2025 采集时间与接收时间偏差 " + drift + "s 超过 ±5s"));
            }
        }
        scanFieldQuality(packet, issues);
        checkApplicability(packet, vehicle, issues);
        return finish(issues);
    }

    private void scanFieldQuality(GbPacket packet, List<ValidationIssue> issues) {
        for (var entry : packet.getFieldValues().entrySet()) {
            FieldValue value = entry.getValue();
            if (value == null || value.getQuality() == null) continue;
            switch (value.getQuality()) {
                case "ABNORMAL" -> issues.add(new ValidationIssue("ABNORMAL_VALUE", "WARN", "DATA_QUALITY",
                        entry.getKey(), rawText(value), "字段值为协议异常值(0xFE..)"));
                case "INVALID" -> issues.add(new ValidationIssue("INVALID_VALUE", "WARN", "DATA_QUALITY",
                        entry.getKey(), rawText(value), "字段值为协议无效值(0xFF..)"));
                case "OUT_OF_RANGE" -> issues.add(new ValidationIssue("FIELD_OUT_OF_RANGE", "ERROR", "INVALID_ARGUMENT",
                        entry.getKey(), rawText(value), "字段值超出协议有效范围"));
                default -> {
                }
            }
        }
        // 信息体内数组/嵌套字段若未在 packet.fieldValues（防御性遍历）
        for (InfoItem item : packet.getInfoItems()) {
            for (var entry : item.getFieldValues().entrySet()) {
                String flatKey = item.getTypeName() + (item.getIndex() > 1 ? "_" + item.getIndex() : "") + "." + entry.getKey();
                if (packet.getFieldValues().containsKey(flatKey)) continue;
                FieldValue value = entry.getValue();
                if (value != null && "OUT_OF_RANGE".equals(value.getQuality())) {
                    issues.add(new ValidationIssue("FIELD_OUT_OF_RANGE", "ERROR", "INVALID_ARGUMENT",
                            flatKey, rawText(value), "字段值超出协议有效范围"));
                }
            }
        }
    }

    private String rawText(FieldValue value) {
        if (value.getRawHex() != null) return value.getRawHex();
        return String.valueOf(value.getRaw());
    }

    private void checkApplicability(GbPacket packet, VehicleAccess vehicle, List<ValidationIssue> issues) {
        if (vehicle == null || !StringUtils.hasText(vehicle.getPowerType()) || packet.getInfoItems().isEmpty()) {
            return;
        }
        Set<Integer> types = new HashSet<>();
        for (InfoItem item : packet.getInfoItems()) {
            types.add(item.getTypeCode());
        }
        String power = vehicle.getPowerType().trim().toUpperCase(Locale.ROOT);
        if ("PURE_ELECTRIC".equals(power)) {
            if (types.contains(0x03)) {
                issues.add(new ValidationIssue("APPLICABILITY", "WARN", "INVALID_ARGUMENT", "infoType.0x03",
                        "0x03", "纯电车型报文包含燃料电池发动机及车载氢系统数据，适用性存疑"));
            }
            if (types.contains(0x30)) {
                issues.add(new ValidationIssue("APPLICABILITY", "WARN", "INVALID_ARGUMENT", "infoType.0x30",
                        "0x30", "纯电车型报文包含燃料电池电堆数据，适用性存疑"));
            }
            if (types.contains(0x04)) {
                issues.add(new ValidationIssue("APPLICABILITY", "WARN", "INVALID_ARGUMENT", "infoType.0x04",
                        "0x04", "纯电车型报文包含发动机数据，适用性存疑"));
            }
        } else if ("FUEL_CELL".equals(power) && types.contains(0x04)) {
            issues.add(new ValidationIssue("APPLICABILITY", "WARN", "INVALID_ARGUMENT", "infoType.0x04",
                    "0x04", "燃料电池车型报文包含发动机数据，适用性存疑"));
        }
    }

    private ValidationOutcome finish(List<ValidationIssue> issues) {
        boolean hasError = false;
        boolean hasWarn = false;
        String errorCode = null;
        String errorMessage = null;
        for (ValidationIssue issue : issues) {
            if ("ERROR".equalsIgnoreCase(issue.getSeverity())) {
                hasError = true;
                if (errorCode == null) {
                    errorCode = issue.getErrorCode() == null ? issue.getType() : issue.getErrorCode();
                    errorMessage = issue.getDetail();
                }
            } else if ("WARN".equalsIgnoreCase(issue.getSeverity())) {
                hasWarn = true;
            }
        }
        ValidationStatus status = hasError ? ValidationStatus.INVALID
                : (hasWarn ? ValidationStatus.WARNING : ValidationStatus.VALID);
        return new ValidationOutcome(issues, status, errorCode, errorMessage);
    }
}
