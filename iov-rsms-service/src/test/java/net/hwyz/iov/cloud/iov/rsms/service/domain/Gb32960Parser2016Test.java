package net.hwyz.iov.cloud.iov.rsms.service.domain;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("GB/T 32960-2016 兼容解析器（版本隔离/旧布局）")
class Gb32960Parser2016Test {

    private final Gb32960Parser parser = new Gb32960Parser();

    @Test
    @DisplayName("黄金报文：2016 车辆登入（## 起始符/储能子系统编码）")
    void goldenLogin2016() {
        String hex = "232301fe4c56474259323345334c473030303030310100221906010c000000023839383630343132333435363738393031323334010441424344f8";
        GbPacket p = parser.parse(HexUtils.fromHex(hex));
        assertTrue(p.isParseSuccess());
        assertEquals(ProtocolVersion.V2016, p.getVersion());
        assertEquals(VIN, p.getVin());
        assertEquals(34, p.getDataLength());
        assertEquals(TIME, p.getSamplingTime());
        assertEquals(2L, ((Number) p.getCommandFields().get("loginSequence")).longValue());
        assertEquals(1, ((Number) p.getCommandFields().get("energyStorageSubsystemCount")).intValue());
        assertEquals(4, ((Number) p.getCommandFields().get("energyStorageEncodeLength")).intValue());
        assertEquals("ABCD", p.getCommandFields().get("energyStorageSubsystem1.code"));
    }

    @Test
    @DisplayName("2016 全部信息类型：0x01~0x09 旧布局逐字段数值")
    void allInfoTypes2016() {
        byte[] data = realtime2016(vehicle2016(), motor2016(), fuelCell2016(), engine2016(),
                position2016(), extremum2016(), alarm2016(3, 0x1L), energyVoltage2016(), energyTemp2016(),
                item(0x80, b().u16(2).u8(9).u8(8).build()));
        GbPacket p = parser.parse(wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN, data));
        assertTrue(p.isParseSuccess(), () -> String.valueOf(p.getIssues()));
        assertEquals(ProtocolVersion.V2016, p.getVersion());
        assertEquals(10, p.getInfoItems().size());
        assertEquals(200.0, ((Number) p.getDerivedFields().get("VEHICLE.speed")).doubleValue(), 0.0001);
        assertEquals(500.0, ((Number) p.getDerivedFields().get("VEHICLE.totalVoltage")).doubleValue(), 0.0001);
        assertEquals(100.0, ((Number) p.getDerivedFields().get("VEHICLE.totalCurrent")).doubleValue(), 0.0001);
        assertEquals("制动有效", p.getDerivedFields().get("VEHICLE.brakePedalStatus"));
        @SuppressWarnings("unchecked")
        Map<String, Object> gear = (Map<String, Object>) p.getDerivedFields().get("VEHICLE.gear");
        assertEquals("自动D挡", gear.get("gear"));
        assertEquals(1000.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.speed")).doubleValue(), 0.0001);
        assertEquals(500.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.torque")).doubleValue(), 0.0001);
        assertEquals(350.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.controllerInputVoltage")).doubleValue(), 0.0001);
        assertEquals(100.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.controllerDcBusCurrent")).doubleValue(), 0.0001);
        assertEquals(100.0, ((Number) p.getDerivedFields().get("FUEL_CELL.fuelCellVoltage")).doubleValue(), 0.0001);
        assertEquals(50.0, ((Number) p.getDerivedFields().get("FUEL_CELL.fuelCellCurrent")).doubleValue(), 0.0001);
        assertEquals(12.0, ((Number) p.getDerivedFields().get("FUEL_CELL.fuelConsumptionRate")).doubleValue(), 0.0001);
        List<?> probeTemps = (List<?>) p.getDerivedFields().get("FUEL_CELL.probeTemperatures");
        assertEquals(65.0, ((Number) probeTemps.get(0)).doubleValue(), 0.0001);
        assertEquals(70.0, ((Number) probeTemps.get(1)).doubleValue(), 0.0001);
        assertEquals(50.0, ((Number) p.getDerivedFields().get("FUEL_CELL.hydrogenSystemMaxTemperature")).doubleValue(), 0.0001);
        assertEquals(20000.0, ((Number) p.getDerivedFields().get("FUEL_CELL.hydrogenMaxConcentration")).doubleValue(), 0.0001);
        assertEquals("启动状态", p.getDerivedFields().get("ENGINE.engineStatus"));
        assertEquals(1500.0, ((Number) p.getDerivedFields().get("ENGINE.crankshaftSpeed")).doubleValue(), 0.0001);
        assertEquals(8.0, ((Number) p.getDerivedFields().get("ENGINE.fuelConsumptionRate")).doubleValue(), 0.0001);
        assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        assertFalse(p.getDerivedFields().containsKey("POSITION.coordinateSystem"));
        assertEquals(3.3, ((Number) p.getDerivedFields().get("EXTREMUM.maxCellVoltage")).doubleValue(), 0.0001);
        assertEquals(25.0, ((Number) p.getDerivedFields().get("EXTREMUM.maxTemperature")).doubleValue(), 0.0001);
        assertEquals(0.0, ((Number) p.getDerivedFields().get("EXTREMUM.minTemperature")).doubleValue(), 0.0001);
        assertEquals(3.0, ((Number) p.getDerivedFields().get("ALARM.highestAlarmLevel")).doubleValue(), 0.0001);
        assertEquals(List.of(0), p.getDerivedFields().get("ALARM.generalAlarmFlags"));
        assertEquals(500.0, ((Number) p.getDerivedFields().get("ENERGY_STORAGE_VOLTAGE.subsystem1.packVoltage")).doubleValue(), 0.0001);
        assertEquals(100.0, ((Number) p.getDerivedFields().get("ENERGY_STORAGE_VOLTAGE.subsystem1.packCurrent")).doubleValue(), 0.0001);
        List<?> cellVoltages = (List<?>) p.getDerivedFields().get("ENERGY_STORAGE_VOLTAGE.subsystem1.cellVoltages");
        assertEquals(3.3, ((Number) cellVoltages.get(0)).doubleValue(), 0.0001);
        assertEquals(3.31, ((Number) cellVoltages.get(1)).doubleValue(), 0.0001);
        List<?> storageTemps = (List<?>) p.getDerivedFields().get("ENERGY_STORAGE_TEMPERATURE.subsystem1.probeTemperatures");
        assertEquals(20.0, ((Number) storageTemps.get(0)).doubleValue(), 0.0001);
        assertEquals(22.0, ((Number) storageTemps.get(1)).doubleValue(), 0.0001);
        assertEquals("0908", p.getDerivedFields().get("CUSTOM.customData"));
    }

    @Test
    @DisplayName("版本隔离：相同数据体按 ## 与 $$ 不同版本解释（2016 0x07 报警 vs 2025 0x07 电压）")
    void versionIsolation() {
        byte[] data = realtime2016(alarm2016(2, 0x2L));
        GbPacket p2016 = parser.parse(wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN, data));
        assertTrue(p2016.isParseSuccess());
        assertEquals("ALARM", p2016.firstItemOfType(0x07).getTypeName());
        assertEquals(2.0, ((Number) p2016.getDerivedFields().get("ALARM.highestAlarmLevel")).doubleValue(), 0.0001);

        byte[] data2025 = realtime2025(alarm2025(2, 0x2L));
        GbPacket p2025 = parser.parse(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, data2025));
        assertTrue(p2025.isParseSuccess());
        assertEquals("ALARM", p2025.firstItemOfType(0x06).getTypeName());
        assertNull(p2025.firstItemOfType(0x07));
    }

    @Test
    @DisplayName("2016 不支持 2025 命令/信息类型（0x09 激活/0x30 电堆）")
    void unsupported2025OnlyFeaturesIn2016() {
        byte[] data = realtime2016(item(0x30, b().u8(1).u8(1).u16(1000).build()));
        GbPacket p = parser.parse(wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN, data));
        assertFalse(p.isParseSuccess());
        assertEquals("UNSUPPORTED_INFO_TYPE", p.getErrorCode());
        assertTrue(p.hasIssue("UNSUPPORTED_INFO_TYPE"));

        byte[] activation = wrap(ProtocolVersion.V2016, 0x09, 0xFE, VIN, new byte[]{1, 2, 3});
        GbPacket act = parser.parse(activation);
        assertFalse(act.isParseSuccess());
        assertEquals("UNSUPPORTED_COMMAND", act.getErrorCode());
    }

    @Test
    @DisplayName("2016 应答码限制：0x04~0x07 为非法应答码")
    void ackFlag2016Range() {
        byte[] data = wrap(ProtocolVersion.V2016, 0x02, 0x04, VIN, realtime2016(vehicle2016()));
        GbPacket p = parser.parse(data);
        assertTrue(p.hasIssue("INVALID_ACK_FLAG"));
        byte[] ok = wrap(ProtocolVersion.V2016, 0x02, 0xFE, VIN, realtime2016(vehicle2016()));
        GbPacket okP = parser.parse(ok);
        assertFalse(okP.hasIssue("INVALID_ACK_FLAG"));
        assertTrue(okP.isParseSuccess());
    }
}
