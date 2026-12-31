package net.hwyz.iov.cloud.iov.rsms.service.common.util;

public final class HexUtils {

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private HexUtils() {
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null) {
            return null;
        }
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }

    public static String toHex(byte[] bytes, int from, int length) {
        if (bytes == null) {
            return null;
        }
        byte[] sub = new byte[Math.max(0, length)];
        if (length > 0) {
            System.arraycopy(bytes, from, sub, 0, length);
        }
        return toHex(sub);
    }

    public static byte[] fromHex(String hex) {
        if (hex == null) {
            return null;
        }
        String clean = hex.replaceAll("\\s+", "");
        if ((clean.length() & 1) == 1) {
            throw new IllegalArgumentException("hex length must be even");
        }
        byte[] out = new byte[clean.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(clean.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    public static String toBase64(byte[] bytes) {
        return bytes == null ? null : java.util.Base64.getEncoder().encodeToString(bytes);
    }
}
