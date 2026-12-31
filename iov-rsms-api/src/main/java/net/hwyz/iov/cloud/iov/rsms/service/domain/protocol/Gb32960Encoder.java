package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/**
 * GB/T 32960.3 报文编码器（用于应答构造与测试报文生成）。
 */
public final class Gb32960Encoder {

    private static final ZoneOffset BEIJING = ZoneOffset.ofHours(8);

    private Gb32960Encoder() {
    }

    public static byte[] encode(ProtocolVersion version, int commandFlag, int ackFlag, String vin,
                                int encryptionMethod, byte[] dataUnit) {
        if (version == null) {
            throw new IllegalArgumentException("version required");
        }
        if (vin == null || vin.length() > 17) {
            throw new IllegalArgumentException("VIN must be <= 17 chars");
        }
        byte[] data = dataUnit == null ? new byte[0] : dataUnit;
        ByteArrayOutputStream out = new ByteArrayOutputStream(24 + data.length + 1);
        out.write(version.getStartSymbol().charAt(0));
        out.write(version.getStartSymbol().charAt(1));
        out.write(commandFlag & 0xFF);
        out.write(ackFlag & 0xFF);
        byte[] vinBytes = new byte[17];
        byte[] src = vin.getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(src, 0, vinBytes, 0, Math.min(src.length, 17));
        out.writeBytes(vinBytes);
        out.write(encryptionMethod & 0xFF);
        out.write((data.length >> 8) & 0xFF);
        out.write(data.length & 0xFF);
        out.writeBytes(data);
        byte[] withoutCheck = out.toByteArray();
        int bcc = 0;
        for (int i = 2; i < withoutCheck.length; i++) {
            bcc ^= (withoutCheck[i] & 0xFF);
        }
        out.write(bcc);
        return out.toByteArray();
    }

    /**
     * 服务端应答：变更应答标志、保留报文时间（数据单元前6字节）、删除其余内容并重算 BCC。
     */
    public static byte[] buildAck(byte[] requestRaw, int ackFlag) {
        if (requestRaw == null || requestRaw.length < 25) {
            throw new IllegalArgumentException("request packet too short");
        }
        ProtocolVersion version = ProtocolVersion.fromStart(requestRaw).orElseThrow(
                () -> new IllegalArgumentException("invalid start symbol"));
        int command = requestRaw[2] & 0xFF;
        String vin = new String(requestRaw, 4, 17, StandardCharsets.US_ASCII).trim();
        int encryption = requestRaw[21] & 0xFF;
        int dataLen = ((requestRaw[22] & 0xFF) << 8) | (requestRaw[23] & 0xFF);
        int available = Math.max(0, Math.min(dataLen, requestRaw.length - 25));
        byte[] dataUnit = new byte[Math.min(6, available)];
        if (dataUnit.length > 0) {
            System.arraycopy(requestRaw, 24, dataUnit, 0, dataUnit.length);
        }
        return encode(version, command, ackFlag, vin, encryption, dataUnit);
    }

    public static byte[] time6(Instant instant) {
        LocalDateTime ldt = LocalDateTime.ofInstant(instant, BEIJING);
        return new byte[]{
                (byte) (ldt.getYear() - 2000),
                (byte) ldt.getMonthValue(),
                (byte) ldt.getDayOfMonth(),
                (byte) ldt.getHour(),
                (byte) ldt.getMinute(),
                (byte) ldt.getSecond()
        };
    }

    public static byte[] u16(int value) {
        return new byte[]{(byte) ((value >> 8) & 0xFF), (byte) (value & 0xFF)};
    }

    public static byte[] u32(long value) {
        return new byte[]{
                (byte) ((value >> 24) & 0xFF),
                (byte) ((value >> 16) & 0xFF),
                (byte) ((value >> 8) & 0xFF),
                (byte) (value & 0xFF)
        };
    }

    public static int bcc(byte[] packet) {
        int bcc = 0;
        for (int i = 2; i < packet.length - 1; i++) {
            bcc ^= (packet[i] & 0xFF);
        }
        return bcc;
    }
}
