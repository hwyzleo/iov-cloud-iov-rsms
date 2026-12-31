package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.InfoItem;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 下高压与 3/4 级报警监测规则（原文数值常量）。
 * <ul>
 *   <li>2025 5.2.4：下高压后 1h 内 ≥1Hz 监测，59min30s~1h 内上报动力电池最小并联单元电压/温度数据至少 1 条。</li>
 *   <li>2025 5.2.5 / 5.2.5：3/4 级报警故障发生前 30s 至解除期间全部适用数据项，采样 ≤1s；故障前数据以补发 0x03。</li>
 *   <li>2025 5.2.5：下高压监测状态出现 3/4 级报警，以终端启动后第一帧为故障时间点，上报其后 30s 全量数据，采样 ≤1s。</li>
 * </ul>
 */
public final class MonitoringPolicy {

    public static final long LOW_VOLTAGE_WINDOW_SECONDS = 3600L;
    public static final long LOW_VOLTAGE_REPORT_FROM_OFFSET_SECONDS = 59L * 60L + 30L;
    public static final long SAMPLING_INTERVAL_MS = 1000L;
    public static final long PRE_ALARM_SECONDS = 30L;
    public static final long POST_ALARM_LOW_VOLTAGE_SECONDS = 30L;
    public static final long MAX_REPORT_INTERVAL_SECONDS = 30L;

    private MonitoringPolicy() {
    }

    public static Integer highestAlarmLevel(GbPacket packet) {
        if (packet == null) return null;
        InfoItem alarm = alarmItem(packet);
        if (alarm == null) return 0;
        Object raw = alarm.getRawFields().get("highestAlarmLevel");
        if (!(raw instanceof Number n)) return null;
        int rawValue = n.intValue();
        if (rawValue == 0xFF || rawValue == 0xFE) return null;
        return rawValue;
    }

    public static InfoItem alarmItem(GbPacket packet) {
        if (packet == null) return null;
        return packet.firstItemOfType(0x06) != null ? packet.firstItemOfType(0x06) : packet.firstItemOfType(0x07);
    }

    public static boolean hasAlarmItem(GbPacket packet) {
        return alarmItem(packet) != null;
    }

    public static boolean thermalEvent(GbPacket packet) {
        if (packet == null || packet.getVersion() == null
                || packet.getVersion() != net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025) {
            return false;
        }
        InfoItem alarm = packet.firstItemOfType(0x06);
        if (alarm == null) return false;
        Object flags = alarm.getRawFields().get("generalAlarmFlags");
        if (flags instanceof Number n) {
            return ((n.longValue() >> 23) & 1L) == 1L;
        }
        return false;
    }

    public static int effectiveAlarmLevel(GbPacket packet) {
        Integer level = highestAlarmLevel(packet);
        int value = level == null ? 0 : level;
        if (thermalEvent(packet)) {
            value = Math.max(value, 4);
        }
        return value;
    }

    /**
     * 可测试的下高压判定条件（待终端/地方契约核验）：车辆状态 0x02 熄火 或 充电状态 0x04 充电完成。
     */
    public static boolean isPowerDown(GbPacket packet) {
        if (packet == null) return false;
        InfoItem vehicle = packet.firstItemOfType(0x01);
        if (vehicle == null) return false;
        Object status = vehicle.getRawFields().get("vehicleStatus");
        Object charging = vehicle.getRawFields().get("chargingStatus");
        if (status instanceof Number n && n.intValue() == 0x02) return true;
        return charging instanceof Number n && n.intValue() == 0x04;
    }

    public static boolean hasBatteryVoltageOrTemperature(GbPacket packet) {
        if (packet == null) return false;
        List<InfoItem> items = packet.getInfoItems();
        return items.stream().anyMatch(i -> i.getTypeCode() == 0x07 || i.getTypeCode() == 0x08
                || i.getTypeCode() == 0x09);
    }

    public static long intervalMs(Instant previous, Instant current) {
        if (previous == null || current == null) return -1L;
        return Math.max(0L, Duration.between(previous, current).toMillis());
    }

    public static boolean lowVoltageFinalWindowCovered(Instant windowStart, Instant sampleTime, boolean hasBatteryData) {
        if (windowStart == null || sampleTime == null || !hasBatteryData) return false;
        Instant finalFrom = windowStart.plusSeconds(LOW_VOLTAGE_REPORT_FROM_OFFSET_SECONDS);
        Instant windowEnd = windowStart.plusSeconds(LOW_VOLTAGE_WINDOW_SECONDS);
        return !sampleTime.isBefore(finalFrom) && !sampleTime.isAfter(windowEnd);
    }
}
