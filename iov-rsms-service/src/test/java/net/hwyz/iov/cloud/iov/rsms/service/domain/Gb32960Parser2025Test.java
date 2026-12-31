package net.hwyz.iov.cloud.iov.rsms.service.domain;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.FieldQuality;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.FieldValue;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("GB/T 32960-2025 解析器（含黄金报文/特殊值/异常）")
class Gb32960Parser2025Test {

    private final Gb32960Parser parser = new Gb32960Parser();

    @Test
    @DisplayName("黄金报文：2025 车辆登入（$$ 起始符/BCC/登录字段/电池包编码）")
    void goldenLogin2025() {
        String hex = "242401fe4c56474259323345334c4730303030303101004e1906010c000000013839383630343132333435363738393031323334010231323334353637383930313233343536373839303132333432323334353637383930313233343536373839303132333496";
        GbPacket p = parser.parse(HexUtils.fromHex(hex));
        assertTrue(p.isParseSuccess());
        assertEquals(ProtocolVersion.V2025, p.getVersion());
        assertEquals(1, p.getCommandFlag());
        assertEquals(CommandFlag.VEHICLE_LOGIN.getType(), p.getMessageType());
        assertEquals(0xFE, p.getAckFlag());
        assertEquals(AckFlag.COMMAND.name(), p.getAckName());
        assertEquals("LVGBY23E3LG000001", p.getVin());
        assertEquals(1, p.getEncryptionMethod());
        assertEquals(78, p.getDataLength());
        assertTrue(p.isChecksumValid());
        assertEquals(TIME, p.getSamplingTime());
        assertEquals(1L, ((Number) p.getCommandFields().get("loginSequence")).longValue());
        assertEquals("89860412345678901234", p.getCommandFields().get("iccid"));
        assertEquals(1, ((Number) p.getCommandFields().get("bmsCount")).intValue());
        assertEquals(2, ((Number) p.getCommandFields().get("bms1.packCount")).intValue());
        assertEquals("123456789012345678901234", p.getCommandFields().get("bms1.pack1.code"));
        assertEquals("223456789012345678901234", p.getCommandFields().get("bms1.pack2.code"));
        assertEquals(2.0, ((Number) p.getDerivedFields().get("batteryPackTotal")).doubleValue(), 0.0001);
    }

    @Test
    @DisplayName("黄金报文：2025 实时信息（整车/位置/报警/最小并联电压/温度/签名）")
    void goldenRealtime2025() {
        String hex = "242402fe4c56474259323345334c473030303030320100531906010c00000101030104d2000186a00bb8753050012e1388050001073d8aa401dc89c006020000000201112233440000000101020701010bb8753000020ce40ce908010100024142ff010002aabb0002ccdda9";
        GbPacket p = parser.parse(HexUtils.fromHex(hex));
        assertTrue(p.isParseSuccess());
        assertEquals(ProtocolVersion.V2025, p.getVersion());
        assertEquals(CommandFlag.REALTIME.getType(), p.getMessageType());
        assertEquals(VIN2, p.getVin());
        assertEquals(TIME, p.getSamplingTime());
        assertEquals(5, p.getInfoItems().size());
        assertEquals(123.4, ((Number) p.getDerivedFields().get("VEHICLE.speed")).doubleValue(), 0.0001);
        assertEquals(10000.0, ((Number) p.getDerivedFields().get("VEHICLE.totalOdometer")).doubleValue(), 0.0001);
        assertEquals(300.0, ((Number) p.getDerivedFields().get("VEHICLE.totalVoltage")).doubleValue(), 0.0001);
        assertEquals(0.0, ((Number) p.getDerivedFields().get("VEHICLE.totalCurrent")).doubleValue(), 0.0001);
        assertEquals(80.0, ((Number) p.getDerivedFields().get("VEHICLE.soc")).doubleValue(), 0.0001);
        assertEquals("车辆启动状态", p.getDerivedFields().get("VEHICLE.vehicleStatus"));
        assertEquals(121.4737, ((Number) p.getDerivedFields().get("POSITION.longitude")).doubleValue(), 0.0001);
        assertEquals(31.2304, ((Number) p.getDerivedFields().get("POSITION.latitude")).doubleValue(), 0.0001);
        assertEquals("WGS84", p.getDerivedFields().get("POSITION.coordinateSystem"));
        assertEquals(2.0, ((Number) p.getDerivedFields().get("ALARM.highestAlarmLevel")).doubleValue(), 0.0001);
        assertEquals(List.of(1), p.getDerivedFields().get("ALARM.generalAlarmFlags"));
        List<?> voltages = (List<?>) p.getDerivedFields().get("BATTERY_MIN_PARALLEL_VOLTAGE.pack1.minParallelUnitVoltages");
        assertEquals(3.3, ((Number) voltages.get(0)).doubleValue(), 0.0001);
        assertEquals(3.305, ((Number) voltages.get(1)).doubleValue(), 0.0001);
        List<?> temps = (List<?>) p.getDerivedFields().get("BATTERY_TEMPERATURE.pack1.probeTemperatures");
        assertEquals(25.0, ((Number) temps.get(0)).doubleValue(), 0.0001);
        assertEquals(26.0, ((Number) temps.get(1)).doubleValue(), 0.0001);
        assertNotNull(p.getSignature());
        assertTrue(p.getSignature().isPresent());
        assertEquals(1, p.getSignature().getSignatureType());
        assertEquals("SM2", p.getSignature().getSignatureTypeName());
        assertEquals(2, p.getSignature().getRLength());
        assertEquals("aabb", p.getSignature().getRHex());
        assertEquals("ccdd", p.getSignature().getSHex());
    }

    @Test
    @DisplayName("2025 全部信息类型：0x01~0x08/0x30/0x31/0x32/0x80 自定义")
    void allInfoTypes2025() {
        byte[] data = realtime2025(vehicle2025(), motor2025(), fuelHydrogen2025(), engine2025(),
                position2025(), alarm2025(3, 0x0000000AL), minParallelVoltage2025(), batteryTemp2025(),
                fuelStack2025(), superCap2025(), superCapExtremum2025(), custom(1, 2, 3));
        GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, data));
        assertTrue(p.isParseSuccess());
        assertEquals(12, p.getInfoItems().size());
        assertEquals(1000.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.speed")).doubleValue(), 0.0001);
        assertEquals(1000.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.torque")).doubleValue(), 0.0001);
        assertEquals(40.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.controllerTemperature")).doubleValue(), 0.0001);
        assertEquals(30.0, ((Number) p.getDerivedFields().get("DRIVE_MOTOR.motor1.temperature")).doubleValue(), 0.0001);
        assertEquals(30.0, ((Number) p.getDerivedFields().get("FUEL_CELL_HYDROGEN.hydrogenSystemMaxTemperature")).doubleValue(), 0.0001);
        assertEquals(1.0, ((Number) p.getDerivedFields().get("FUEL_CELL_HYDROGEN.hydrogenMaxConcentration")).doubleValue(), 0.0001);
        assertEquals(70.0, ((Number) p.getDerivedFields().get("FUEL_CELL_HYDROGEN.hydrogenMaxPressure")).doubleValue(), 0.0001);
        assertEquals(15.0, ((Number) p.getDerivedFields().get("FUEL_CELL_HYDROGEN.hvDcdcControllerTemperature")).doubleValue(), 0.0001);
        assertEquals(1500.0, ((Number) p.getDerivedFields().get("ENGINE.crankshaftSpeed")).doubleValue(), 0.0001);
        assertEquals(100.0, ((Number) p.getDerivedFields().get("FUEL_CELL_STACK.stack1.voltage")).doubleValue(), 0.0001);
        assertEquals(10.0, ((Number) p.getDerivedFields().get("FUEL_CELL_STACK.stack1.hydrogenInletPressure")).doubleValue(), 0.0001);
        assertEquals(20.0, ((Number) p.getDerivedFields().get("FUEL_CELL_STACK.stack1.airInletTemperature")).doubleValue(), 0.0001);
        assertEquals(50.0, ((Number) p.getDerivedFields().get("SUPER_CAPACITOR.totalVoltage")).doubleValue(), 0.0001);
        assertEquals(100.0, ((Number) p.getDerivedFields().get("SUPER_CAPACITOR.totalCurrent")).doubleValue(), 0.0001);
        List<?> capVoltages = (List<?>) p.getDerivedFields().get("SUPER_CAPACITOR.cellVoltages");
        assertEquals(2.5, ((Number) capVoltages.get(0)).doubleValue(), 0.0001);
        assertEquals(2.51, ((Number) capVoltages.get(1)).doubleValue(), 0.0001);
        assertEquals(2.51, ((Number) p.getDerivedFields().get("SUPER_CAPACITOR_EXTREMUM.maxCellVoltage")).doubleValue(), 0.0001);
        assertEquals(6.0, ((Number) p.getDerivedFields().get("SUPER_CAPACITOR_EXTREMUM.maxTemperature")).doubleValue(), 0.0001);
        assertEquals("010203", p.getDerivedFields().get("CUSTOM.customData"));
        assertEquals(3, ((Number) p.getDerivedFields().get("ALARM.highestAlarmLevel")).doubleValue(), 0.0001);
    }

    @Test
    @DisplayName("特殊值 0xFE/0xFF 不误当正常值，保留 raw 且 derived=null")
    void specialValues() {
        byte[] vehicleBody = b().u8(0x01).u8(0x03).u8(0x01)
                .u16(0xFFFE).u32(0xFFFFFFFEL).u16(0xFFFF).u16(0xFFFE).u8(0xFF).u8(0xFE).u8(0x2E).u16(0xFFFE).build();
        byte[] data = realtime2025(item(0x01, vehicleBody));
        GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, data));
        assertTrue(p.isParseSuccess());
        FieldValue speed = p.getFieldValues().get("VEHICLE.speed");
        assertEquals(FieldQuality.ABNORMAL.name(), speed.getQuality());
        assertEquals(0xFFFEL, ((Number) speed.getRaw()).longValue());
        assertNull(speed.getDerived());
        assertEquals(FieldQuality.ABNORMAL.name(), p.getFieldValues().get("VEHICLE.totalOdometer").getQuality());
        assertNull(p.getFieldValues().get("VEHICLE.totalOdometer").getDerived());
        assertEquals(FieldQuality.INVALID.name(), p.getFieldValues().get("VEHICLE.totalVoltage").getQuality());
        assertNull(p.getFieldValues().get("VEHICLE.totalVoltage").getDerived());
        assertEquals(FieldQuality.INVALID.name(), p.getFieldValues().get("VEHICLE.soc").getQuality());
        assertNull(p.getFieldValues().get("VEHICLE.soc").getDerived());
        assertEquals(FieldQuality.ABNORMAL.name(), p.getFieldValues().get("VEHICLE.dcdcStatus").getQuality());
        assertEquals(FieldQuality.ABNORMAL.name(), p.getFieldValues().get("VEHICLE.insulationResistance").getQuality());
        assertNull(p.getDerivedFields().get("VEHICLE.speed"));
    }

    @Test
    @DisplayName("异常：BCC 错误/长度不一致/起始符非法/版本不匹配/加密不支持/ACK 非法")
    void structuralErrors() {
        byte[] good = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(vehicle2025()));

        byte[] badBcc = good.clone();
        badBcc[badBcc.length - 1] ^= 0x01;
        GbPacket bccP = parser.parse(badBcc);
        assertFalse(bccP.isParseSuccess());
        assertFalse(bccP.isChecksumValid());
        assertEquals("INVALID_BCC", bccP.getErrorCode());
        assertTrue(bccP.hasIssue("INVALID_BCC"));
        assertNotNull(bccP.firstItemOfType(0x01), "BCC 错误仍保留可解析字段与原始 bytes");

        byte[] truncated = new byte[good.length - 5];
        System.arraycopy(good, 0, truncated, 0, truncated.length);
        GbPacket lenP = parser.parse(truncated);
        assertFalse(lenP.isParseSuccess());
        assertEquals("INVALID_LENGTH", lenP.getErrorCode());
        assertTrue(lenP.hasIssue("INVALID_LENGTH"));

        byte[] invalidStart = good.clone();
        invalidStart[0] = 'X';
        invalidStart[1] = 'X';
        GbPacket startP = parser.parse(invalidStart);
        assertFalse(startP.isParseSuccess());
        assertFalse(startP.isVersionDetected());
        assertEquals("INVALID_START", startP.getErrorCode());

        GbPacket mismatch = parser.parse(good, ProtocolVersion.V2016);
        assertTrue(mismatch.hasIssue("VERSION_MISMATCH"));
        assertEquals(ProtocolVersion.V2025, mismatch.getVersion());

        byte[] encrypted = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, realtime2025(vehicle2025()));
        encrypted[21] = 0x03;
        GbPacket encP = parser.parse(encrypted);
        assertFalse(encP.isParseSuccess());
        assertEquals("UNSUPPORTED_ENCRYPTION", encP.getErrorCode());
        assertTrue(encP.hasIssue("UNSUPPORTED_ENCRYPTION"));

        byte[] badAck = wrap(ProtocolVersion.V2025, 0x02, 0x09, VIN, realtime2025(vehicle2025()));
        GbPacket ackP = parser.parse(badAck);
        assertTrue(ackP.hasIssue("INVALID_ACK_FLAG"));
        assertEquals(0x09, ackP.getAckFlag());
    }

    @Test
    @DisplayName("命令：补发/登出/心跳/校时/平台登入登出/激活/激活应答/密钥交换/查询设置控制")
    void commandFamilies() {
        byte[] rtData = realtime2025(vehicle2025());
        GbPacket resend = parser.parse(wrap(ProtocolVersion.V2025, 0x03, 0xFE, VIN, rtData));
        assertTrue(resend.isParseSuccess());
        assertEquals(CommandFlag.RESEND.getType(), resend.getMessageType());
        assertEquals(1, resend.getInfoItems().size());

        GbPacket logout = parser.parse(wrap(ProtocolVersion.V2025, 0x04, 0xFE, VIN, time().u16(7).build()));
        assertTrue(logout.isParseSuccess());
        assertEquals(CommandFlag.VEHICLE_LOGOUT.getType(), logout.getMessageType());
        assertEquals(7.0, ((Number) logout.getDerivedFields().get("logoutSequence")).doubleValue(), 0.0001);

        GbPacket heartbeat = parser.parse(wrap(ProtocolVersion.V2025, 0x07, 0xFE, VIN, new byte[0]));
        assertTrue(heartbeat.isParseSuccess());
        assertEquals(CommandFlag.HEARTBEAT.getType(), heartbeat.getMessageType());
        assertTrue(heartbeat.getInfoItems().isEmpty());

        GbPacket timeSync = parser.parse(wrap(ProtocolVersion.V2025, 0x08, 0xFE, VIN, new byte[0]));
        assertTrue(timeSync.isParseSuccess());
        assertEquals(CommandFlag.TIME_SYNC.getType(), timeSync.getMessageType());

        byte[] platformLoginData = time().u16(3).ascii("PLAT_USER", 12).ascii("SecretPassword1234", 20)
                .u8(0x01).build();
        GbPacket platformLogin = parser.parse(wrap(ProtocolVersion.V2025, 0x05, 0xFE, VIN, platformLoginData));
        assertTrue(platformLogin.isParseSuccess());
        assertEquals("PLAT_USER", platformLogin.getCommandFields().get("username"));
        assertEquals("******", platformLogin.getCommandFields().get("password"));
        assertEquals("不加密", platformLogin.getDerivedFields().get("encryptionRule"));

        GbPacket platformLogout = parser.parse(wrap(ProtocolVersion.V2025, 0x06, 0xFE, VIN, time().u16(3).build()));
        assertTrue(platformLogout.isParseSuccess());
        assertEquals(3.0, ((Number) platformLogout.getDerivedFields().get("platformLogoutSequence")).doubleValue(), 0.0001);

        byte[] pubKey = new byte[]{0x01, 0x02, 0x03};
        byte[] sig = b().u8(0x01).u16(2).raw(new byte[]{0x11, 0x22}).u16(2).raw(new byte[]{0x33, 0x44}).build();
        byte[] activationData = time().ascii("CHIP123456789012", 16).u16(pubKey.length).raw(pubKey)
                .ascii(VIN, 17).raw(sig).build();
        GbPacket activation = parser.parse(wrap(ProtocolVersion.V2025, 0x09, 0xFE, VIN, activationData));
        assertTrue(activation.isParseSuccess());
        assertEquals("CHIP123456789012", activation.getCommandFields().get("chipId"));
        assertEquals("010203", activation.getCommandFields().get("publicKey"));
        assertEquals(VIN, activation.getCommandFields().get("activationVin"));
        assertNotNull(activation.getSignature());
        assertEquals("1122", activation.getSignature().getRHex());

        GbPacket actAck = parser.parse(wrap(ProtocolVersion.V2025, 0x0A, 0xFE, VIN, b().u8(1).u8(0).build()));
        assertTrue(actAck.isParseSuccess());
        assertEquals("激活成功", actAck.getDerivedFields().get("activationStatus"));

        Instant expire = TIME.plusSeconds(3600);
        byte[] keyData = b().u8(0x03).u16(4).raw(new byte[]{1, 2, 3, 4}).time(TIME).time(expire).build();
        GbPacket keyExchange = parser.parse(wrap(ProtocolVersion.V2025, 0x0B, 0xFE, VIN, keyData));
        assertTrue(keyExchange.isParseSuccess());
        assertEquals("AES", keyExchange.getDerivedFields().get("keyType"));
        assertEquals("******", keyExchange.getCommandFields().get("keyMaterial"));
        assertTrue(keyExchange.getCommandFields().containsKey("keyExpireTime"));

        byte[] queryData = time().u8(2).u8(0x02).u8(0x09).build();
        GbPacket query = parser.parse(wrap(ProtocolVersion.V2025, 0x80, 0xFE, VIN, queryData));
        assertTrue(query.isParseSuccess());
        assertEquals(List.of(2, 9), query.getCommandFields().get("parameterIds"));

        byte[] settingData = time().u8(1).u8(0x02).u8(10).build();
        GbPacket setting = parser.parse(wrap(ProtocolVersion.V2025, 0x81, 0xFE, VIN, settingData));
        assertTrue(setting.isParseSuccess());
        assertEquals(10.0, ((Number) setting.getDerivedFields().get("parameter0.value")).doubleValue(), 0.0001);

        byte[] controlData = time().u8(0x06).u8(3).build();
        GbPacket control = parser.parse(wrap(ProtocolVersion.V2025, 0x82, 0xFE, VIN, controlData));
        assertTrue(control.isParseSuccess());
        assertEquals("车载终端报警/预警", control.getDerivedFields().get("controlCommandId"));
        assertEquals("3级报警", control.getDerivedFields().get("warningLevel"));
    }

    @Test
    @DisplayName("无 0xFF 标识的签名信息也能识别并保留")
    void signatureWithoutMarker() {
        byte[] sig = b().u8(0x02).u16(2).raw(new byte[]{0x0A, 0x0B}).u16(2).raw(new byte[]{0x0C, 0x0D}).build();
        byte[] data = realtime2025(vehicle2025(), sig);
        GbPacket p = parser.parse(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN, data));
        assertTrue(p.isParseSuccess());
        assertNotNull(p.getSignature());
        assertEquals(2, p.getSignature().getSignatureType());
        assertEquals("RSA", p.getSignature().getSignatureTypeName());
        assertEquals("0a0b", p.getSignature().getRHex());
        assertEquals("0c0d", p.getSignature().getSHex());
    }
}
