package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.tcp;

import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbTcpFrameDecoder;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * 平台间 GB/T 32960.3 TCP 客户端连接（阻塞 Socket + 流式帧解码）。
 * 帧结构按 6.2 表2；粘包/分包由 GbTcpFrameDecoder 处理；BCC 校验失败帧忽略并返回错误。
 */
public class TcpPlatformClient implements AutoCloseable {

    private static final Gb32960Parser PARSER = new Gb32960Parser();

    private Socket socket;
    private InputStream input;
    private OutputStream output;
    private final GbTcpFrameDecoder decoder = new GbTcpFrameDecoder();
    private final Deque<byte[]> pendingFrames = new ArrayDeque<>();

    public void connect(String host, int port, int connectTimeoutMs) throws IOException {
        close();
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), connectTimeoutMs);
        s.setTcpNoDelay(true);
        this.socket = s;
        this.input = s.getInputStream();
        this.output = s.getOutputStream();
        decoder.reset();
        pendingFrames.clear();
    }

    public boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    public void send(byte[] frame) throws IOException {
        if (!isConnected()) {
            throw new IOException("TCP 未连接");
        }
        output.write(frame);
        output.flush();
    }

    /** 发送帧并等待匹配命令的应答帧；超时/断开返回 null。 */
    public AckFrame sendAndAwaitAck(byte[] frame, int expectedCommand, int timeoutMs) throws IOException {
        send(frame);
        return awaitAck(expectedCommand, timeoutMs);
    }

    public AckFrame awaitAck(int expectedCommand, int timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + Math.max(1, timeoutMs);
        while (true) {
            while (!pendingFrames.isEmpty()) {
                byte[] candidate = pendingFrames.pollFirst();
                AckFrame ack = inspect(candidate, expectedCommand);
                if (ack != null) return ack;
            }
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return null;
            if (!readChunk((int) Math.min(remaining, 500))) {
                return null;
            }
        }
    }

    private boolean readChunk(int timeoutMs) throws IOException {
        if (!isConnected()) return false;
        try {
            socket.setSoTimeout(Math.max(1, timeoutMs));
            byte[] buf = new byte[4096];
            int n = input.read(buf);
            if (n < 0) {
                close();
                return false;
            }
            if (n == 0) return true;
            byte[] chunk = new byte[n];
            System.arraycopy(buf, 0, chunk, 0, n);
            List<byte[]> frames = decoder.feed(chunk);
            pendingFrames.addAll(frames);
            return true;
        } catch (SocketTimeoutException e) {
            return true;
        }
    }

    private AckFrame inspect(byte[] raw, int expectedCommand) {
        GbPacket packet = PARSER.parse(raw);
        if (!packet.isChecksumValid()) return null;
        if (packet.getCommandFlag() != expectedCommand) return null;
        if (packet.getAckFlag() == 0xFE) return null;
        return new AckFrame(packet.getAckFlag(), packet, raw);
    }

    public byte[] buildLoginFrame(ProtocolVersion version, String identifier, byte[] loginData) {
        return Gb32960Encoder.encode(version, 0x05, 0xFE, identifier, 0x01, loginData);
    }

    public byte[] buildLogoutFrame(ProtocolVersion version, String identifier, byte[] logoutData) {
        return Gb32960Encoder.encode(version, 0x06, 0xFE, identifier, 0x01, logoutData);
    }

    public byte[] buildHeartbeatFrame(ProtocolVersion version, String identifier) {
        return Gb32960Encoder.encode(version, 0x07, 0xFE, identifier, 0x01, new byte[0]);
    }

    @Override
    public void close() {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // ignore
            }
        }
        socket = null;
        input = null;
        output = null;
        decoder.reset();
        pendingFrames.clear();
    }

    public record AckFrame(int ackCode, GbPacket packet, byte[] raw) {
    }
}
