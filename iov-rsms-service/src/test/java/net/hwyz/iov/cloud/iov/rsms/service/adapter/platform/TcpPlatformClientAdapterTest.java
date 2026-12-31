package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.tcp.TcpPlatformClientAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ClientPlatformSessionService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.CredentialCipher;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.DeliveryService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbTcpFrameDecoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.PlatformReconnectPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("平台间 32960 TCP 客户端适配器（loopback fake server：登入/登出/转发/应答/粘包分包/BCC/重连/失败隔离）")
class TcpPlatformClientAdapterTest {

    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private InMemoryRsmsRepositories.ClientAccount accountRepo;
    private InMemoryRsmsRepositories.ClientLoginHistory historyRepo;
    private InMemoryRsmsRepositories.ClientState stateRepo;
    private InMemoryRsmsRepositories.ClientCmd cmdRepo;
    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private PlatformTcpProperties props;
    private TcpPlatformClientAdapter adapter;
    private ServerPlatform server;
    private ClientPlatform client;
    private FakeServer fakeServer;

    @BeforeEach
    void setUp() throws Exception {
        accountRepo = new InMemoryRsmsRepositories.ClientAccount();
        historyRepo = new InMemoryRsmsRepositories.ClientLoginHistory();
        stateRepo = new InMemoryRsmsRepositories.ClientState();
        cmdRepo = new InMemoryRsmsRepositories.ClientCmd();
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        props = new PlatformTcpProperties();
        props.setConnectTimeoutMs(500);
        props.setAckTimeoutMs(400);
        CredentialCipher cipher = CredentialCipher.withKey(KEY);
        ClientPlatformSessionService sessionService = new ClientPlatformSessionService(accountRepo, historyRepo,
                stateRepo, cmdRepo, cipher, props);
        adapter = new TcpPlatformClientAdapter(props, sessionService);
        server = ServerPlatform.builder().code("SRV_TCP").name("模拟服务端平台").type(1).protocol("2025")
                .enabled(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        serverRepo.insert(server);
        client = ClientPlatform.builder().serverPlatformCode("SRV_TCP").uniqueCode("UNIQ_TCP_1")
                .hostname("host1").collectFrequency(30).reportFrequency(30).encryptType(1).enable(true)
                .accessStatus("APPROVED").vehicleScope("{\"mode\":\"ALL\"}")
                .messageMapping("{\"adapter\":\"TCP\"}").rowValid(true).rowVersion(1).build();
        clientRepo.insert(client);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (fakeServer != null) fakeServer.close();
    }

    private void addAccount(ClientPlatform client, String username, String passwordEncrypted, int sort) {
        accountRepo.insert(ClientPlatformAccount.builder().clientPlatformId(client.getId()).username(username)
                .password(passwordEncrypted).enable(true).sort(sort).useLimit(0).rowValid(true).rowVersion(1).build());
    }

    private String encrypt(String plain) {
        return CredentialCipher.withKey(KEY).encrypt(plain);
    }

    private byte[] ackFor(byte[] request, int ackCode) {
        return Gb32960Encoder.buildAck(request, ackCode);
    }

    private ServerPlatform serverWithPort(int port) {
        server.setUrl("127.0.0.1");
        server.setPort(port);
        return server;
    }

    @Test
    @DisplayName("平台登入 0x05/转发 0x02 应答 0x01->ACKED/心跳/登出 0x06，记录 state/login_history/cmd")
    void loginForwardHeartbeatLogout() throws Exception {
        addAccount(client, "acct1", encrypt("Passw0rd!"), 10);
        fakeServer = new FakeServer(frame -> {
            GbPacket p = new Gb32960Parser().parse(frame);
            return switch (p.getCommandFlag()) {
                case 0x05 -> ackFor(frame, 0x01);
                case 0x02, 0x03 -> ackFor(frame, 0x01);
                case 0x07 -> ackFor(frame, 0x01);
                case 0x06 -> ackFor(frame, 0x01);
                default -> null;
            };
        });
        serverWithPort(fakeServer.port());
        GbMessage msg = GbMessage.builder().messageId("M1").vin(VIN2).protocolVersion("2025").messageType("REALTIME")
                .commandFlag(2).rawPayload(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, realtime2025(vehicle2025())))
                .build();
        AdapterDeliveryResult result = adapter.deliver(client, server,
                DeliveryContext.builder().message(msg).clientPlatform(client).serverPlatform(server).build());
        assertTrue(result.isAckReceived());
        assertEquals(0x01, result.getAckCode());
        assertTrue(result.isTransportSent());

        // 服务端收到平台登入帧布局校验（41B: 时间6+流水号2+用户名12+密码20+加密规则1）
        byte[] login = fakeServer.receivedFrames.stream().filter(f -> (f[2] & 0xFF) == 0x05).findFirst().orElseThrow();
        GbPacket loginPacket = new Gb32960Parser().parse(login);
        assertEquals("UNIQ_TCP_1".substring(0, 10), loginPacket.getVin());
        assertEquals(41, loginPacket.getDataUnit().length);
        assertEquals("acct1", GbFrameUtils.asciiTrim(loginPacket.getDataUnit(), 8, 12));
        assertEquals("Passw0rd!", GbFrameUtils.asciiTrim(loginPacket.getDataUnit(), 20, 20));
        assertEquals(0x01, loginPacket.getDataUnit()[40] & 0xFF);

        ClientPlatformState state = stateRepo.findByClientPlatformId(client.getId()).orElseThrow();
        assertEquals("LOGGED_IN", state.getState());
        assertNotNull(state.getSessionId());
        assertEquals(1, historyRepo.listByClientPlatformId(client.getId()).size());
        assertEquals(1, historyRepo.listByClientPlatformId(client.getId()).get(0).getLoginResult());

        AdapterDeliveryResult hb = adapter.performHeartbeat(client, server);
        assertTrue(hb.isAckReceived());
        AdapterDeliveryResult logout = adapter.performLogout(client, server);
        assertTrue(logout.isAckReceived());
        assertEquals("LOGGED_OUT", stateRepo.findByClientPlatformId(client.getId()).orElseThrow().getState());
        assertNotNull(historyRepo.findLatestByClientPlatformId(client.getId()).orElseThrow().getLogoutTime());
        assertTrue(fakeServer.receivedFrames.stream().anyMatch(f -> (f[2] & 0xFF) == 0x06));
        assertTrue(fakeServer.receivedFrames.stream().anyMatch(f -> (f[2] & 0xFF) == 0x07));
    }

    @Test
    @DisplayName("无效应答/无应答：仅 SENT 不伪造 ACKED；BCC 损坏应答被忽略")
    void noAckAndInvalidBcc() throws Exception {
        addAccount(client, "acct1", encrypt("pw"), 10);
        fakeServer = new FakeServer(frame -> {
            GbPacket p = new Gb32960Parser().parse(frame);
            if ((p.getCommandFlag()) == 0x05) return ackFor(frame, 0x01);
            // 实时转发：返回 BCC 被破坏的应答帧
            byte[] bad = ackFor(frame, 0x01);
            bad[bad.length - 1] ^= 0xFF;
            return bad;
        });
        serverWithPort(fakeServer.port());
        GbMessage msg = GbMessage.builder().messageId("M2").vin(VIN2).protocolVersion("2025").messageType("REALTIME")
                .commandFlag(2).rawPayload(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, realtime2025(vehicle2025())))
                .build();
        DeliveryService deliveryService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo,
                new PlatformAdapterRegistry(List.of(adapter)));
        List<TargetDelivery> deliveries = deliveryService.deliverInitial(msg, List.of(client));
        assertEquals(1, deliveries.size());
        TargetDelivery delivery = deliveries.get(0);
        assertEquals("SENT", delivery.getStatus(), "无有效确认不得记 ACKED");
        assertFalse(delivery.getAcked());
        assertNull(delivery.getAckTime());
        assertNull(delivery.getAckCode());
    }

    @Test
    @DisplayName("粘包/分包流式解析：应答帧逐字节分片发送与多帧粘包均能正确匹配 ACK")
    void stickyAndSplitFrames() throws Exception {
        addAccount(client, "acct1", encrypt("pw"), 10);
        fakeServer = new FakeServer(frame -> {
            GbPacket p = new Gb32960Parser().parse(frame);
            if (p.getCommandFlag() == 0x05) {
                // 逐字节发送应答（分包）
                fakeServer.splitNextResponse = true;
                return ackFor(frame, 0x01);
            }
            // 粘包：同时发送有效应答 + 另一帧应答
            byte[] ack = ackFor(frame, 0x01);
            byte[] trailing = Gb32960Encoder.encode(ProtocolVersion.V2025, 0x07, 0x01, "UNIQ_TCP_1",
                    0x01, new byte[]{0, 1, 0, 1, 0, 1});
            byte[] combined = new byte[ack.length + trailing.length];
            System.arraycopy(ack, 0, combined, 0, ack.length);
            System.arraycopy(trailing, 0, combined, ack.length, trailing.length);
            return combined;
        });
        serverWithPort(fakeServer.port());
        GbMessage msg = GbMessage.builder().messageId("M3").vin(VIN2).protocolVersion("2025").messageType("REALTIME")
                .commandFlag(2).rawPayload(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, realtime2025(vehicle2025())))
                .build();
        AdapterDeliveryResult result = adapter.deliver(client, server,
                DeliveryContext.builder().message(msg).clientPlatform(client).serverPlatform(server).build());
        assertTrue(result.isAckReceived());
        assertEquals(0x01, result.getAckCode());
        assertEquals("LOGGED_IN", stateRepo.findByClientPlatformId(client.getId()).orElseThrow().getState());
    }

    @Test
    @DisplayName("平台登入失败诊断：state=FAILED/lastError/nextRetryAt(3min)、login_history 失败、退避 3 次 30min")
    void loginFailureAndReconnectBackoff() throws Exception {
        addAccount(client, "acct1", encrypt("wrong"), 10);
        fakeServer = new FakeServer(frame -> {
            GbPacket p = new Gb32960Parser().parse(frame);
            if (p.getCommandFlag() == 0x05) return ackFor(frame, 0x02);
            return null;
        });
        serverWithPort(fakeServer.port());
        GbMessage msg = GbMessage.builder().messageId("M4").vin(VIN2).protocolVersion("2025").messageType("REALTIME")
                .commandFlag(2).rawPayload(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, realtime2025(vehicle2025())))
                .build();
        AdapterDeliveryResult result = adapter.deliver(client, server,
                DeliveryContext.builder().message(msg).clientPlatform(client).serverPlatform(server).build());
        assertTrue(result.isFailure());
        assertEquals("PLATFORM_LOGIN_FAILED", result.getErrorCode());
        ClientPlatformState state = stateRepo.findByClientPlatformId(client.getId()).orElseThrow();
        assertEquals("FAILED", state.getState());
        assertEquals(1, state.getFailureCount());
        assertNotNull(state.getLastError());
        long delay = state.getNextRetryAt().toEpochMilli() - Instant.now().toEpochMilli();
        assertTrue(delay > 170000 && delay <= 181000, "首次失败重试间隔约 3min: " + delay);
        List<ClientPlatformLoginHistory> histories = historyRepo.listByClientPlatformId(client.getId());
        assertEquals(1, histories.size());
        assertEquals(0, histories.get(0).getLoginResult());
        assertEquals(1, histories.get(0).getFailureCount());

        // 退避期内不重试连接（返回 UNKNOWN/可重试）
        int before = fakeServer.acceptedCount;
        AdapterDeliveryResult backoff = adapter.deliver(client, server,
                DeliveryContext.builder().message(msg).clientPlatform(client).serverPlatform(server).build());
        assertFalse(backoff.isAckReceived());
        assertTrue(backoff.getErrorMessage().contains("退避"));
        assertEquals(before, fakeServer.acceptedCount);

        assertEquals(180000L, PlatformReconnectPolicy.retryDelayMillis(1, 180000, 1800000, 3));
        assertEquals(180000L, PlatformReconnectPolicy.retryDelayMillis(2, 180000, 1800000, 3));
        assertEquals(1800000L, PlatformReconnectPolicy.retryDelayMillis(3, 180000, 1800000, 3));
        assertEquals(1800000L, PlatformReconnectPolicy.retryDelayMillis(6, 180000, 1800000, 3));
    }

    @Test
    @DisplayName("逐目标部分失败隔离：一个客户端平台连接可用 ACKED，另一个不可达 FAILED，互不影响")
    void partialFailureIsolation() throws Exception {
        addAccount(client, "acct1", encrypt("pw"), 10);
        fakeServer = new FakeServer(frame -> {
            GbPacket p = new Gb32960Parser().parse(frame);
            return p.getCommandFlag() == 0x05 || p.getCommandFlag() == 0x02 ? ackFor(frame, 0x01) : null;
        });
        serverWithPort(fakeServer.port());

        ServerPlatform badServer = ServerPlatform.builder().code("SRV_BAD").name("不可达").type(2)
                .url("127.0.0.1").port(1).protocol("2025").enabled(true).accessStatus("APPROVED")
                .rowValid(true).rowVersion(1).build();
        serverRepo.insert(badServer);
        ClientPlatform badClient = ClientPlatform.builder().serverPlatformCode("SRV_BAD").uniqueCode("UNIQ_TCP_BAD")
                .hostname("bad").collectFrequency(30).reportFrequency(30).encryptType(1).enable(true)
                .accessStatus("APPROVED").vehicleScope("{\"mode\":\"ALL\"}")
                .messageMapping("{\"adapter\":\"TCP\"}").rowValid(true).rowVersion(1).build();
        clientRepo.insert(badClient);
        addAccount(badClient, "acct1", encrypt("pw"), 10);

        DeliveryService deliveryService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo,
                new PlatformAdapterRegistry(List.of(adapter)));
        GbMessage msg = GbMessage.builder().messageId("M5").vin(VIN2).protocolVersion("2025").messageType("REALTIME")
                .commandFlag(2).rawPayload(wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, realtime2025(vehicle2025())))
                .build();
        List<TargetDelivery> deliveries = deliveryService.deliverInitial(msg, List.of(client, badClient));
        assertEquals(2, deliveries.size());
        TargetDelivery good = deliveries.stream().filter(d -> String.valueOf(client.getId()).equals(d.getTargetId())).findFirst().orElseThrow();
        TargetDelivery bad = deliveries.stream().filter(d -> String.valueOf(badClient.getId()).equals(d.getTargetId())).findFirst().orElseThrow();
        assertEquals("ACKED", good.getStatus());
        assertTrue(good.getAcked());
        assertEquals("FAILED", bad.getStatus());
        assertFalse(bad.getAcked());
        assertNotNull(bad.getErrorCode());
    }

    @Test
    @DisplayName("连通性测试：TCP 可达+平台登入成功；无账号仅 TCP 可达；端口不可达失败诊断")
    void connectivityTests() throws Exception {
        addAccount(client, "acct1", encrypt("pw"), 10);
        fakeServer = new FakeServer(frame -> new Gb32960Parser().parse(frame).getCommandFlag() == 0x05
                ? ackFor(frame, 0x01) : ackFor(frame, 0x01));
        serverWithPort(fakeServer.port());
        ConnectivityResult ok = adapter.testConnectivity(client, server);
        assertTrue(ok.isSuccess(), ok.getMessage());
        assertTrue(ok.getMessage().contains("平台登入成功"));
        assertEquals("LOGGED_OUT", stateRepo.findByClientPlatformId(client.getId()).orElseThrow().getState());

        ClientPlatform noAccount = ClientPlatform.builder().serverPlatformCode("SRV_TCP").uniqueCode("UNIQ_NO_ACC")
                .hostname("noacc").enable(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        clientRepo.insert(noAccount);
        ConnectivityResult tcpOnly = adapter.testConnectivity(noAccount, server);
        assertTrue(tcpOnly.isSuccess());
        assertTrue(tcpOnly.getMessage().contains("TCP 可达"));

        ServerPlatform unreachable = ServerPlatform.builder().code("SRV_DEAD").name("dead").url("127.0.0.1")
                .port(1).protocol("2025").enabled(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        ConnectivityResult fail = adapter.testConnectivity(client, unreachable);
        assertFalse(fail.isSuccess());
        assertTrue(fail.getMessage().contains("失败"));
    }

    /** loopback fake TCP server：按帧读取请求并回写应答（支持分包/粘包测试）。 */
    private static class FakeServer implements AutoCloseable {
        final ServerSocket serverSocket;
        final Thread thread;
        final List<byte[]> receivedFrames = new CopyOnWriteArrayList<>();
        final Function<byte[], byte[]> responder;
        volatile boolean splitNextResponse;
        volatile int acceptedCount;
        volatile boolean running = true;

        FakeServer(Function<byte[], byte[]> responder) throws Exception {
            this.responder = responder;
            this.serverSocket = new ServerSocket(0);
            this.thread = new Thread(this::loop, "fake-tcp-server");
            this.thread.setDaemon(true);
            this.thread.start();
        }

        int port() {
            return serverSocket.getLocalPort();
        }

        private void loop() {
            while (running) {
                try {
                    Socket socket = serverSocket.accept();
                    acceptedCount++;
                    Thread t = new Thread(() -> handle(socket), "fake-tcp-conn");
                    t.setDaemon(true);
                    t.start();
                } catch (Exception e) {
                    if (running) {
                        // closed
                    }
                    return;
                }
            }
        }

        private void handle(Socket socket) {
            try (socket) {
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream();
                GbTcpFrameDecoder decoder = new GbTcpFrameDecoder();
                byte[] buf = new byte[4096];
                while (running) {
                    int n = in.read(buf);
                    if (n < 0) return;
                    byte[] chunk = new byte[n];
                    System.arraycopy(buf, 0, chunk, 0, n);
                    for (byte[] frame : decoder.feed(chunk)) {
                        receivedFrames.add(frame);
                        byte[] response = responder.apply(frame);
                        if (response != null) {
                            if (splitNextResponse) {
                                splitNextResponse = false;
                                for (byte b : response) {
                                    out.write(b & 0xFF);
                                    out.flush();
                                    Thread.sleep(2);
                                }
                            } else {
                                out.write(response);
                                out.flush();
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
                // connection closed
            }
        }

        @Override
        public void close() throws Exception {
            running = false;
            serverSocket.close();
        }
    }
}
