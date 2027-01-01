package net.hwyz.iov.cloud.iov.rsms.service.domain;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ValidationStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.FieldValue;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.ValidationIssue;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.MessageValidator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ValidationOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("GB/T 32960 计数字段特殊值 0xFE/0xFF：按数据质量 WARNING 处理，不再 ParseAbort")
class Gb32960SpecialCountTest {

    private static final String PRODUCTION_HEX =
            "242402fe4857595a544553543930303030303030310100351b010114381801ffffff0000ffffffff007affffffffffffff02ff05ffffffffffffffffffff06ffffffffffffffffffff07ff08ff5f";
    private static final String PRODUCTION_VIN = "HWYZTEST900000001";
    private static final Instant PRODUCTION_TIME = Instant.parse("2027-01-01T12:56:24Z");

    private final Gb32960Parser parser = new Gb32960Parser();
    private final MessageValidator validator = new MessageValidator();

    private GbPacket parse2025(byte[]... items) {
        return parser.parse(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(items)));
    }

    private GbPacket parse2016(byte[]... items) {
        return parser.parse(wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN, realtime2016(items)));
    }

    private ValidationOutcome validate(GbPacket p, String protocolVersion) {
        VehicleAccess vehicle = VehicleAccess.builder()
                .vin(p.getVin()).accessStatus("APPROVED").protocolVersion(protocolVersion)
                .powerType("PURE_ELECTRIC").effectiveFrom(TIME.minusSeconds(3600))
                .rowVersion(1).deleted(false).build();
        Instant receive = p.getSamplingTime() == null ? TIME : p.getSamplingTime();
        return validator.validate(p, vehicle, receive);
    }

    private static FieldValue field(GbPacket p, String key) {
        FieldValue v = p.getFieldValues().get(key);
        assertNotNull(v, () -> "缺少字段 " + key + "，现有字段: " + p.getFieldValues().keySet());
        return v;
    }

    private static void assertSpecialField(GbPacket p, String key, String quality, Object raw) {
        FieldValue v = field(p, key);
        assertNotNull(v.getRaw(), key + " raw");
        assertTrue(v.getRaw() instanceof Number && raw instanceof Number, key + " raw 应为数值");
        assertEquals(((Number) raw).longValue(), ((Number) v.getRaw()).longValue(), key + " raw");
        assertEquals(quality, v.getQuality(), key + " quality");
        if ("ABNORMAL".equals(quality) || "INVALID".equals(quality)) {
            assertNull(v.getDerived(), key + " derived 应为 null");
        } else {
            assertNotNull(v.getDerived(), key + " derived 应保留");
        }
    }

    private static void assertSpecialField(GbPacket p, String key, int special) {
        assertSpecialField(p, key, special == 0xFF || special == 0xFFFF ? "INVALID" : "ABNORMAL", special);
    }

    private static void assertWarning(GbPacket p, String protocolVersion) {
        assertTrue(p.isParseSuccess(), () -> "解析不应失败: " + p.getIssues());
        assertNull(p.getErrorCode());
        ValidationOutcome outcome = new MessageValidator().validate(p, VehicleAccess.builder()
                .vin(p.getVin()).accessStatus("APPROVED").protocolVersion(protocolVersion)
                .powerType("PURE_ELECTRIC").effectiveFrom(TIME.minusSeconds(3600))
                .rowVersion(1).deleted(false).build(),
                p.getSamplingTime() == null ? TIME : p.getSamplingTime());
        assertEquals(ValidationStatus.WARNING, outcome.getStatus(), () -> String.valueOf(outcome.getIssues()));
        assertNull(outcome.getErrorCode());
        assertNull(outcome.getErrorMessage());
        assertTrue(outcome.getIssues().stream().noneMatch(i -> "ERROR".equalsIgnoreCase(i.getSeverity())));
        assertTrue(outcome.getIssues().stream().noneMatch(i -> "FIELD_OUT_OF_RANGE".equals(i.getType())));
        assertTrue(outcome.getIssues().stream().anyMatch(i -> "WARN".equalsIgnoreCase(i.getSeverity())));
    }

    private static void assertAbort(GbPacket p, String expectedType) {
        assertFalse(p.isParseSuccess());
        assertEquals(expectedType, p.getErrorCode());
        assertTrue(p.hasIssue(expectedType));
    }

    // ========== 生产故障帧 msg 5348 ==========

    @Test
    @DisplayName("生产 msg 5348：motorCount=0xFF 记录 INVALID，继续解析 0x05/0x06/0x07/0x08，校验 WARNING 非 INVALID")
    void productionMsg5348WarnsInsteadOfAborting() {
        GbPacket p = parser.parse(HexUtils.fromHex(PRODUCTION_HEX));
        assertTrue(p.isParseSuccess(), () -> "不应 ParseAbort: " + p.getIssues());
        assertEquals(ProtocolVersion.V2025, p.getVersion());
        assertEquals(PRODUCTION_VIN, p.getVin());
        assertEquals(PRODUCTION_TIME, p.getSamplingTime());
        assertNull(p.getErrorCode());
        assertNull(p.getErrorMessage());
        assertFalse(p.hasIssue("FIELD_OUT_OF_RANGE"));
        assertFalse(p.hasIssue("PARSE_ERROR"));

        assertEquals(6, p.getInfoItems().size());
        assertNotNull(p.firstItemOfType(0x01));
        assertNotNull(p.firstItemOfType(0x02));
        assertNotNull(p.firstItemOfType(0x05));
        assertNotNull(p.firstItemOfType(0x06));
        assertNotNull(p.firstItemOfType(0x07));
        assertNotNull(p.firstItemOfType(0x08));

        assertSpecialField(p, "DRIVE_MOTOR.motorCount", "INVALID", 0xFF);
        assertNull(p.getRawFields().get("DRIVE_MOTOR.motor1.sequence"));

        // 后续 0x05 车辆位置各字段均已解析记录（即使全为 0xFF 特殊值）
        assertNotNull(p.firstItemOfType(0x05).getRawHex());
        assertSpecialField(p, "POSITION.positioningStatus", "INVALID", 0xFF);
        assertSpecialField(p, "POSITION.coordinateSystem", "INVALID", 0xFF);
        assertSpecialField(p, "POSITION.longitude", "INVALID", 0xFFFFFFFFL);
        assertSpecialField(p, "POSITION.latitude", "INVALID", 0xFFFFFFFFL);

        // 0x06 报警数据：故障计数 FF 按 0 条跳过，不误读后续字节
        assertSpecialField(p, "ALARM.highestAlarmLevel", "INVALID", 0xFF);
        assertSpecialField(p, "ALARM.batteryFaultCount", "INVALID", 0xFF);
        assertSpecialField(p, "ALARM.motorFaultCount", "INVALID", 0xFF);
        assertSpecialField(p, "ALARM.engineFaultCount", "INVALID", 0xFF);
        assertSpecialField(p, "ALARM.otherFaultCount", "INVALID", 0xFF);
        assertSpecialField(p, "ALARM.generalAlarmFaultCount", "INVALID", 0xFF);
        assertEquals(List.of(), p.getRawFields().get("ALARM.batteryFaultCodes"));
        assertEquals(List.of(), p.getRawFields().get("ALARM.motorFaultCodes"));
        assertEquals(List.of(), p.getRawFields().get("ALARM.engineFaultCodes"));
        assertEquals(List.of(), p.getRawFields().get("ALARM.otherFaultCodes"));
        assertEquals(List.of(), p.getRawFields().get("ALARM.generalAlarmFaultLevels"));

        // 0x07/0x08 包个数 FF 按 0 包跳过
        assertSpecialField(p, "BATTERY_MIN_PARALLEL_VOLTAGE.packCount", "INVALID", 0xFF);
        assertSpecialField(p, "BATTERY_TEMPERATURE.packCount", "INVALID", 0xFF);

        ValidationOutcome outcome = validate(p, "2025");
        assertEquals(ValidationStatus.WARNING, outcome.getStatus(), () -> String.valueOf(outcome.getIssues()));
        assertNull(outcome.getErrorCode());
        assertNull(outcome.getErrorMessage());
        assertTrue(outcome.getIssues().stream().noneMatch(i -> "ERROR".equalsIgnoreCase(i.getSeverity())));
        assertTrue(outcome.getIssues().stream().noneMatch(i -> "FIELD_OUT_OF_RANGE".equals(i.getType())));
        assertTrue(outcome.getIssues().stream().anyMatch(i -> "INVALID_VALUE".equals(i.getType())
                && "DRIVE_MOTOR.motorCount".equals(i.getFieldName()) && "WARN".equalsIgnoreCase(i.getSeverity())));
    }

    // ========== 2025 计数/长度特殊值 ==========

    @Test
    @DisplayName("2025 驱动电机 motorCount=0xFE/0xFF：跳过电机列表并继续解析位置数据，整体 WARNING")
    void motorCountSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket p = parse2025(vehicle2025(), item(0x02, b().u8(special).build()), position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "DRIVE_MOTOR.motorCount", special);
            assertFalse(p.getRawFields().containsKey("DRIVE_MOTOR.motor1.sequence"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 登入 bmsCount/bms{i}.packCount=0xFE/0xFF：跳过编码列表，其他 BMS 继续解析")
    void loginCountsSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] body = time().u16(1).ascii("89860412345678901234", 20).u8(special).build();
            GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x01, 0xFE, VIN, body));
            assertWarning(p, "2025");
            assertSpecialField(p, "bmsCount", special);
            assertFalse(p.getRawFields().containsKey("bms1.packCount"));
            assertEquals(0.0, ((Number) p.getDerivedFields().get("batteryPackTotal")).doubleValue(), 0.0001);
        }
        // 第 1 个 BMS 包个数特殊值按 0 包跳过，第 2 个 BMS 正常解析 1 个包编码
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] body = time().u16(1).ascii("89860412345678901234", 20)
                    .u8(2).u8(special).u8(1)
                    .ascii("223456789012345678901234", 24).build();
            GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x01, 0xFE, VIN, body));
            assertWarning(p, "2025");
            assertSpecialField(p, "bms1.packCount", special);
            assertSpecialField(p, "bms2.packCount", "VALID", 1);
            assertFalse(p.getRawFields().containsKey("bms1.pack1.code"));
            assertEquals("223456789012345678901234", p.getRawFields().get("bms2.pack1.code"));
            assertEquals(1.0, ((Number) p.getDerivedFields().get("batteryPackTotal")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 报警故障总数/generalAlarmFaultCount=0xFE/0xFF：codes 列表按 0 条跳过并继续后续项")
    void alarmCountsSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] alarmBody = b().u8(0).u32(0)
                    .u8(special).u8(special).u8(special).u8(special).u8(special).build();
            GbPacket p = parse2025(vehicle2025(), item(0x06, alarmBody), position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "ALARM.batteryFaultCount", special);
            assertSpecialField(p, "ALARM.motorFaultCount", special);
            assertSpecialField(p, "ALARM.engineFaultCount", special);
            assertSpecialField(p, "ALARM.otherFaultCount", special);
            assertSpecialField(p, "ALARM.generalAlarmFaultCount", special);
            assertEquals(List.of(), p.getRawFields().get("ALARM.batteryFaultCodes"));
            assertEquals(List.of(), p.getRawFields().get("ALARM.generalAlarmFaultLevels"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 最小并联电压/温度 packCount 及包内 total=0xFE/0xFF：按 0 条跳过并继续后续项")
    void batteryPackCountsSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket p = parse2025(vehicle2025(),
                    item(0x07, b().u8(special).build()),
                    batteryTemp2025(),
                    position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "BATTERY_MIN_PARALLEL_VOLTAGE.packCount", special);
            assertFalse(p.getRawFields().containsKey("BATTERY_MIN_PARALLEL_VOLTAGE.pack1.packNo"));
            assertEquals(25.0, ((Number) ((List<?>) p.getDerivedFields().get(
                    "BATTERY_TEMPERATURE.pack1.probeTemperatures")).get(0)).doubleValue(), 0.0001);
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);

            GbPacket p2 = parse2025(vehicle2025(),
                    item(0x08, b().u8(special).build()),
                    position2025());
            assertWarning(p2, "2025");
            assertSpecialField(p2, "BATTERY_TEMPERATURE.packCount", special);
            assertFalse(p2.getRawFields().containsKey("BATTERY_TEMPERATURE.pack1.packNo"));
            assertEquals(121.4737, ((Number) p2.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            GbPacket p = parse2025(vehicle2025(),
                    item(0x07, b().u8(1).u8(1).u16(3000).u16(30000).u16(specialWord).build()),
                    item(0x08, b().u8(1).u8(1).u16(specialWord).build()),
                    position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "BATTERY_MIN_PARALLEL_VOLTAGE.pack1.minParallelUnitTotal", specialWord);
            assertEquals(List.of(), p.getRawFields().get("BATTERY_MIN_PARALLEL_VOLTAGE.pack1.minParallelUnitVoltages"));
            assertSpecialField(p, "BATTERY_TEMPERATURE.pack1.temperatureProbeTotal", specialWord);
            assertEquals(List.of(), p.getRawFields().get("BATTERY_TEMPERATURE.pack1.probeTemperatures"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 燃料电池电堆 stackCount/冷却水探针总数=0xFE/0xFF：跳过并继续解析")
    void fuelStackCountsSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket p = parse2025(vehicle2025(), item(0x30, b().u8(special).build()), position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "FUEL_CELL_STACK.stackCount", special);
            assertFalse(p.getRawFields().containsKey("FUEL_CELL_STACK.stack1.sequence"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            byte[] stackBody = b().u8(1).u8(1).u16(1000).u16(500).u16(1100).u16(1200).u8(60)
                    .u16(specialWord).build();
            GbPacket p = parse2025(vehicle2025(), item(0x30, stackBody), position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "FUEL_CELL_STACK.stack1.coolingWaterOutletProbeTotal", specialWord);
            assertEquals(List.of(), p.getRawFields().get("FUEL_CELL_STACK.stack1.coolingWaterOutletTemperatures"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 超级电容 cellTotal=0xFE/0xFF 仍继续读取 temperatureProbeTotal 及温度列表")
    void superCapCountsSpecial2025() {
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            byte[] body = b().u8(1).u16(500).u16(31000).u16(specialWord)
                    .u16(2).u8(45).u8(46).build();
            GbPacket p = parse2025(vehicle2025(), item(0x31, body), position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "SUPER_CAPACITOR.cellTotal", specialWord);
            assertEquals(List.of(), p.getRawFields().get("SUPER_CAPACITOR.cellVoltages"));
            assertSpecialField(p, "SUPER_CAPACITOR.temperatureProbeTotal", "VALID", 2);
            List<?> temps = (List<?>) p.getDerivedFields().get("SUPER_CAPACITOR.probeTemperatures");
            assertEquals(2, temps.size());
            assertEquals(5.0, ((Number) temps.get(0)).doubleValue(), 0.0001);
            assertEquals(6.0, ((Number) temps.get(1)).doubleValue(), 0.0001);
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);

            byte[] body2 = b().u8(1).u16(500).u16(31000).u16(1).u16(2500).u16(specialWord).build();
            GbPacket p2 = parse2025(vehicle2025(), item(0x31, body2), position2025());
            assertWarning(p2, "2025");
            assertSpecialField(p2, "SUPER_CAPACITOR.temperatureProbeTotal", specialWord);
            List<?> cellVoltages = (List<?>) p2.getDerivedFields().get("SUPER_CAPACITOR.cellVoltages");
            assertEquals(1, cellVoltages.size());
            assertEquals(2.5, ((Number) cellVoltages.get(0)).doubleValue(), 0.0001);
            assertEquals(List.of(), p2.getRawFields().get("SUPER_CAPACITOR.probeTemperatures"));
            assertEquals(121.4737, ((Number) p2.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 自定义数据 customDataLength=0xFE/0xFF：按 0 字节跳过并继续解析后续项")
    void customDataLengthSpecial2025() {
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            GbPacket p = parse2025(vehicle2025(), item(0x80, b().u16(specialWord).build()), position2025());
            assertWarning(p, "2025");
            assertSpecialField(p, "CUSTOM.customDataLength", specialWord);
            assertEquals("", p.getRawFields().get("CUSTOM.customData"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 查询/设置 parameterCount=0xFE/0xFF：按 0 项跳过，无 ParseAbort")
    void parameterCountSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket query = parser.parse(wrap(ProtocolVersion.V2025, 0x80, 0xFE, VIN,
                    time().u8(special).build()));
            assertWarning(query, "2025");
            assertSpecialField(query, "parameterCount", special);
            assertEquals(List.of(), query.getRawFields().get("parameterIds"));

            GbPacket setting = parser.parse(wrap(ProtocolVersion.V2025, 0x81, 0xFE, VIN,
                    time().u8(special).build()));
            assertWarning(setting, "2025");
            assertSpecialField(setting, "parameterCount", special);
            assertFalse(setting.getRawFields().containsKey("parameter0.id"));
        }
    }

    @Test
    @DisplayName("2025 密钥交换 keyLength=0xFE/0xFF：按 0 字节跳过并继续读取启用/失效时间")
    void keyLengthSpecial2025() {
        Instant expire = TIME.plusSeconds(3600);
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            byte[] body = b().u8(0x03).u16(specialWord).time(TIME).time(expire).build();
            GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x0B, 0xFE, VIN, body));
            assertWarning(p, "2025");
            assertSpecialField(p, "keyLength", specialWord);
            assertEquals("******", p.getRawFields().get("keyMaterial"));
            assertEquals("", field(p, "keyMaterial").getRawHex());
            assertNotNull(p.getDerivedFields().get("keyEnableTime"));
            assertNotNull(p.getDerivedFields().get("keyExpireTime"));
        }
    }

    @Test
    @DisplayName("2025 设置命令 0x04/0x0D domainLength=0xFE/0xFF：按 0/空串跳过，继续后续参数")
    void parameterValueDomainLengthSpecial2025() {
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] body = time().u8(2)
                    .u8(0x04).u8(special)
                    .u8(0x02).u8(10).build();
            GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x81, 0xFE, VIN, body));
            assertWarning(p, "2025");
            assertSpecialField(p, "parameter0.domainLength", special);
            assertEquals("", p.getRawFields().get("parameter0.domain"));
            assertEquals(10.0, ((Number) p.getDerivedFields().get("parameter1.value")).doubleValue(), 0.0001);
        }
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] body = time().u8(2)
                    .u8(0x0D).u8(special)
                    .u8(0x02).u8(10).build();
            GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x81, 0xFE, VIN, body));
            assertWarning(p, "2025");
            assertSpecialField(p, "parameter0.domainLength", special);
            assertEquals(10.0, ((Number) p.getDerivedFields().get("parameter1.value")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2025 有效值但真正越界仍 ParseAbort FIELD_OUT_OF_RANGE/INVALID")
    void outOfRangeStillAborts2025() {
        assertAbort(parse2025(vehicle2025(), item(0x02, b().u8(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x07, b().u8(51).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x08, b().u8(51).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x07, b().u8(1).u8(1).u16(3000).u16(30000).u16(0).build())),
                "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x08, b().u8(1).u8(1).u16(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x30, b().u8(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x31, b().u8(1).u16(500).u16(31000).u16(0).build())),
                "FIELD_OUT_OF_RANGE");
        assertAbort(parse2025(vehicle2025(), item(0x80, b().u16(0).build())), "FIELD_OUT_OF_RANGE");
        byte[] body = time().u16(1).ascii("89860412345678901234", 20).u8(21).build();
        assertAbort(parser.parse(wrap(ProtocolVersion.V2025, 0x01, 0xFE, VIN, body)), "FIELD_OUT_OF_RANGE");
        byte[] body2 = time().u16(1).ascii("89860412345678901234", 20).u8(1).u8(51).build();
        assertAbort(parser.parse(wrap(ProtocolVersion.V2025, 0x01, 0xFE, VIN, body2)), "FIELD_OUT_OF_RANGE");
        assertAbort(parser.parse(wrap(ProtocolVersion.V2025, 0x80, 0xFE, VIN,
                time().u8(0xFD).build())), "FIELD_OUT_OF_RANGE");
    }

    // ========== 2016 计数/长度特殊值 ==========

    @Test
    @DisplayName("2016 驱动电机 motorCount=0xFE/0xFF：跳过电机列表并继续解析位置数据，整体 WARNING")
    void motorCountSpecial2016() {
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket p = parse2016(vehicle2016(), item(0x02, b().u8(special).build()), position2016());
            assertWarning(p, "2016");
            assertSpecialField(p, "DRIVE_MOTOR.motorCount", special);
            assertFalse(p.getRawFields().containsKey("DRIVE_MOTOR.motor1.sequence"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2016 燃料电池温度探针总数=0xFFFE/0xFFFF：跳过探针列表并继续解析氢系统字段")
    void fuelCellProbeCountSpecial2016() {
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            byte[] body = b().u16(1000).u16(500).u16(1200).u16(specialWord)
                    .u16(900).u8(2).u16(20000).u8(3).u16(500).u8(4).u8(1).build();
            GbPacket p = parse2016(vehicle2016(), item(0x03, body), position2016());
            assertWarning(p, "2016");
            assertSpecialField(p, "FUEL_CELL.temperatureProbeCount", specialWord);
            assertEquals(List.of(), p.getRawFields().get("FUEL_CELL.probeTemperatures"));
            assertEquals(50.0, ((Number) p.getDerivedFields().get("FUEL_CELL.hydrogenSystemMaxTemperature"))
                    .doubleValue(), 0.0001);
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2016 登入 energyStorageSubsystemCount/encodeLength=0xFE/0xFF：跳过编码列表并继续")
    void loginCountsSpecial2016() {
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] body = time().u16(2).ascii("89860412345678901234", 20).u8(special).u8(4).build();
            GbPacket p = parser.parse(wrap(ProtocolVersion.V2016, 0x01, 0xFE, VIN, body));
            assertWarning(p, "2016");
            assertSpecialField(p, "energyStorageSubsystemCount", special);
            assertSpecialField(p, "energyStorageEncodeLength", "VALID", 4);
            assertFalse(p.getRawFields().containsKey("energyStorageSubsystem1.code"));

            byte[] body2 = time().u16(2).ascii("89860412345678901234", 20).u8(1).u8(special).build();
            GbPacket p2 = parser.parse(wrap(ProtocolVersion.V2016, 0x01, 0xFE, VIN, body2));
            assertWarning(p2, "2016");
            assertSpecialField(p2, "energyStorageEncodeLength", special);
            assertFalse(p2.getRawFields().containsKey("energyStorageSubsystem1.code"));
        }
    }

    @Test
    @DisplayName("2016 储能电压/温度子系统个数及包内计数=0xFE/0xFF：跳过并继续后续项")
    void energyStorageCountsSpecial2016() {
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket p = parse2016(vehicle2016(), item(0x08, b().u8(special).build()), position2016());
            assertWarning(p, "2016");
            assertSpecialField(p, "ENERGY_STORAGE_VOLTAGE.subsystemCount", special);
            assertFalse(p.getRawFields().containsKey("ENERGY_STORAGE_VOLTAGE.subsystem1.subsystemNo"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);

            GbPacket p2 = parse2016(vehicle2016(), item(0x09, b().u8(special).build()), position2016());
            assertWarning(p2, "2016");
            assertSpecialField(p2, "ENERGY_STORAGE_TEMPERATURE.subsystemCount", special);
            assertFalse(p2.getRawFields().containsKey("ENERGY_STORAGE_TEMPERATURE.subsystem1.subsystemNo"));
            assertEquals(121.4737, ((Number) p2.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
        // 包内 frameCellTotal=0xFE/0xFF
        for (int special : new int[]{0xFE, 0xFF}) {
            byte[] body = b().u8(1).u8(1).u16(5000).u16(11000).u16(100).u16(1).u8(special).build();
            GbPacket p = parse2016(vehicle2016(), item(0x08, body), position2016());
            assertWarning(p, "2016");
            assertSpecialField(p, "ENERGY_STORAGE_VOLTAGE.subsystem1.frameCellTotal", special);
            assertEquals(List.of(), p.getRawFields().get("ENERGY_STORAGE_VOLTAGE.subsystem1.cellVoltages"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
        // 包内 temperatureProbeTotal=0xFFFE/0xFFFF
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            byte[] body = b().u8(1).u8(1).u16(specialWord).build();
            GbPacket p = parse2016(vehicle2016(), item(0x09, body), position2016());
            assertWarning(p, "2016");
            assertSpecialField(p, "ENERGY_STORAGE_TEMPERATURE.subsystem1.temperatureProbeTotal", specialWord);
            assertEquals(List.of(), p.getRawFields().get("ENERGY_STORAGE_TEMPERATURE.subsystem1.probeTemperatures"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2016 自定义数据/参数数量/密钥长度等特殊值同样不 ParseAbort")
    void otherCountsSpecial2016() {
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            GbPacket p = parse2016(vehicle2016(), item(0x80, b().u16(specialWord).build()), position2016());
            assertWarning(p, "2016");
            assertSpecialField(p, "CUSTOM.customDataLength", specialWord);
            assertEquals("", p.getRawFields().get("CUSTOM.customData"));
            assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        }
        for (int special : new int[]{0xFE, 0xFF}) {
            GbPacket query = parser.parse(wrap(ProtocolVersion.V2016, 0x80, 0xFE, VIN,
                    time().u8(special).build()));
            assertWarning(query, "2016");
            assertSpecialField(query, "parameterCount", special);
            assertEquals(List.of(), query.getRawFields().get("parameterIds"));

            byte[] body = time().u8(2).u8(0x04).u8(special).u8(0x09).u8(10).build();
            GbPacket setting = parser.parse(wrap(ProtocolVersion.V2016, 0x81, 0xFE, VIN, body));
            assertWarning(setting, "2016");
            assertSpecialField(setting, "parameter0.domainLength", special);
            assertEquals("", setting.getRawFields().get("parameter0.domain"));
            assertEquals(10.0, ((Number) setting.getDerivedFields().get("parameter1.value")).doubleValue(), 0.0001);
        }
    }

    @Test
    @DisplayName("2016 有效值但真正越界仍 ParseAbort FIELD_OUT_OF_RANGE/INVALID")
    void outOfRangeStillAborts2016() {
        assertAbort(parse2016(vehicle2016(), item(0x02, b().u8(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2016(vehicle2016(), item(0x03,
                        b().u16(1000).u16(500).u16(1200).u16(65532).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2016(vehicle2016(), item(0x08, b().u8(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2016(vehicle2016(), item(0x08,
                        b().u8(1).u8(1).u16(5000).u16(11000).u16(100).u16(1).u8(201).build())),
                "FIELD_OUT_OF_RANGE");
        assertAbort(parse2016(vehicle2016(), item(0x09, b().u8(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2016(vehicle2016(), item(0x09, b().u8(1).u8(1).u16(0).build())),
                "FIELD_OUT_OF_RANGE");
        byte[] login = time().u16(1).ascii("89860412345678901234", 20).u8(251).u8(4).build();
        assertAbort(parser.parse(wrap(ProtocolVersion.V2016, 0x01, 0xFE, VIN, login)), "FIELD_OUT_OF_RANGE");
        byte[] login2 = time().u16(1).ascii("89860412345678901234", 20).u8(1).u8(51).build();
        assertAbort(parser.parse(wrap(ProtocolVersion.V2016, 0x01, 0xFE, VIN, login2)), "FIELD_OUT_OF_RANGE");
        byte[] alarm = b().u8(0).u32(0).u8(0).u8(0).u8(0).u8(0xFD).build();
        assertAbort(parse2016(vehicle2016(), item(0x07, alarm)), "FIELD_OUT_OF_RANGE");
        assertAbort(parse2016(vehicle2016(), item(0x80, b().u16(0).build())), "FIELD_OUT_OF_RANGE");
        assertAbort(parser.parse(wrap(ProtocolVersion.V2016, 0x80, 0xFE, VIN,
                time().u8(0xFD).build())), "FIELD_OUT_OF_RANGE");
    }

    @Test
    @DisplayName("2025 签名/公钥长度特殊值 0xFFFE/0xFFFF：按 0 字节跳过不 ParseAbort")
    void signatureAndPublicKeyLengthSpecial2025() {
        for (int specialWord : new int[]{0xFFFE, 0xFFFF}) {
            // 激活：公钥长度特殊值 -> 0 字节，继续解析 VIN17 + 签名
            byte[] sig = b().u8(0x01).u16(2).raw(new byte[]{0x11, 0x22}).u16(2).raw(new byte[]{0x33, 0x44}).build();
            byte[] activationData = time().ascii("CHIP123456789012", 16).u16(specialWord)
                    .ascii(VIN, 17).raw(sig).build();
            GbPacket activation = parser.parse(wrap(ProtocolVersion.V2025, 0x09, 0xFE, VIN, activationData));
            assertWarning(activation, "2025");
            assertSpecialField(activation, "publicKeyLength", specialWord);
            assertEquals("", activation.getRawFields().get("publicKey"));
            assertEquals(VIN, activation.getRawFields().get("activationVin"));
            assertNotNull(activation.getSignature());
        }
        // 签名 R/S 长度特殊值：带 0xFF 签名开始标识，解析不失败
        byte[] signed = realtime2025(vehicle2025(), b().u8(0xFF).u8(0x01)
                .u16(0xFFFE).u16(0xFFFF).build());
        GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, signed));
        assertTrue(p.isParseSuccess());
        assertNotNull(p.getSignature());
        assertEquals("", p.getSignature().getRHex());
        assertEquals("", p.getSignature().getSHex());
    }
}
