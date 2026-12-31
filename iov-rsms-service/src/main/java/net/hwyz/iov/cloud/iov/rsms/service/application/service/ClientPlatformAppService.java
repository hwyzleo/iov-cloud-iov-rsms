package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.tcp.TcpPlatformClientAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformAccountCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformCmdCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.ClientPlatformSessionView;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ClientCommandType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.EncryptType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformAccessStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SensitiveDataMasker;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AdapterDeliveryResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformAccount;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.DeliveryContext;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformAccountRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformCmdRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformLoginHistoryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.CommandQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.LoginHistoryQuery;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Locale;

/**
 * 客户端平台（企业侧接入客户端实例/数据发送方）管理：CRUD/校验/凭据脱敏/启停/连通性测试/账号/登录历史/会话/命令。
 */
@Service
@RequiredArgsConstructor
public class ClientPlatformAppService {

    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final ClientPlatformAccountRepository accountRepository;
    private final ClientPlatformLoginHistoryRepository loginHistoryRepository;
    private final ClientPlatformStateRepository stateRepository;
    private final ClientPlatformCmdRepository cmdRepository;
    private final ClientPlatformSessionService sessionService;
    private final PlatformAdapterRegistry adapterRegistry;
    private final CredentialCipher credentialCipher;
    private final AuditService auditService;

    public PageSlice<ClientPlatform> list(ClientPlatformQuery query) {
        PageSlice<ClientPlatform> page = clientPlatformRepository.page(query);
        page.getRecords().forEach(this::enrich);
        return page;
    }

    public ClientPlatform detail(Long id) {
        ClientPlatform platform = clientPlatformRepository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在: " + id));
        enrich(platform);
        return platform;
    }

    public ClientPlatform create(ClientPlatformCommand command, String operator) {
        validate(command);
        ServerPlatform server = requireAvailableServer(command.getServerPlatformCode());
        String uniqueCode = command.getUniqueCode().trim();
        if (clientPlatformRepository.findByServerAndUniqueCode(server.getCode(), uniqueCode).isPresent()) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "该服务端平台下 unique_code 已存在: " + uniqueCode);
        }
        Instant now = Instant.now();
        ClientPlatform platform = ClientPlatform.builder()
                .serverPlatformCode(server.getCode())
                .uniqueCode(uniqueCode)
                .collectFrequency(command.getCollectFrequency() == null ? 30 : parseFrequency(command.getCollectFrequency(), "collectFrequency"))
                .reportFrequency(command.getReportFrequency() == null ? 30 : parseFrequency(command.getReportFrequency(), "reportFrequency"))
                .encryptType(command.getEncryptType() == null ? 1 : parseEncryptType(command.getEncryptType()))
                .encryptKey(StringUtils.hasText(command.getEncryptKey()) ? credentialCipher.encrypt(command.getEncryptKey()) : null)
                .enable(command.getEnable() == null ? Boolean.TRUE : command.getEnable())
                .hostname(trimToNull(command.getHostname()))
                .description(command.getDescription())
                .vehicleScope(command.getVehicleScope())
                .messageMapping(command.getMessageMapping())
                .accessStatus(normalizeAccessStatus(command.getAccessStatus(), "APPROVED"))
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .rowValid(true)
                .build();
        clientPlatformRepository.insert(platform);
        enrich(platform);
        auditService.success(operator, "CLIENT_PLATFORM_CREATE", "CLIENT_PLATFORM", String.valueOf(platform.getId()),
                null, platform);
        return platform;
    }

    public ClientPlatform update(Long id, ClientPlatformCommand command, String operator) {
        validate(command);
        ClientPlatform existing = clientPlatformRepository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在: " + id));
        int expectedVersion = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
        if (command.getRowVersion() != null && !command.getRowVersion().equals(expectedVersion)) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "客户端平台版本冲突");
        }
        ServerPlatform server = requireAvailableServer(command.getServerPlatformCode());
        String uniqueCode = command.getUniqueCode().trim();
        clientPlatformRepository.findByServerAndUniqueCode(server.getCode(), uniqueCode)
                .filter(other -> !other.getId().equals(id)).ifPresent(other -> {
                    throw new RsmsException(RsmsErrorCode.CONFLICT, "该服务端平台下 unique_code 已存在: " + uniqueCode);
                });
        ClientPlatform before = copy(existing);
        existing.setServerPlatformCode(server.getCode());
        existing.setUniqueCode(uniqueCode);
        if (command.getCollectFrequency() != null) existing.setCollectFrequency(parseFrequency(command.getCollectFrequency(), "collectFrequency"));
        if (command.getReportFrequency() != null) existing.setReportFrequency(parseFrequency(command.getReportFrequency(), "reportFrequency"));
        if (command.getEncryptType() != null) existing.setEncryptType(parseEncryptType(command.getEncryptType()));
        if (StringUtils.hasText(command.getEncryptKey())) {
            existing.setEncryptKey(credentialCipher.encrypt(command.getEncryptKey()));
        }
        if (command.getEnable() != null) existing.setEnable(command.getEnable());
        if (command.getHostname() != null) existing.setHostname(trimToNull(command.getHostname()));
        if (command.getDescription() != null) existing.setDescription(command.getDescription());
        if (command.getVehicleScope() != null) existing.setVehicleScope(command.getVehicleScope());
        if (command.getMessageMapping() != null) existing.setMessageMapping(command.getMessageMapping());
        if (StringUtils.hasText(command.getAccessStatus())) {
            existing.setAccessStatus(normalizeAccessStatus(command.getAccessStatus(), existing.getAccessStatus()));
        }
        existing.setUpdateTime(Instant.now());
        existing.setUpdateBy(operator);
        int updated = clientPlatformRepository.update(existing, expectedVersion);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "客户端平台已被并发修改");
        }
        existing.setRowVersion(expectedVersion + 1);
        enrich(existing);
        auditService.success(operator, "CLIENT_PLATFORM_UPDATE", "CLIENT_PLATFORM", String.valueOf(id), before, existing);
        return existing;
    }

    public void delete(Long id, String operator) {
        ClientPlatform existing = clientPlatformRepository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在: " + id));
        ClientPlatform before = copy(existing);
        int updated = clientPlatformRepository.softDelete(id, Instant.now(), operator);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在或已删除: " + id);
        }
        auditService.success(operator, "CLIENT_PLATFORM_DELETE", "CLIENT_PLATFORM", String.valueOf(id), before, null);
    }

    public ConnectivityResult testConnectivity(Long id, String operator) {
        ClientPlatform client = clientPlatformRepository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在: " + id));
        ServerPlatform server = serverPlatformRepository.findByCode(client.getServerPlatformCode())
                .orElse(null);
        ConnectivityResult result;
        try {
            PlatformAdapter adapter = adapterRegistry.select(client, server);
            result = adapter.testConnectivity(client, server);
        } catch (RuntimeException e) {
            result = ConnectivityResult.builder().success(false)
                    .message("连通性测试异常: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " - " + e.getMessage()))
                    .testedAt(Instant.now()).build();
        }
        if (result.getTestedAt() == null) result.setTestedAt(Instant.now());
        int version = client.getRowVersion() == null ? 1 : client.getRowVersion();
        client.setLastTestTime(result.getTestedAt());
        client.setLastTestSuccess(result.isSuccess());
        client.setLastTestMessage(truncate(result.getMessage(), 500));
        client.setUpdateTime(Instant.now());
        clientPlatformRepository.update(client, version);
        client.setRowVersion(version + 1);
        enrich(client);
        if (result.isSuccess()) {
            auditService.success(operator, "CLIENT_PLATFORM_TEST", "CLIENT_PLATFORM", String.valueOf(id), null, result);
        } else {
            auditService.failure(operator, "CLIENT_PLATFORM_TEST", "CLIENT_PLATFORM", String.valueOf(id), null,
                    result, result.getMessage());
        }
        return result;
    }

    public ClientPlatform setEnabled(Long id, boolean enabled, String operator) {
        ClientPlatform client = clientPlatformRepository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在: " + id));
        ClientPlatform before = copy(client);
        int version = client.getRowVersion() == null ? 1 : client.getRowVersion();
        client.setEnable(enabled);
        client.setUpdateTime(Instant.now());
        client.setUpdateBy(operator);
        int updated = clientPlatformRepository.update(client, version);
        if (updated == 0) throw new RsmsException(RsmsErrorCode.CONFLICT, "客户端平台已被并发修改");
        client.setRowVersion(version + 1);
        enrich(client);
        auditService.success(operator, enabled ? "CLIENT_PLATFORM_ENABLE" : "CLIENT_PLATFORM_DISABLE",
                "CLIENT_PLATFORM", String.valueOf(id), before, client);
        return client;
    }

    // ---------------- accounts ----------------

    public List<ClientPlatformAccount> listAccounts(Long clientPlatformId) {
        requireClientPlatform(clientPlatformId);
        List<ClientPlatformAccount> accounts = accountRepository.listByClientPlatformId(clientPlatformId);
        accounts.forEach(this::enrichAccount);
        return accounts;
    }

    public ClientPlatformAccount createAccount(Long clientPlatformId, ClientPlatformAccountCommand command, String operator) {
        requireClientPlatform(clientPlatformId);
        validateAccount(command, true);
        String username = command.getUsername().trim();
        if (accountRepository.findByUsername(clientPlatformId, username).isPresent()) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "账号已存在: " + username);
        }
        Instant now = Instant.now();
        ClientPlatformAccount account = ClientPlatformAccount.builder()
                .clientPlatformId(clientPlatformId)
                .username(username)
                .password(StringUtils.hasText(command.getPassword()) ? credentialCipher.encrypt(command.getPassword()) : null)
                .useLimit(command.getUseLimit() == null ? 0 : command.getUseLimit())
                .enable(command.getEnable() == null ? Boolean.TRUE : command.getEnable())
                .sort(command.getSort() == null ? 99 : command.getSort())
                .description(command.getDescription())
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .rowValid(true)
                .build();
        accountRepository.insert(account);
        enrichAccount(account);
        auditService.success(operator, "CLIENT_PLATFORM_ACCOUNT_CREATE", "CLIENT_PLATFORM_ACCOUNT",
                String.valueOf(account.getId()), null, account);
        return account;
    }

    public ClientPlatformAccount updateAccount(Long clientPlatformId, Long accountId,
                                               ClientPlatformAccountCommand command, String operator) {
        requireClientPlatform(clientPlatformId);
        ClientPlatformAccount existing = accountRepository.findById(accountId)
                .filter(a -> clientPlatformId.equals(a.getClientPlatformId()))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "账号不存在: " + accountId));
        validateAccount(command, false);
        int version = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
        if (command.getRowVersion() != null && !command.getRowVersion().equals(version)) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "账号版本冲突");
        }
        String username = command.getUsername().trim();
        if (!username.equals(existing.getUsername())) {
            accountRepository.findByUsername(clientPlatformId, username)
                    .filter(other -> !other.getId().equals(accountId)).ifPresent(other -> {
                        throw new RsmsException(RsmsErrorCode.CONFLICT, "账号已存在: " + username);
                    });
            existing.setUsername(username);
        }
        if (StringUtils.hasText(command.getPassword())) {
            existing.setPassword(credentialCipher.encrypt(command.getPassword()));
        }
        if (command.getUseLimit() != null) existing.setUseLimit(command.getUseLimit());
        if (command.getEnable() != null) existing.setEnable(command.getEnable());
        if (command.getSort() != null) existing.setSort(command.getSort());
        if (command.getDescription() != null) existing.setDescription(command.getDescription());
        ClientPlatformAccount before = copyAccount(existing);
        existing.setUpdateTime(Instant.now());
        existing.setUpdateBy(operator);
        int updated = accountRepository.update(existing, version);
        if (updated == 0) throw new RsmsException(RsmsErrorCode.CONFLICT, "账号已被并发修改");
        existing.setRowVersion(version + 1);
        enrichAccount(existing);
        auditService.success(operator, "CLIENT_PLATFORM_ACCOUNT_UPDATE", "CLIENT_PLATFORM_ACCOUNT",
                String.valueOf(accountId), before, existing);
        return existing;
    }

    public void deleteAccount(Long clientPlatformId, Long accountId, String operator) {
        requireClientPlatform(clientPlatformId);
        ClientPlatformAccount existing = accountRepository.findById(accountId)
                .filter(a -> clientPlatformId.equals(a.getClientPlatformId()))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "账号不存在: " + accountId));
        ClientPlatformAccount before = copyAccount(existing);
        int updated = accountRepository.softDelete(accountId, Instant.now(), operator);
        if (updated == 0) throw new RsmsException(RsmsErrorCode.NOT_FOUND, "账号不存在或已删除: " + accountId);
        auditService.success(operator, "CLIENT_PLATFORM_ACCOUNT_DELETE", "CLIENT_PLATFORM_ACCOUNT",
                String.valueOf(accountId), before, null);
    }

    // ---------------- login history / session / commands ----------------

    public PageSlice<ClientPlatformLoginHistory> loginHistory(Long clientPlatformId, LoginHistoryQuery query) {
        requireClientPlatform(clientPlatformId);
        query.setClientPlatformId(clientPlatformId);
        return loginHistoryRepository.page(query);
    }

    public ClientPlatformSessionView session(Long clientPlatformId) {
        requireClientPlatform(clientPlatformId);
        ClientPlatformState state = stateRepository.findByClientPlatformId(clientPlatformId).orElse(null);
        List<ClientPlatformCmd> commands = cmdRepository.listRecentByClientPlatformId(clientPlatformId, 20);
        return ClientPlatformSessionView.builder()
                .clientPlatformId(clientPlatformId)
                .state(state == null ? "UNKNOWN" : state.getState())
                .sessionId(state == null ? null : state.getSessionId())
                .remoteAddress(state == null ? null : state.getRemoteAddress())
                .connectedAt(state == null ? null : state.getConnectedAt())
                .lastHeartbeatAt(state == null ? null : state.getLastHeartbeatAt())
                .lastLoginSn(state == null ? null : state.getLastLoginSn())
                .failureCount(state == null ? 0 : (state.getFailureCount() == null ? 0 : state.getFailureCount()))
                .nextRetryAt(state == null ? null : state.getNextRetryAt())
                .lastError(state == null ? null : state.getLastError())
                .commands(commands)
                .build();
    }

    public PageSlice<ClientPlatformCmd> commands(Long clientPlatformId, CommandQuery query) {
        requireClientPlatform(clientPlatformId);
        query.setClientPlatformId(clientPlatformId);
        return cmdRepository.page(query);
    }

    public ClientPlatformCmd createCommand(Long clientPlatformId, ClientPlatformCmdCommand command, String operator) {
        ClientPlatform client = requireClientPlatform(clientPlatformId);
        if (command == null || !StringUtils.hasText(command.getCmdType())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "cmdType 不能为空");
        }
        String cmdType = command.getCmdType().trim().toUpperCase(Locale.ROOT);
        try {
            ClientCommandType.valueOf(cmdType);
        } catch (IllegalArgumentException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "cmdType 非法: " + command.getCmdType());
        }
        String traceId = StringUtils.hasText(command.getTraceId()) ? command.getTraceId().trim() : IdGenerator.next("TRC");
        boolean platformCommand = cmdType.equals(ClientCommandType.LOGIN.name())
                || cmdType.equals(ClientCommandType.LOGOUT.name())
                || cmdType.equals(ClientCommandType.HEARTBEAT.name());
        ServerPlatform server = serverPlatformRepository.findByCode(client.getServerPlatformCode()).orElse(null);
        PlatformAdapter selected = null;
        if (platformCommand && server != null) {
            try {
                selected = adapterRegistry.select(client, server);
            } catch (RuntimeException ignored) {
                selected = null;
            }
        }
        ClientPlatformCmd cmd;
        if (platformCommand && selected instanceof TcpPlatformClientAdapter tcp) {
            // TCP 适配器自行记录 LOGIN/LOGOUT/HEARTBEAT 命令状态与应答
            switch (cmdType) {
                case "LOGIN" -> tcp.performLogin(client, server);
                case "LOGOUT" -> tcp.performLogout(client, server);
                default -> tcp.performHeartbeat(client, server);
            }
            List<ClientPlatformCmd> recent = cmdRepository.listRecentByClientPlatformId(clientPlatformId, 1);
            cmd = recent.isEmpty()
                    ? sessionService.recordCommand(clientPlatformId, cmdType, command.getPayload(), traceId,
                    CommandStatus.PENDING.name(), null)
                    : recent.get(0);
        } else {
            cmd = sessionService.recordCommand(clientPlatformId, cmdType, command.getPayload(), traceId,
                    CommandStatus.PENDING.name(), null);
            if (platformCommand) {
                AdapterDeliveryResult result = selected == null ? null : selected.deliver(client, server,
                        DeliveryContext.builder().clientPlatform(client).serverPlatform(server).traceId(traceId).build());
                if (selected != null && !(selected instanceof TcpPlatformClientAdapter)) {
                    String status = result != null && result.isAckReceived() && result.getAckCode() != null
                            && result.getAckCode() == 0x01 ? CommandStatus.ACKED.name()
                            : (result != null && result.isFailure() ? CommandStatus.FAILED.name()
                            : CommandStatus.SENT.name());
                    cmd = sessionService.markCommand(cmd, status,
                            result == null || result.getErrorMessage() == null ? null : result.getErrorMessage());
                }
            }
        }
        auditService.success(operator, "CLIENT_PLATFORM_COMMAND_CREATE", "CLIENT_PLATFORM_CMD",
                cmd.getCommandId(), null, cmd);
        return cmd;
    }

    public void enrich(ClientPlatform platform) {
        if (platform == null) return;
        serverPlatformRepository.findByCode(platform.getServerPlatformCode()).ifPresent(sp ->
                platform.setServerPlatformName(sp.getName()));
        platform.setEncryptTypeName(EncryptType.nameOf(platform.getEncryptType()));
        boolean keyConfigured = StringUtils.hasText(platform.getEncryptKey());
        platform.setEncryptKeyConfigured(keyConfigured);
        platform.setEncryptKeyMasked(keyConfigured ? maskCipher(platform.getEncryptKey()) : null);
        platform.setSessionState(sessionService.currentState(platform.getId()));
        platform.setSession(stateRepository.findByClientPlatformId(platform.getId()).orElse(null));
        platform.setAccountCount((int) accountRepository.countByClientPlatformId(platform.getId()));
    }

    private String maskCipher(String cipherText) {
        try {
            String plain = credentialCipher.decrypt(cipherText);
            return plain == null ? null : SensitiveDataMasker.maskText(plain);
        } catch (RuntimeException e) {
            return SensitiveDataMasker.maskText("secret");
        }
    }

    private ClientPlatform requireClientPlatform(Long id) {
        return clientPlatformRepository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台不存在: " + id));
    }

    private ServerPlatform requireAvailableServer(String serverPlatformCode) {
        ServerPlatform server = serverPlatformRepository.findByCode(serverPlatformCode.trim())
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND,
                        "绑定的服务端平台不存在: " + serverPlatformCode));
        if (!Boolean.TRUE.equals(server.getEnabled())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "绑定的服务端平台未启用: " + serverPlatformCode);
        }
        if (StringUtils.hasText(server.getAccessStatus()) && !"APPROVED".equalsIgnoreCase(server.getAccessStatus())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "绑定的服务端平台准入状态不可用: "
                    + server.getAccessStatus());
        }
        return server;
    }

    private void validate(ClientPlatformCommand command) {
        if (command == null) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        if (!StringUtils.hasText(command.getServerPlatformCode())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "serverPlatformCode 不能为空");
        }
        if (!StringUtils.hasText(command.getUniqueCode())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "uniqueCode 不能为空");
        }
        if (command.getUniqueCode().trim().length() > 255) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "uniqueCode 长度不能超过 255");
        }
        if (command.getCollectFrequency() != null) parseFrequency(command.getCollectFrequency(), "collectFrequency");
        if (command.getReportFrequency() != null) parseFrequency(command.getReportFrequency(), "reportFrequency");
        if (command.getEncryptType() != null) parseEncryptType(command.getEncryptType());
        if (command.getAccessStatus() != null) normalizeAccessStatus(command.getAccessStatus(), null);
    }

    private void validateAccount(ClientPlatformAccountCommand command, boolean create) {
        if (command == null) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        if (!StringUtils.hasText(command.getUsername())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "username 不能为空");
        }
        if (command.getUsername().trim().length() > 128) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "username 长度不能超过 128");
        }
        if (command.getUseLimit() != null && command.getUseLimit() < 0) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "useLimit 不能小于 0");
        }
        if (command.getSort() != null && command.getSort() < 0) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "sort 不能小于 0");
        }
    }

    private Integer parseFrequency(Integer frequency, String field) {
        if (frequency == null) return null;
        if (frequency < 1 || frequency > 32767) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, field + " 必须在 1~32767 秒");
        }
        return frequency;
    }

    private Integer parseEncryptType(Integer encryptType) {
        if (encryptType == null) return 1;
        EncryptType type = EncryptType.fromCode(encryptType);
        if (type == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT,
                    "encryptType 非法（仅支持 1 不加密/2 RSA/3 AES/4 SM2/5 SM4）");
        }
        return type.getCode();
    }

    private String normalizeAccessStatus(String accessStatus, String defaultValue) {
        if (!StringUtils.hasText(accessStatus)) return defaultValue == null ? "APPROVED" : defaultValue;
        try {
            return PlatformAccessStatus.valueOf(accessStatus.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "accessStatus 非法");
        }
    }

    private void enrichAccount(ClientPlatformAccount account) {
        if (account == null) return;
        account.setPasswordConfigured(StringUtils.hasText(account.getPassword()));
        // 密码密文不回显：服务层不出站，仅持久化/测试可访问字段由装配层剔除
    }

    private ClientPlatform copy(ClientPlatform source) {
        ClientPlatform target = new ClientPlatform();
        BeanUtils.copyProperties(source, target);
        return target;
    }

    private ClientPlatformAccount copyAccount(ClientPlatformAccount source) {
        ClientPlatformAccount target = new ClientPlatformAccount();
        BeanUtils.copyProperties(source, target);
        return target;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String truncate(String value, int max) {
        if (value == null || value.length() <= max) return value;
        return value.substring(0, max);
    }
}
