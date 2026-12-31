package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.tcp;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformMappingJson;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ClientPlatformSessionService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformAccount;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 平台间 32960 TCP 客户端适配器（生产实现）：
 * 每个客户端平台实例主动 TCP 连接其绑定的服务端平台 url:port，执行平台登入(0x05)/转发(0x02/0x03逐目标等待应答)/
 * 平台心跳(0x07)/平台登出(0x06)，记录 login_history/state/cmd，逐目标隔离失败。
 * 条款：GB/T 32960.3-2025 5.1 连接建立、5.2.1/5.2.2 信息传输与应答、5.3 连接断开、5.4 补发；6.2 表2 帧结构；
 * 7.4 表29 平台登入（时间6+流水号2+用户名12+密码20+加密规则1）；7.5 表30 平台登出（时间6+流水号2）。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TcpPlatformClientAdapter implements PlatformAdapter {

    private final PlatformTcpProperties properties;
    private final ClientPlatformSessionService sessionService;

    private final Map<Long, SessionHolder> sessions = new ConcurrentHashMap<>();
    private final Map<Long, AtomicInteger> loginSequences = new ConcurrentHashMap<>();

    @Override
    public String name() {
        return "TCP";
    }

    @Override
    public boolean supports(ClientPlatform client, ServerPlatform server) {
        if (client == null || server == null) return false;
        Map<String, Object> mapping = PlatformMappingJson.parse(client.getMessageMapping());
        String adapter = PlatformMappingJson.str(mapping, "adapter", "TCP").trim().toUpperCase();
        return adapter.isEmpty() || "TCP".equals(adapter);
    }

    @Override
    public ConnectivityResult testConnectivity(ClientPlatform client, ServerPlatform server) {
        Instant now = Instant.now();
        if (server == null || !StringUtils.hasText(server.getUrl())) {
            return ConnectivityResult.builder().success(false).message("连通性测试失败: 服务端平台 url 未配置")
                    .testedAt(now).build();
        }
        String host = hostOf(server);
        int port = portOf(server);
        TcpPlatformClient probe = new TcpPlatformClient();
        try {
            probe.connect(host, port, properties.getConnectTimeoutMs());
        } catch (Exception e) {
            return ConnectivityResult.builder().success(false)
                    .message("TCP 连通性测试失败: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " - " + e.getMessage()))
                    .testedAt(Instant.now()).build();
        }
        try {
            ClientPlatformAccount account = sessionService.selectEnabledAccount(client);
            if (account == null) {
                return ConnectivityResult.builder().success(true)
                        .message("TCP 连通性测试成功（未配置启用账号，仅验证 TCP 可达）").testedAt(Instant.now()).build();
            }
            ProtocolVersion version = protocolOf(server);
            int seq = nextSequence(client.getId());
            String username = account.getUsername();
            String password = sessionService.decryptPassword(account);
            byte[] loginData = GbFrameUtils.platformLoginData(Gb32960Encoder.time6(Instant.now()), seq,
                    username, password, sessionService.encryptionRule(client));
            String identifier = uniqueIdentifier(client);
            TcpPlatformClient.AckFrame ack = probe.sendAndAwaitAck(
                    probe.buildLoginFrame(version, identifier, loginData), 0x05, properties.getAckTimeoutMs());
            String sessionId = "test-" + client.getId() + "-" + seq;
            if (ack == null) {
                sessionService.stateLoginFailed(client, sessionId, host + ":" + port, seq, username, 2,
                        "平台登入测试超时未收到应答");
                return ConnectivityResult.builder().success(false).message("平台登入测试失败: 超时未收到应答")
                        .testedAt(Instant.now()).build();
            }
            if (AckFlag.isValidSuccessAck(version, ack.ackCode())) {
                sessionService.stateLoggedIn(client, sessionId, host + ":" + port, seq, username);
                trySendLogout(probe, version, identifier, seq);
                sessionService.stateLoggedOut(client, null);
                return ConnectivityResult.builder().success(true)
                        .message("TCP 连通性测试成功，平台登入成功（流水号 " + seq + "）").testedAt(Instant.now()).build();
            }
            sessionService.stateLoginFailed(client, sessionId, host + ":" + port, seq, username, 1,
                    "平台登入被拒绝 ack=" + ack.ackCode());
            return ConnectivityResult.builder().success(false)
                    .message("平台登入测试失败: 应答码 0x" + String.format("%02x", ack.ackCode()))
                    .testedAt(Instant.now()).build();
        } catch (Exception e) {
            sessionService.stateLoginFailed(client, "test-" + client.getId(), host + ":" + port, 0, null, 3,
                    "平台登入测试异常: " + e.getMessage());
            return ConnectivityResult.builder().success(false)
                    .message("平台登入测试异常: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " - " + e.getMessage()))
                    .testedAt(Instant.now()).build();
        } finally {
            probe.close();
        }
    }

    @Override
    public AdapterDeliveryResult deliver(ClientPlatform client, ServerPlatform server, DeliveryContext context) {
        if (context == null || context.getMessage() == null || context.getMessage().getRawPayload() == null) {
            return AdapterDeliveryResult.failed("MISSING_PAYLOAD", "报文原始载荷缺失", true);
        }
        if (server == null || !StringUtils.hasText(server.getUrl())) {
            return AdapterDeliveryResult.failed("ENDPOINT_MISSING", "服务端平台 url 未配置", true);
        }
        ClientPlatformState state = sessionService.stateOf(client.getId());
        if (state != null && "FAILED".equals(state.getState()) && state.getNextRetryAt() != null
                && state.getNextRetryAt().isAfter(Instant.now())) {
            return AdapterDeliveryResult.unknown("平台重连退避中，下次重试时间: " + state.getNextRetryAt(), true);
        }
        try {
            SessionHolder holder = ensureLoggedIn(client, server);
            byte[] raw = context.getMessage().getRawPayload();
            int command = raw.length > 2 ? (raw[2] & 0xFF) : 0x02;
            TcpPlatformClient.AckFrame ack = holder.client.sendAndAwaitAck(raw, command,
                    properties.getAckTimeoutMs());
            if (ack == null) {
                // 已发送但未收到应答：只记 SENT，绝不伪造 ACKED
                return AdapterDeliveryResult.sentNoAck();
            }
            ProtocolVersion version = protocolOf(server);
            if (AckFlag.isValidSuccessAck(version, ack.ackCode())) {
                return AdapterDeliveryResult.acked(ack.ackCode());
            }
            if (AckFlag.isValid(version, ack.ackCode()) && ack.ackCode() != AckFlag.COMMAND.getCode()) {
                return AdapterDeliveryResult.rejected(ack.ackCode(),
                        "服务端平台拒绝/错误应答 0x" + String.format("%02x", ack.ackCode()));
            }
            return AdapterDeliveryResult.acked(ack.ackCode());
        } catch (LoginFailedException e) {
            return AdapterDeliveryResult.failed("PLATFORM_LOGIN_FAILED", e.getMessage(), true);
        } catch (Exception e) {
            closeSession(client.getId());
            sessionService.stateDisconnected(client, "TCP 投递异常: " + e.getMessage());
            return AdapterDeliveryResult.failed("TCP_IO_ERROR", "TCP 投递异常: "
                    + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " - " + e.getMessage()), true);
        }
    }

    /** 显式平台登入命令（POST commands LOGIN）。 */
    public AdapterDeliveryResult performLogin(ClientPlatform client, ServerPlatform server) {
        SessionHolder existing = sessions.get(client.getId());
        if (existing != null && existing.loggedIn && existing.client.isConnected()) {
            return AdapterDeliveryResult.acked(0x01);
        }
        try {
            ensureLoggedIn(client, server);
            return AdapterDeliveryResult.acked(0x01);
        } catch (LoginFailedException e) {
            return AdapterDeliveryResult.failed("PLATFORM_LOGIN_FAILED", e.getMessage(), true);
        } catch (Exception e) {
            return AdapterDeliveryResult.failed("TCP_IO_ERROR", e.getMessage(), true);
        }
    }

    /** 显式平台登出命令（POST commands LOGOUT）。 */
    public AdapterDeliveryResult performLogout(ClientPlatform client, ServerPlatform server) {
        SessionHolder holder = sessions.get(client.getId());
        if (holder == null || !holder.client.isConnected()) {
            sessionService.stateLoggedOut(client, null);
            return AdapterDeliveryResult.acked(0x01);
        }
        synchronized (holder) {
            ClientPlatformCmd logoutCmd = sessionService.recordCommand(client.getId(), "LOGOUT",
                    "{\"loginSn\":" + holder.loginSn + "}", holder.remoteAddress, CommandStatus.SENT.name(), null);
            try {
                ProtocolVersion version = protocolOf(server);
                byte[] data = GbFrameUtils.platformLogoutData(Gb32960Encoder.time6(Instant.now()), holder.loginSn);
                TcpPlatformClient.AckFrame ack = holder.client.sendAndAwaitAck(
                        holder.client.buildLogoutFrame(version, uniqueIdentifier(client), data), 0x06,
                        properties.getAckTimeoutMs());
                closeSession(client.getId());
                sessionService.stateLoggedOut(client, ack == null ? "平台登出未收到应答" : null);
                if (ack == null) {
                    sessionService.markCommand(logoutCmd, CommandStatus.SENT.name(), "平台登出未收到应答");
                    return AdapterDeliveryResult.sentNoAck();
                }
                if (AckFlag.isValidSuccessAck(version, ack.ackCode())) {
                    sessionService.markCommand(logoutCmd, CommandStatus.ACKED.name(), null);
                    return AdapterDeliveryResult.acked(ack.ackCode());
                }
                sessionService.markCommand(logoutCmd, CommandStatus.FAILED.name(), "平台登出被拒绝");
                return AdapterDeliveryResult.rejected(ack.ackCode(), "平台登出被拒绝");
            } catch (Exception e) {
                closeSession(client.getId());
                sessionService.stateDisconnected(client, "平台登出异常: " + e.getMessage());
                sessionService.markCommand(logoutCmd, CommandStatus.FAILED.name(), e.getMessage());
                return AdapterDeliveryResult.failed("TCP_IO_ERROR", "平台登出异常: " + e.getMessage(), true);
            }
        }
    }

    /** 平台心跳命令。 */
    public AdapterDeliveryResult performHeartbeat(ClientPlatform client, ServerPlatform server) {
        try {
            SessionHolder holder = ensureLoggedIn(client, server);
            ProtocolVersion version = protocolOf(server);
            synchronized (holder) {
                ClientPlatformCmd hbCmd = sessionService.recordCommand(client.getId(), "HEARTBEAT", "{}",
                        holder.remoteAddress, CommandStatus.SENT.name(), null);
                TcpPlatformClient.AckFrame ack = holder.client.sendAndAwaitAck(
                        holder.client.buildHeartbeatFrame(version, uniqueIdentifier(client)), 0x07,
                        properties.getAckTimeoutMs());
                if (ack == null) {
                    sessionService.markCommand(hbCmd, CommandStatus.SENT.name(), "平台心跳未收到应答");
                    return AdapterDeliveryResult.sentNoAck();
                }
                if (AckFlag.isValidSuccessAck(version, ack.ackCode())) {
                    sessionService.stateHeartbeat(client);
                    sessionService.markCommand(hbCmd, CommandStatus.ACKED.name(), null);
                    return AdapterDeliveryResult.acked(ack.ackCode());
                }
                sessionService.markCommand(hbCmd, CommandStatus.FAILED.name(), "平台心跳被拒绝");
                return AdapterDeliveryResult.rejected(ack.ackCode(), "平台心跳被拒绝");
            }
        } catch (LoginFailedException e) {
            return AdapterDeliveryResult.failed("PLATFORM_LOGIN_FAILED", e.getMessage(), true);
        } catch (Exception e) {
            return AdapterDeliveryResult.failed("TCP_IO_ERROR", e.getMessage(), true);
        }
    }

    private SessionHolder ensureLoggedIn(ClientPlatform client, ServerPlatform server) throws Exception {
        SessionHolder holder = sessions.computeIfAbsent(client.getId(), id -> new SessionHolder(new TcpPlatformClient()));
        synchronized (holder) {
            if (holder.loggedIn && holder.client.isConnected()) {
                return holder;
            }
            holder.client.close();
            holder.loggedIn = false;
            String host = hostOf(server);
            int port = portOf(server);
            String remote = host + ":" + port;
            int seq = nextSequence(client.getId());
            String sessionId = "sess-" + client.getId() + "-" + seq + "-" + Instant.now().toEpochMilli();
            ClientPlatformAccount account = sessionService.selectEnabledAccount(client);
            String username = account == null ? null : account.getUsername();
            Map<String, Object> cmdPayload = new LinkedHashMap<>();
            cmdPayload.put("loginSn", seq);
            cmdPayload.put("username", username);
            cmdPayload.put("remoteAddress", remote);
            ClientPlatformCmd loginCmd = sessionService.recordCommand(client.getId(), "LOGIN",
                    net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils.toJson(cmdPayload), sessionId,
                    CommandStatus.SENT.name(), null);
            sessionService.stateConnecting(client, remote);
            try {
                holder.client.connect(host, port, properties.getConnectTimeoutMs());
            } catch (Exception e) {
                sessionService.stateLoginFailed(client, "connect-" + client.getId(), remote, seq, null, 3,
                        "TCP 连接失败: " + e.getMessage());
                sessionService.markCommand(loginCmd, CommandStatus.FAILED.name(), "TCP 连接失败: " + e.getMessage());
                throw new LoginFailedException("TCP 连接失败: " + e.getMessage());
            }
            if (account == null) {
                String error = "未配置启用的平台登入账号";
                sessionService.stateLoginFailed(client, "login-" + client.getId(), remote, 0, null, 4, error);
                sessionService.markCommand(loginCmd, CommandStatus.FAILED.name(), error);
                holder.client.close();
                throw new LoginFailedException(error);
            }
            ProtocolVersion version = protocolOf(server);
            String password = sessionService.decryptPassword(account);
            byte[] loginData = GbFrameUtils.platformLoginData(Gb32960Encoder.time6(Instant.now()), seq,
                    username, password, sessionService.encryptionRule(client));
            TcpPlatformClient.AckFrame ack;
            try {
                ack = holder.client.sendAndAwaitAck(
                        holder.client.buildLoginFrame(version, uniqueIdentifier(client), loginData), 0x05,
                        properties.getAckTimeoutMs());
            } catch (Exception e) {
                holder.client.close();
                sessionService.stateLoginFailed(client, sessionId, remote, seq, username, 3,
                        "平台登入发送/接收异常: " + e.getMessage());
                sessionService.markCommand(loginCmd, CommandStatus.FAILED.name(), "平台登入发送/接收异常: " + e.getMessage());
                throw new LoginFailedException("平台登入异常: " + e.getMessage());
            }
            if (ack == null) {
                holder.client.close();
                sessionService.stateLoginFailed(client, sessionId, remote, seq, username, 2, "平台登入超时未收到应答");
                sessionService.markCommand(loginCmd, CommandStatus.SENT.name(), "平台登入超时未收到应答");
                throw new LoginFailedException("平台登入超时未收到应答");
            }
            if (!AckFlag.isValidSuccessAck(version, ack.ackCode())) {
                holder.client.close();
                sessionService.stateLoginFailed(client, sessionId, remote, seq, username, 1,
                        "平台登入被拒绝/错误应答 0x" + String.format("%02x", ack.ackCode()));
                sessionService.markCommand(loginCmd, CommandStatus.FAILED.name(),
                        "平台登入被拒绝/错误应答 0x" + String.format("%02x", ack.ackCode()));
                throw new LoginFailedException("平台登入被拒绝 ack=0x" + String.format("%02x", ack.ackCode()));
            }
            holder.loggedIn = true;
            holder.loginSn = seq;
            holder.username = username;
            holder.remoteAddress = remote;
            sessionService.stateLoggedIn(client, sessionId, remote, seq, username);
            sessionService.markCommand(loginCmd, CommandStatus.ACKED.name(), null);
            return holder;
        }
    }

    private void trySendLogout(TcpPlatformClient probe, ProtocolVersion version, String identifier, int seq) {
        try {
            byte[] data = GbFrameUtils.platformLogoutData(Gb32960Encoder.time6(Instant.now()), seq);
            probe.sendAndAwaitAck(probe.buildLogoutFrame(version, identifier, data), 0x06,
                    Math.min(properties.getAckTimeoutMs(), 1000));
        } catch (Exception ignored) {
            // 测试登出失败不影响测试结果
        }
    }

    private void closeSession(Long clientPlatformId) {
        SessionHolder holder = sessions.remove(clientPlatformId);
        if (holder != null) {
            holder.loggedIn = false;
            holder.client.close();
        }
    }

    private int nextSequence(Long clientPlatformId) {
        AtomicInteger seq = loginSequences.computeIfAbsent(clientPlatformId, id -> new AtomicInteger(0));
        return seq.updateAndGet(v -> v >= 65531 ? 1 : v + 1);
    }

    private ProtocolVersion protocolOf(ServerPlatform server) {
        return ProtocolVersion.fromCode(server == null ? null : server.getProtocol()).orElse(ProtocolVersion.V2025);
    }

    public static String hostOf(ServerPlatform server) {
        String url = server == null ? null : server.getUrl();
        if (!StringUtils.hasText(url)) return "127.0.0.1";
        String value = url.trim();
        int scheme = value.indexOf("://");
        if (scheme >= 0) value = value.substring(scheme + 3);
        int slash = value.indexOf('/');
        if (slash >= 0) value = value.substring(0, slash);
        int colon = value.lastIndexOf(':');
        if (colon > 0 && value.indexOf(']') < colon) value = value.substring(0, colon);
        return value;
    }

    public static int portOf(ServerPlatform server) {
        if (server == null) return 32960;
        if (server.getPort() != null && server.getPort() > 0) return server.getPort();
        String url = server.getUrl();
        if (StringUtils.hasText(url)) {
            String value = url.trim();
            int scheme = value.indexOf("://");
            if (scheme >= 0) value = value.substring(scheme + 3);
            int slash = value.indexOf('/');
            if (slash >= 0) value = value.substring(0, slash);
            int colon = value.lastIndexOf(':');
            if (colon > 0 && value.indexOf(']') < colon) {
                try {
                    return Integer.parseInt(value.substring(colon + 1));
                } catch (NumberFormatException ignored) {
                    // fall through
                }
            }
        }
        return 32960;
    }

    public static String uniqueIdentifier(ClientPlatform client) {
        String unique = client == null || !StringUtils.hasText(client.getUniqueCode())
                ? (client == null ? "UNKNOWN" : "CLIENT" + client.getId()) : client.getUniqueCode().trim();
        return unique.length() > 17 ? unique.substring(0, 17) : unique;
    }

    public static class LoginFailedException extends RuntimeException {
        public LoginFailedException(String message) {
            super(message);
        }
    }

    private static class SessionHolder {
        final TcpPlatformClient client;
        boolean loggedIn;
        int loginSn;
        String username;
        String remoteAddress;

        SessionHolder(TcpPlatformClient client) {
            this.client = client;
        }
    }
}
