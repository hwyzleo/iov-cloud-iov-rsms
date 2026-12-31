package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformMappingJson;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ClientPlatformStateEnum;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformAccount;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformAccountRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformCmdRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformLoginHistoryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.PlatformReconnectPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Map;

/**
 * 客户端平台会话/登录历史/命令持久化服务。
 */
@Service
@RequiredArgsConstructor
public class ClientPlatformSessionService {

    private final ClientPlatformAccountRepository accountRepository;
    private final ClientPlatformLoginHistoryRepository loginHistoryRepository;
    private final ClientPlatformStateRepository stateRepository;
    private final ClientPlatformCmdRepository cmdRepository;
    private final CredentialCipher credentialCipher;
    private final PlatformTcpProperties tcpProperties;

    public ClientPlatformState stateOf(Long clientPlatformId) {
        return stateRepository.findByClientPlatformId(clientPlatformId).orElse(null);
    }

    public String currentState(Long clientPlatformId) {
        ClientPlatformState state = stateOf(clientPlatformId);
        return state == null || !StringUtils.hasText(state.getState()) ? ClientPlatformStateEnum.UNKNOWN.name()
                : state.getState();
    }

    public ClientPlatformState saveState(ClientPlatformState state) {
        Instant now = Instant.now();
        if (state.getCreateTime() == null) state.setCreateTime(now);
        state.setUpdateTime(now);
        stateRepository.save(state);
        return state;
    }

    public void stateConnecting(ClientPlatform client, String remoteAddress) {
        Instant now = Instant.now();
        ClientPlatformState state = stateOf(client.getId());
        if (state == null) state = baseState(client.getId());
        state.setState(ClientPlatformStateEnum.CONNECTING.name());
        state.setRemoteAddress(remoteAddress);
        state.setConnectedAt(now);
        state.setLastError(null);
        saveState(state);
    }

    public void stateLoggedIn(ClientPlatform client, String sessionId, String remoteAddress, int loginSn,
                              String username) {
        Instant now = Instant.now();
        ClientPlatformState state = stateOf(client.getId());
        if (state == null) state = baseState(client.getId());
        state.setState(ClientPlatformStateEnum.LOGGED_IN.name());
        state.setSessionId(sessionId);
        state.setRemoteAddress(remoteAddress);
        state.setConnectedAt(now);
        state.setLastHeartbeatAt(now);
        state.setLastLoginSn(loginSn);
        state.setFailureCount(0);
        state.setNextRetryAt(null);
        state.setLastError(null);
        saveState(state);
        ClientPlatformLoginHistory history = ClientPlatformLoginHistory.builder()
                .clientPlatformId(client.getId())
                .username(username)
                .hostname(client.getHostname())
                .loginTime(now)
                .loginSn(loginSn)
                .loginResult(1)
                .failureReason(null)
                .failureCount(0)
                .description("平台登入成功")
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .rowValid(true)
                .build();
        loginHistoryRepository.insert(history);
    }

    public void stateLoginFailed(ClientPlatform client, String sessionId, String remoteAddress, int loginSn,
                                 String username, int failureReason, String error) {
        Instant now = Instant.now();
        ClientPlatformState state = stateOf(client.getId());
        if (state == null) state = baseState(client.getId());
        int failures = (state.getFailureCount() == null ? 0 : state.getFailureCount()) + 1;
        state.setState(ClientPlatformStateEnum.FAILED.name());
        state.setSessionId(sessionId);
        state.setRemoteAddress(remoteAddress);
        state.setLastLoginSn(loginSn);
        state.setFailureCount(failures);
        state.setLastError(truncate(error, 500));
        state.setNextRetryAt(PlatformReconnectPolicy.nextRetryAt(now, failures,
                tcpProperties.getLoginRetryIntervalMs(), tcpProperties.getLongRetryIntervalMs(),
                tcpProperties.getMaxConsecutiveFailures()));
        saveState(state);
        ClientPlatformLoginHistory history = ClientPlatformLoginHistory.builder()
                .clientPlatformId(client.getId())
                .username(username)
                .hostname(client.getHostname())
                .loginTime(now)
                .loginSn(loginSn)
                .loginResult(0)
                .failureReason(failureReason)
                .failureCount(failures)
                .description(truncate(error, 500))
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .rowValid(true)
                .build();
        loginHistoryRepository.insert(history);
    }

    public void stateHeartbeat(ClientPlatform client) {
        ClientPlatformState state = stateOf(client.getId());
        if (state == null) state = baseState(client.getId());
        state.setState(ClientPlatformStateEnum.LOGGED_IN.name());
        state.setLastHeartbeatAt(Instant.now());
        saveState(state);
    }

    public void stateLoggedOut(ClientPlatform client, String error) {
        Instant now = Instant.now();
        ClientPlatformState state = stateOf(client.getId());
        if (state == null) state = baseState(client.getId());
        state.setState(ClientPlatformStateEnum.LOGGED_OUT.name());
        state.setNextRetryAt(null);
        state.setLastError(error == null ? null : truncate(error, 500));
        saveState(state);
        loginHistoryRepository.findLatestByClientPlatformId(client.getId()).ifPresent(history -> {
            history.setLogoutTime(now);
            history.setUpdateTime(now);
            loginHistoryRepository.update(history);
        });
    }

    public void stateDisconnected(ClientPlatform client, String error) {
        ClientPlatformState state = stateOf(client.getId());
        if (state == null) state = baseState(client.getId());
        state.setState(ClientPlatformStateEnum.DISCONNECTED.name());
        state.setLastError(error == null ? null : truncate(error, 500));
        saveState(state);
    }

    public ClientPlatformState heartbeatCheck(ClientPlatform client, Instant now, long timeoutMs) {
        ClientPlatformState state = stateOf(client.getId());
        if (state == null || !ClientPlatformStateEnum.LOGGED_IN.name().equals(state.getState())) return state;
        Instant last = state.getLastHeartbeatAt() != null ? state.getLastHeartbeatAt() : state.getConnectedAt();
        if (last != null && last.plusMillis(timeoutMs).isBefore(now)) {
            state.setState(ClientPlatformStateEnum.DISCONNECTED.name());
            state.setLastError("平台心跳超时");
            state.setUpdateTime(now);
            saveState(state);
        }
        return state;
    }

    public ClientPlatformCmd recordCommand(Long clientPlatformId, String cmdType, String payload, String traceId,
                                           String status, String error) {
        Instant now = Instant.now();
        ClientPlatformCmd cmd = ClientPlatformCmd.builder()
                .commandId(IdGenerator.next("CMD"))
                .clientPlatformId(clientPlatformId)
                .cmdType(cmdType)
                .payload(payload)
                .status(status)
                .sentAt(CommandStatus.PENDING.name().equals(status) ? null : now)
                .ackAt(CommandStatus.ACKED.name().equals(status) ? now : null)
                .retryCount(0)
                .error(error == null ? null : truncate(error, 500))
                .traceId(traceId)
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .rowValid(true)
                .build();
        cmdRepository.insert(cmd);
        return cmd;
    }

    public ClientPlatformCmd markCommand(ClientPlatformCmd cmd, String status, String error) {
        Instant now = Instant.now();
        cmd.setStatus(status);
        if (CommandStatus.SENT.name().equals(status) && cmd.getSentAt() == null) cmd.setSentAt(now);
        if (CommandStatus.ACKED.name().equals(status)) cmd.setAckAt(now);
        cmd.setError(error == null ? null : truncate(error, 500));
        cmd.setUpdateTime(now);
        cmdRepository.update(cmd);
        return cmd;
    }

    public ClientPlatformAccount selectEnabledAccount(ClientPlatform client) {
        if (client == null) return null;
        var accounts = accountRepository.listEnabledByClientPlatformId(client.getId());
        return accounts.isEmpty() ? null : accounts.get(0);
    }

    public String decryptPassword(ClientPlatformAccount account) {
        if (account == null) return null;
        if (!StringUtils.hasText(account.getPassword())) return "";
        return credentialCipher.decrypt(account.getPassword());
    }

    public int encryptionRule(ClientPlatform client) {
        Map<String, Object> mapping = PlatformMappingJson.parse(client == null ? null : client.getMessageMapping());
        Integer configured = PlatformMappingJson.integer(mapping, "encryptionRule", null);
        if (configured != null && configured >= 1 && configured <= 5) return configured;
        return client != null && client.getEncryptType() != null && client.getEncryptType() >= 1
                && client.getEncryptType() <= 5 ? client.getEncryptType() : 1;
    }

    private ClientPlatformState baseState(Long clientPlatformId) {
        return ClientPlatformState.builder()
                .clientPlatformId(clientPlatformId)
                .state(ClientPlatformStateEnum.UNKNOWN.name())
                .failureCount(0)
                .rowVersion(1)
                .createTime(Instant.now())
                .updateTime(Instant.now())
                .rowValid(true)
                .build();
    }

    private String truncate(String text, int max) {
        if (text == null || text.length() <= max) return text;
        return text.substring(0, max);
    }
}
