package net.hwyz.iov.cloud.iov.rsms.simulator;

import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbTcpFrameDecoder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("模拟器 Netty loopback 集成：TCP 平台登入/实时分包/心跳+登出粘包/应答/落库")
class SimulatorLoopbackTest {

    private static class Reader {
        final InputStream in;
        final GbTcpFrameDecoder decoder = new GbTcpFrameDecoder();
        final java.util.Deque<byte[]> pending = new java.util.ArrayDeque<>();

        Reader(InputStream in) { this.in = in; }

        byte[] readFrame(int timeoutMs) throws Exception {
            long deadline = System.currentTimeMillis() + timeoutMs;
            byte[] buf = new byte[4096];
            while (System.currentTimeMillis() < deadline) {
                if (!pending.isEmpty()) return pending.pollFirst();
                try {
                    int n = in.read(buf);
                    if (n < 0) return null;
                    if (n == 0) continue;
                    byte[] chunk = new byte[n];
                    System.arraycopy(buf, 0, chunk, 0, n);
                    pending.addAll(decoder.feed(chunk));
                } catch (java.net.SocketTimeoutException ignored) {
                    // retry
                }
            }
            return pending.pollFirst();
        }
    }

    @Test
    @DisplayName("loopback fake 客户端：登入 0x05 应答 0x01/实时分包帧应答/心跳+登出粘包应答/落库留痕")
    void loopbackNettyEndToEnd() throws Exception {
        SimulatorProperties props = new SimulatorProperties();
        props.setHost("127.0.0.1");
        props.setPort(0);
        props.setProtocolVersion("2025");
        props.setExpectedUsername("user");
        props.setExpectedPassword("pass");
        SimulatorRuntimeConfig runtime = new SimulatorRuntimeConfig(props);
        InMemorySimulatorStore store = new InMemorySimulatorStore();
        SimulatorFrameProcessor processor = new SimulatorFrameProcessor(props, runtime, new SimulatorValidator(), store);
        SimulatorTcpServer server = new SimulatorTcpServer(props, processor, store);
        server.start();
        try (Socket socket = new Socket("127.0.0.1", server.actualPort())) {
            socket.setSoTimeout(200);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            Reader reader = new Reader(in);

            // 平台登入
            out.write(SimulatorTestSupport.loginFrame("UNIQ001", "user", "pass", 1));
            out.flush();
            byte[] loginAckBytes = reader.readFrame(3000);
            assertNotNull(loginAckBytes);
            GbPacket loginAck = new Gb32960Parser().parse(loginAckBytes);
            assertEquals(0x05, loginAck.getCommandFlag());
            assertEquals(0x01, loginAck.getAckFlag());

            // 实时帧分包发送（先发半帧再发剩余）
            byte[] rt = SimulatorTestSupport.realtimeFrame(SimulatorTestSupport.TIME, SimulatorTestSupport.vehicleItem());
            out.write(rt, 0, 10);
            out.flush();
            Thread.sleep(30);
            out.write(rt, 10, rt.length - 10);
            out.flush();
            byte[] rtAckBytes = reader.readFrame(3000);
            assertNotNull(rtAckBytes);
            GbPacket rtAck = new Gb32960Parser().parse(rtAckBytes);
            assertEquals(0x02, rtAck.getCommandFlag());
            assertEquals(0x01, rtAck.getAckFlag());

            // 心跳 + 登出粘包发送（单次 write 两帧）
            byte[] hb = SimulatorTestSupport.heartbeatFrame();
            byte[] logout = SimulatorTestSupport.logoutFrame();
            byte[] sticky = new byte[hb.length + logout.length];
            System.arraycopy(hb, 0, sticky, 0, hb.length);
            System.arraycopy(logout, 0, sticky, hb.length, logout.length);
            out.write(sticky);
            out.flush();
            byte[] hbAckBytes = reader.readFrame(3000);
            assertNotNull(hbAckBytes);
            GbPacket hbAck = new Gb32960Parser().parse(hbAckBytes);
            assertEquals(0x07, hbAck.getCommandFlag());
            assertEquals(0x01, hbAck.getAckFlag());
            byte[] logoutAckBytes = reader.readFrame(3000);
            assertNotNull(logoutAckBytes);
            GbPacket logoutAck = new Gb32960Parser().parse(logoutAckBytes);
            assertEquals(0x06, logoutAck.getCommandFlag());
            assertEquals(0x01, logoutAck.getAckFlag());
        } finally {
            server.stop();
        }
        assertTrue(store.countFrames() >= 4);
        assertEquals("VALID", store.listAllFrames().get(0).getValidationStatus());
        assertNotNull(store.statistics().get("byType"));
        assertTrue(store.listSessions().stream().anyMatch(s -> "LOGGED_OUT".equals(s.getStatus())));
    }
}
