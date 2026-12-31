package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import java.nio.charset.StandardCharsets;

/** GB/T 32960 帧公共工具。 */
public final class GbFrameUtils {

    private GbFrameUtils() {
    }

    public static int bcc(byte[] frame) {
        if (frame == null || frame.length < 3) {
            return 0;
        }
        int bcc = 0;
        for (int i = 2; i < frame.length - 1; i++) {
            bcc ^= (frame[i] & 0xFF);
        }
        return bcc;
    }

    public static boolean bccValid(byte[] frame) {
        return frame != null && frame.length >= 25 && bcc(frame) == (frame[frame.length - 1] & 0xFF);
    }

    public static byte[] asciiFixed(String value, int length) {
        byte[] out = new byte[length];
        if (value != null) {
            byte[] src = value.getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(src, 0, out, 0, Math.min(src.length, length));
        }
        return out;
    }

    public static String asciiTrim(byte[] data, int offset, int length) {
        int len = 0;
        while (len < length && offset + len < data.length && data[offset + len] != 0) {
            len++;
        }
        return new String(data, offset, len, StandardCharsets.US_ASCII).trim();
    }

    /**
     * 平台登入数据单元（表29 / 2016 表21）：时间6 + 流水号2 + 用户名12 + 密码20 + 加密规则1 = 41 字节。
     */
    public static byte[] platformLoginData(byte[] time6, int loginSequence, String username, String password,
                                           int encryptionRule) {
        byte[] out = new byte[41];
        System.arraycopy(time6, 0, out, 0, 6);
        out[6] = (byte) ((loginSequence >> 8) & 0xFF);
        out[7] = (byte) (loginSequence & 0xFF);
        System.arraycopy(asciiFixed(username, 12), 0, out, 8, 12);
        System.arraycopy(asciiFixed(password, 20), 0, out, 20, 20);
        out[40] = (byte) (encryptionRule & 0xFF);
        return out;
    }

    /** 平台登出数据单元（表30 / 2016 表22）：登出时间6 + 流水号2。 */
    public static byte[] platformLogoutData(byte[] time6, int loginSequence) {
        byte[] out = new byte[8];
        System.arraycopy(time6, 0, out, 0, 6);
        out[6] = (byte) ((loginSequence >> 8) & 0xFF);
        out[7] = (byte) (loginSequence & 0xFF);
        return out;
    }
}
