package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GB/T 32960.3 TCP 流式帧解码器（2025 `$$` / 2016 `##` 起始符、数据单元长度大端、粘包/分包）。
 * 按 6.2 表2：起始符2 + 命令单元2 + 唯一识别码17 + 加密方式1 + 数据单元长度2 + 数据单元N + 校验码1。
 * 本解码器只做流边界切分，BCC/字段校验由解析器与调用方执行并留痕。
 */
public class GbTcpFrameDecoder {

    public static final int HEADER_LENGTH = 24;
    public static final int MAX_DATA_LENGTH = 65531;

    private byte[] buffer = new byte[0];

    public synchronized List<byte[]> feed(byte[] chunk) {
        List<byte[]> frames = new ArrayList<>();
        if (chunk != null && chunk.length > 0) {
            byte[] merged = new byte[buffer.length + chunk.length];
            System.arraycopy(buffer, 0, merged, 0, buffer.length);
            System.arraycopy(chunk, 0, merged, buffer.length, chunk.length);
            buffer = merged;
        }
        int offset = 0;
        while (true) {
            int start = findStart(offset);
            if (start < 0) {
                // 保留最后一个字节，避免跨块起始符被丢弃
                offset = Math.max(offset, buffer.length - 1);
                break;
            }
            if (start > offset) {
                offset = start;
            }
            if (buffer.length - offset < HEADER_LENGTH) {
                break;
            }
            int len = ((buffer[offset + 22] & 0xFF) << 8) | (buffer[offset + 23] & 0xFF);
            if (len > MAX_DATA_LENGTH) {
                // 非法长度：跳过起始符重新同步
                offset += 1;
                continue;
            }
            int total = HEADER_LENGTH + len + 1;
            if (buffer.length - offset < total) {
                break;
            }
            frames.add(Arrays.copyOfRange(buffer, offset, offset + total));
            offset += total;
        }
        if (offset >= buffer.length) {
            buffer = new byte[0];
        } else if (offset > 0) {
            buffer = Arrays.copyOfRange(buffer, offset, buffer.length);
        }
        return frames;
    }

    public synchronized byte[] pendingBytes() {
        return Arrays.copyOf(buffer, buffer.length);
    }

    public synchronized void reset() {
        buffer = new byte[0];
    }

    private int findStart(int from) {
        for (int i = Math.max(0, from); i + 1 < buffer.length; i++) {
            int a = buffer[i] & 0xFF;
            int b = buffer[i + 1] & 0xFF;
            if ((a == '$' && b == '$') || (a == '#' && b == '#')) {
                return i;
            }
        }
        return -1;
    }
}
