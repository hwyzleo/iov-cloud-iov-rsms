package net.hwyz.iov.cloud.iov.rsms.service.support;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * 测试报文构造器：手工写入原始字段，避免依赖被测解析器逻辑。
 */
public final class GbTestData {

    public static final String VIN = "LVGBY23E3LG000001";
    public static final String VIN2 = "LVGBY23E3LG000002";
    public static final Instant TIME = LocalDateTime.of(2025, 6, 1, 12, 0, 0).toInstant(ZoneOffset.ofHours(8));

    private GbTestData() {
    }

    public static final class B {
        private final List<Byte> bytes = new ArrayList<>();

        public B u8(int v) { bytes.add((byte) (v & 0xFF)); return this; }
        public B u16(int v) { bytes.add((byte) ((v >> 8) & 0xFF)); bytes.add((byte) (v & 0xFF)); return this; }
        public B u32(long v) {
            bytes.add((byte) ((v >> 24) & 0xFF)); bytes.add((byte) ((v >> 16) & 0xFF));
            bytes.add((byte) ((v >> 8) & 0xFF)); bytes.add((byte) (v & 0xFF)); return this;
        }
        public B raw(byte[] raw) { for (byte b : raw) bytes.add(b); return this; }
        public B ascii(String s, int length) {
            byte[] src = s.getBytes(StandardCharsets.US_ASCII);
            for (int i = 0; i < length; i++) bytes.add(i < src.length ? src[i] : 0);
            return this;
        }
        public B time(Instant instant) { return raw(Gb32960Encoder.time6(instant)); }
        public byte[] build() {
            byte[] out = new byte[bytes.size()];
            for (int i = 0; i < out.length; i++) out[i] = bytes.get(i);
            return out;
        }
    }

    public static B b() { return new B(); }
    public static B time() { return b().time(TIME); }

    public static byte[] wrap(ProtocolVersion version, int command, int ack, String vin, byte[] data) {
        return Gb32960Encoder.encode(version, command, ack, vin, 0x01, data);
    }

    public static byte[] realtime2025(byte[]... items) {
        B b = time();
        for (byte[] item : items) b.raw(item);
        return b.build();
    }

    public static byte[] realtime2016(byte[]... items) {
        return realtime2025(items);
    }

    public static byte[] item(int type, byte[] body) {
        return b().u8(type).raw(body).build();
    }

    public static byte[] vehicle2025() {
        return item(0x01, b().u8(0x01).u8(0x03).u8(0x01).u16(1234).u32(100000).u16(3000)
                .u16(30000).u8(80).u8(1).u8(0x2E).u16(5000).build());
    }

    public static byte[] vehicle2016() {
        return item(0x01, b().u8(0x02).u8(0x04).u8(0x01).u16(2000).u32(100000).u16(5000)
                .u16(11000).u8(55).u8(2).u8(0x0E).u16(1000).u8(50).u8(0x65).build());
    }

    public static byte[] motor2025() {
        return item(0x02, b().u8(1).u8(1).u8(1).u8(80).u16(33000).u32(210000).u8(70).build());
    }

    public static byte[] motor2016() {
        return item(0x02, b().u8(1).u8(1).u8(1).u8(80).u16(21000).u16(25000).u8(70)
                .u16(3500).u16(11000).build());
    }

    public static byte[] fuelHydrogen2025() {
        return item(0x03, b().u16(70).u8(2).u16(10000).u8(3).u16(700).u8(4).u8(1).u8(60).u8(55).build());
    }

    public static byte[] fuelCell2016() {
        return item(0x03, b().u16(1000).u16(500).u16(1200).u16(2).u8(105).u8(110).u16(900)
                .u8(2).u16(20000).u8(3).u16(500).u8(4).u8(1).build());
    }

    public static byte[] engine2025() {
        return item(0x04, b().u16(1500).build());
    }

    public static byte[] engine2016() {
        return item(0x04, b().u8(1).u16(1500).u16(800).build());
    }

    public static byte[] position2025() {
        return item(0x05, b().u8(0x00).u8(1).u32(121473700).u32(31230400).build());
    }

    public static byte[] position2016() {
        return item(0x05, b().u8(0x00).u32(121473700).u32(31230400).build());
    }

    public static byte[] alarm2025(int level, long flags) {
        return item(0x06, b().u8(level).u32(flags).u8(1).u32(0x11223344L).u8(0).u8(0).u8(0)
                .u8(1).u8(1).u8(level).build());
    }

    public static byte[] alarm2016(int level, long flags) {
        return item(0x07, b().u8(level).u32(flags).u8(1).u32(0x11223344L).u8(0).u8(0).u8(0).build());
    }

    public static byte[] minParallelVoltage2025() {
        return item(0x07, b().u8(1).u8(1).u16(3000).u16(30000).u16(2).u16(3300).u16(3305).build());
    }

    public static byte[] batteryTemp2025() {
        return item(0x08, b().u8(1).u8(1).u16(2).u8(65).u8(66).build());
    }

    public static byte[] fuelStack2025() {
        return item(0x30, b().u8(1).u8(1).u16(1000).u16(500).u16(1100).u16(1200).u8(60)
                .u16(2).u8(70).u8(75).build());
    }

    public static byte[] superCap2025() {
        return item(0x31, b().u8(1).u16(500).u16(31000).u16(2).u16(2500).u16(2510).u16(2).u8(45).u8(46).build());
    }

    public static byte[] superCapExtremum2025() {
        return item(0x32, b().u8(1).u16(2).u16(2510).u8(1).u16(1).u16(2500).u8(1).u16(2).u8(46)
                .u8(1).u16(1).u8(45).build());
    }

    public static byte[] custom(int... data) {
        B body = b().u16(data.length);
        for (int d : data) body.u8(d);
        return item(0x80, body.build());
    }

    public static byte[] signature2025(int type, byte[] r, byte[] s) {
        B b = b().u8(0xFF).u8(type).u16(r.length).raw(r).u16(s.length).raw(s);
        return b.build();
    }

    public static byte[] extremum2016() {
        return item(0x06, b().u8(1).u8(2).u16(3300).u8(2).u8(3).u16(3200)
                .u8(1).u8(4).u8(65).u8(2).u8(5).u8(40).build());
    }

    public static byte[] energyVoltage2016() {
        return item(0x08, b().u8(1).u8(1).u16(5000).u16(11000).u16(100).u16(1).u8(2)
                .u16(3300).u16(3310).build());
    }

    public static byte[] energyTemp2016() {
        return item(0x09, b().u8(1).u8(1).u16(2).u8(60).u8(62).build());
    }

    public static byte[] login2025() {
        return time().u16(1).ascii("89860412345678901234", 20).u8(1).u8(2)
                .ascii("123456789012345678901234", 24).ascii("223456789012345678901234", 24).build();
    }

    public static byte[] login2016() {
        return time().u16(2).ascii("89860412345678901234", 20).u8(1).u8(4).ascii("ABCD", 4).build();
    }
}
