package net.hwyz.iov.cloud.iov.rsms.simulator;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.FieldQuality;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.FieldValue;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.InfoItem;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 模拟平台字段级校验：必填/长度/范围/特殊值(0xFE/0xFF)/BCC/时间/采样周期/报警与下高压完整性。
 * 下高压在原文 5.2.4 无显式信号字段：仅在配置 expectBatteryMonitoring=true 或 3/4 级报警时校验动力电池数据完整性，不做 vehicleStatus/chargingStatus 猜测。
 */
@Component
public class SimulatorValidator {

    private static final Pattern VIN = Pattern.compile("^[A-HJ-NPR-Z0-9]{17}$");

    public SimValidationResult validate(GbPacket packet, byte[] raw, SimulatorProperties props,
                                       Instant previousSamplingTime) {
        SimValidationResult result = new SimValidationResult();
        if (raw == null || raw.length < 25) {
            result.add("INVALID_LENGTH", "ERROR", "INVALID_LENGTH", "packet", null, "报文长度不足最小数据包头25字节");
        } else if (!GbFrameUtils.bccValid(raw)) {
            result.add("INVALID_BCC", "ERROR", "INVALID_BCC", "checksum", null, "BCC 异或校验失败");
        }
        if (packet == null) {
            result.add("PARSE_ERROR", "ERROR", "PARSE_ERROR", null, null, "解析结果为空");
            result.setStatus("INVALID");
            return result;
        }
        if (packet.getIssues() != null) {
            result.getIssues().addAll(packet.getIssues());
        }
        ProtocolVersion expected = ProtocolVersion.fromCode(props.getProtocolVersion()).orElse(null);
        if (expected != null && packet.getVersion() != null && packet.getVersion() != expected) {
            result.add("PROTOCOL_VERSION_MISMATCH", "ERROR", "VERSION_UNSUPPORTED", "startSymbol",
                    packet.getVersion().getCode(), "报文版本 " + packet.getVersion().getCode()
                            + " 与模拟器配置 " + expected.getCode() + " 不一致");
        }
        int cmd = packet.getCommandFlag();
        boolean vehicleCommand = cmd >= 0x01 && cmd <= 0x04;
        String identifier = packet.getVin();
        if (!StringUtils.hasText(identifier)) {
            result.add("MISSING_REQUIRED", "ERROR", "INVALID_ARGUMENT", "identifier", null, "唯一识别码/VIN 缺失");
        } else if (vehicleCommand && !VIN.matcher(identifier).matches()) {
            result.add("VIN_INVALID", "ERROR", "INVALID_ARGUMENT", "vin", identifier,
                    "车辆报文识别码应为 GB16735 17 位 VIN");
        }
        if (packet.getEncryptionMethod() < 0x01 || packet.getEncryptionMethod() > 0x05) {
            result.add("INVALID_ENCRYPTION", "ERROR", "UNSUPPORTED_ENCRYPTION", "encryptionMethod",
                    String.format("%02x", packet.getEncryptionMethod()), "加密方式非法（0xFE/0xFF/预留）");
        }
        if ((cmd == 0x01 || cmd == 0x02 || cmd == 0x03 || cmd == 0x05 || cmd == 0x08 || cmd == 0x09)
                && packet.getSamplingTime() == null
                && result.getIssues().stream().noneMatch(i -> "TIME_INVALID".equals(i.getType()))) {
            result.add("MISSING_REQUIRED", "ERROR", "INVALID_ARGUMENT", "time", null, "数据采集/登入时间缺失或非法");
        }
        if (packet.getFieldValues() != null) {
            for (var entry : packet.getFieldValues().entrySet()) {
                FieldValue value = entry.getValue();
                if (value == null || value.getQuality() == null) continue;
                if (FieldQuality.ABNORMAL.name().equals(value.getQuality())) {
                    result.add("ABNORMAL_VALUE", "WARN", "DATA_QUALITY", entry.getKey(),
                            String.valueOf(value.getRawHex()), "字段值为协议异常值(0xFE)");
                } else if (FieldQuality.INVALID.name().equals(value.getQuality())) {
                    result.add("INVALID_VALUE", "WARN", "DATA_QUALITY", entry.getKey(),
                            String.valueOf(value.getRawHex()), "字段值为协议无效值(0xFF)");
                } else if (FieldQuality.OUT_OF_RANGE.name().equals(value.getQuality())) {
                    result.add("FIELD_OUT_OF_RANGE", "ERROR", "INVALID_ARGUMENT", entry.getKey(),
                            String.valueOf(value.getRawHex()), "字段值超出协议有效范围");
                }
            }
        }
        // 采样周期/乱序/重复校验
        if (packet.getSamplingTime() != null && previousSamplingTime != null) {
            long diff = Duration.between(previousSamplingTime, packet.getSamplingTime()).toMillis();
            if (diff == 0) {
                result.add("DUPLICATE_SAMPLING_TIME", "WARN", "DUPLICATE", "samplingTime",
                        packet.getSamplingTime().toString(), "与上一条同 VIN 报文采样时间相同");
            } else if (diff < 0) {
                result.add("OUT_OF_ORDER", "WARN", "OUT_OF_ORDER", "samplingTime",
                        String.valueOf(diff), "采样时间早于上一条同 VIN 报文（迟到/乱序）");
            } else if (diff > props.getSamplingPeriodMaxMs()) {
                result.add("SAMPLE_PERIOD_EXCEEDED", "WARN", "SAMPLE_PERIOD", "samplingTime",
                        String.valueOf(diff), "采样间隔 " + diff + "ms 超过最大上报周期 "
                                + props.getSamplingPeriodMaxMs() + "ms");
            }
        }
        // 报警数据完整性（表23/24）
        InfoItem alarm = alarmItem(packet);
        if (alarm != null) {
            int level = effectiveAlarmLevel(packet, alarm);
            if (level >= 3) {
                Set<Integer> types = new HashSet<>();
                for (InfoItem item : packet.getInfoItems()) types.add(item.getTypeCode());
                boolean hasVehicle = types.contains(0x01);
                boolean hasPosition = types.contains(0x05);
                boolean hasBattery = packet.getVersion() == ProtocolVersion.V2025
                        ? (types.contains(0x07) || types.contains(0x08))
                        : (types.contains(0x08) || types.contains(0x09));
                if (!hasVehicle || !hasPosition || !hasBattery) {
                    result.add("ALARM_DATA_INCOMPLETE", "WARN", "APPLICABILITY", "alarm",
                            String.valueOf(level), "3/4 级报警报文缺少整车/位置/动力电池数据项（5.2.5）");
                }
                if (packet.getSamplingTime() != null && previousSamplingTime != null
                        && Duration.between(previousSamplingTime, packet.getSamplingTime()).toMillis() > 1000) {
                    result.add("ALARM_SAMPLING_INTERVAL_EXCEEDED", "WARN", "APPLICABILITY", "samplingTime",
                            null, "3/4 级报警期间采样周期应不大于 1s（5.2.5）");
                }
            }
        }
        // 下高压监测完整性：原文 5.2.4 无显式下高压信号字段，仅按配置/3-4级报警检查动力电池数据项（不猜测 vehicleStatus/chargingStatus）
        boolean batteryMonitoring = props.isExpectBatteryMonitoring() || (alarm != null && effectiveAlarmLevel(packet, alarm) >= 3);
        if (batteryMonitoring) {
            boolean hasBattery = packet.getInfoItems().stream().anyMatch(i ->
                    i.getTypeCode() == 0x07 || i.getTypeCode() == 0x08 || i.getTypeCode() == 0x09);
            if (!hasBattery) {
                result.add("LOW_VOLTAGE_BATTERY_DATA_MISSING", "WARN", "APPLICABILITY", "battery",
                        null, "下高压/3-4级报警监测要求上报动力蓄电池最小并联单元电压/温度数据（5.2.4/5.2.5）；"
                                + "原文无显式下高压信号字段，待平台契约确认");
            }
        }
        result.setStatus(result.hasError() ? "INVALID"
                : (result.getIssues().stream().anyMatch(i -> "WARN".equalsIgnoreCase(i.getSeverity()))
                ? "WARNING" : "VALID"));
        return result;
    }

    public InfoItem alarmItem(GbPacket packet) {
        if (packet == null) return null;
        return packet.firstItemOfType(0x06) != null ? packet.firstItemOfType(0x06) : packet.firstItemOfType(0x07);
    }

    public int effectiveAlarmLevel(GbPacket packet, InfoItem alarm) {
        int level = 0;
        if (alarm != null && alarm.getRawFields().get("highestAlarmLevel") instanceof Number n) {
            int raw = n.intValue();
            if (raw != 0xFF && raw != 0xFE) level = raw;
        }
        if (packet != null && packet.getVersion() == ProtocolVersion.V2025 && alarm != null
                && alarm.getRawFields().get("generalAlarmFlags") instanceof Number flags) {
            if (((flags.longValue() >> 23) & 1L) == 1L) level = Math.max(level, 4);
        }
        return level;
    }
}
