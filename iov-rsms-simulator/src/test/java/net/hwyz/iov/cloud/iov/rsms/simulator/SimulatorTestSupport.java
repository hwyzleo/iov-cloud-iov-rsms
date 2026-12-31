package net.hwyz.iov.cloud.iov.rsms.simulator;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

final class SimulatorTestSupport {
    static final String VIN = "LVGBY23E3LG000001";
    static final Instant TIME = LocalDateTime.of(2025, 6, 1, 12, 0, 0).toInstant(ZoneOffset.ofHours(8));

    private SimulatorTestSupport() {
    }

    static byte[] loginFrame(String identifier, String username, String password, int rule) {
        byte[] data = GbFrameUtils.platformLoginData(Gb32960Encoder.time6(TIME), 1, username, password, rule);
        return Gb32960Encoder.encode(ProtocolVersion.V2025, 0x05, 0xFE, identifier, 0x01, data);
    }

    static byte[] vehicleItem() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x01);
        out.write(0x01); // 启动
        out.write(0x03); // 未充电
        out.write(0x01); // 纯电
        out.write(0x04); out.write(0xD2); // speed 1234
        out.write(0x00); out.write(0x01); out.write(0x86); out.write(0xA0); // odometer
        out.write(0x0B); out.write(0xB8); // totalVoltage 3000
        out.write(0x75); out.write(0x30); // totalCurrent
        out.write(80);   // soc
        out.write(1);    // dcdc
        out.write(0x2E); // gear
        out.write(0x13); out.write(0x88); // insulation
        return out.toByteArray();
    }

    static byte[] batteryVoltageItem() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x07); // type 2025 动力蓄电池最小并联单元电压
        out.write(1);    // packCount
        out.write(1);    // packNo
        out.write(0x0B); out.write(0xB8); // packVoltage
        out.write(0x75); out.write(0x30); // packCurrent
        out.write(0x00); out.write(0x01); // n=1
        out.write(0x0E); out.write(0x74); // 3.700V
        return out.toByteArray();
    }

    static byte[] alarmItem(int level, long flags) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x06);
        out.write(level);
        out.write((int) ((flags >> 24) & 0xFF)); out.write((int) ((flags >> 16) & 0xFF));
        out.write((int) ((flags >> 8) & 0xFF)); out.write((int) (flags & 0xFF));
        out.write(0); out.write(0); out.write(0); out.write(0); out.write(0);
        return out.toByteArray();
    }

    static byte[] realtimeData(Instant time, byte[]... items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(Gb32960Encoder.time6(time));
        for (byte[] item : items) out.writeBytes(item);
        return out.toByteArray();
    }

    static byte[] realtimeFrame(Instant time, byte[]... items) {
        return Gb32960Encoder.encode(ProtocolVersion.V2025, 0x02, 0xFE, VIN, 0x01,
                realtimeData(time, items));
    }

    static byte[] heartbeatFrame() {
        return Gb32960Encoder.encode(ProtocolVersion.V2025, 0x07, 0xFE, "UNIQ001", 0x01, new byte[0]);
    }

    static byte[] logoutFrame() {
        byte[] data = GbFrameUtils.platformLogoutData(Gb32960Encoder.time6(TIME), 1);
        return Gb32960Encoder.encode(ProtocolVersion.V2025, 0x06, 0xFE, "UNIQ001", 0x01, data);
    }

    static SimSession newSession(String source) {
        return SimSession.builder().sessionId("S-" + source).remoteAddress(source + ":12345")
                .connectedAt(TIME).lastActivityAt(TIME).loggedIn(false).frameCount(0).status("CONNECTED").build();
    }
}
