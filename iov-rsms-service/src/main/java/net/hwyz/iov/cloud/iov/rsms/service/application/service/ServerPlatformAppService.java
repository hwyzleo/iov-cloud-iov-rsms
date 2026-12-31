package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.tcp.TcpPlatformClientAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ServerPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformAccessStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 服务端平台（监管平台配置/数据接收方）管理：CRUD/校验/连通性测试/凭据脱敏/审计/乐观锁/逻辑删除。
 */
@Service
@RequiredArgsConstructor
public class ServerPlatformAppService {

    private final ServerPlatformRepository repository;
    private final CredentialService credentialService;
    private final AuditService auditService;

    public PageSlice<ServerPlatform> list(ServerPlatformQuery query) {
        PageSlice<ServerPlatform> page = repository.page(query);
        page.getRecords().forEach(this::enrich);
        return page;
    }

    public List<ServerPlatform> options() {
        List<ServerPlatform> options = repository.listOptions().stream()
                .filter(p -> Boolean.TRUE.equals(p.getEnabled())).toList();
        options.forEach(this::enrich);
        return options;
    }

    public ServerPlatform detail(Long id) {
        ServerPlatform platform = repository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "服务端平台不存在: " + id));
        enrich(platform);
        platform.setDiagnostics(diagnostics(platform));
        return platform;
    }

    public ServerPlatform create(ServerPlatformCommand command, String operator) {
        validate(command);
        String code = command.getCode().trim();
        if (repository.findByCode(code).isPresent()) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "服务端平台 code 已存在: " + code);
        }
        Instant now = Instant.now();
        ServerPlatform platform = ServerPlatform.builder()
                .code(code)
                .name(command.getName().trim())
                .type(parseType(command.getType(), 1))
                .url(trimToNull(command.getUrl()))
                .port(parsePort(command.getPort()))
                .protocol(parseProtocol(command.getProtocol(), "2025"))
                .readWriteSync(command.getReadWriteSync() == null ? Boolean.TRUE : command.getReadWriteSync())
                .heartbeat(command.getHeartbeat() == null ? Boolean.TRUE : command.getHeartbeat())
                .description(command.getDescription())
                .enabled(command.getEnabled() == null ? Boolean.TRUE : command.getEnabled())
                .accessStatus(normalizeAccessStatus(command.getAccessStatus(), "APPROVED"))
                .runState("UNKNOWN")
                .connectionCount(0)
                .credentialRef(trimToNull(command.getCredentialRef()))
                .connectionParams(command.getConnectionParams())
                .networkParams(command.getNetworkParams())
                .securityParams(command.getSecurityParams())
                .certExpireTime(command.getCertExpireTime())
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .rowValid(true)
                .build();
        handleCredential(platform, command, operator);
        repository.insert(platform);
        enrich(platform);
        auditService.success(operator, "SERVER_PLATFORM_CREATE", "SERVER_PLATFORM", String.valueOf(platform.getId()),
                null, platform);
        return platform;
    }

    public ServerPlatform update(Long id, ServerPlatformCommand command, String operator) {
        validate(command);
        ServerPlatform existing = repository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "服务端平台不存在: " + id));
        int expectedVersion = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
        if (command.getRowVersion() != null && !command.getRowVersion().equals(expectedVersion)) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "服务端平台版本冲突");
        }
        ServerPlatform before = copy(existing);
        String code = command.getCode().trim();
        if (!code.equals(existing.getCode())) {
            repository.findByCode(code).filter(other -> !other.getId().equals(id)).ifPresent(other -> {
                throw new RsmsException(RsmsErrorCode.CONFLICT, "服务端平台 code 已存在: " + code);
            });
            existing.setCode(code);
        }
        existing.setName(command.getName().trim());
        if (command.getType() != null) existing.setType(parseType(command.getType(), existing.getType()));
        if (command.getUrl() != null) existing.setUrl(trimToNull(command.getUrl()));
        if (command.getPort() != null) existing.setPort(parsePort(command.getPort()));
        if (command.getProtocol() != null) existing.setProtocol(parseProtocol(command.getProtocol(), existing.getProtocol()));
        if (command.getReadWriteSync() != null) existing.setReadWriteSync(command.getReadWriteSync());
        if (command.getHeartbeat() != null) existing.setHeartbeat(command.getHeartbeat());
        if (command.getDescription() != null) existing.setDescription(command.getDescription());
        if (command.getEnabled() != null) existing.setEnabled(command.getEnabled());
        if (StringUtils.hasText(command.getAccessStatus())) {
            existing.setAccessStatus(normalizeAccessStatus(command.getAccessStatus(), existing.getAccessStatus()));
        }
        if (command.getConnectionParams() != null) existing.setConnectionParams(command.getConnectionParams());
        if (command.getNetworkParams() != null) existing.setNetworkParams(command.getNetworkParams());
        if (command.getSecurityParams() != null) existing.setSecurityParams(command.getSecurityParams());
        if (command.getCertExpireTime() != null) existing.setCertExpireTime(command.getCertExpireTime());
        if (command.getCredentialRef() != null) existing.setCredentialRef(trimToNull(command.getCredentialRef()));
        handleCredential(existing, command, operator);
        existing.setUpdateTime(Instant.now());
        existing.setUpdateBy(operator);
        int updated = repository.update(existing, expectedVersion);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "服务端平台已被并发修改");
        }
        existing.setRowVersion(expectedVersion + 1);
        enrich(existing);
        auditService.success(operator, "SERVER_PLATFORM_UPDATE", "SERVER_PLATFORM", String.valueOf(id), before, existing);
        return existing;
    }

    public void delete(Long id, String operator) {
        ServerPlatform existing = repository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "服务端平台不存在: " + id));
        ServerPlatform before = copy(existing);
        int updated = repository.softDelete(id, Instant.now(), operator);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.NOT_FOUND, "服务端平台不存在或已删除: " + id);
        }
        auditService.success(operator, "SERVER_PLATFORM_DELETE", "SERVER_PLATFORM", String.valueOf(id), before, null);
    }

    public ConnectivityResult testConnectivity(Long id, String operator) {
        ServerPlatform platform = repository.findById(id)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "服务端平台不存在: " + id));
        ConnectivityResult result;
        Instant now = Instant.now();
        if (!StringUtils.hasText(platform.getUrl())) {
            result = ConnectivityResult.builder().success(false).message("连通性测试失败: url 未配置").testedAt(now).build();
        } else {
            String host = TcpPlatformClientAdapter.hostOf(platform);
            int port = TcpPlatformClientAdapter.portOf(platform);
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 3000);
                result = ConnectivityResult.builder().success(true)
                        .message("TCP 连通性测试成功 " + host + ":" + port).testedAt(Instant.now()).build();
            } catch (Exception e) {
                result = ConnectivityResult.builder().success(false)
                        .message("TCP 连通性测试失败 " + host + ":" + port + ": " + e.getClass().getSimpleName()
                                + (e.getMessage() == null ? "" : " - " + e.getMessage()))
                        .testedAt(Instant.now()).build();
            }
        }
        if (result.getTestedAt() == null) result.setTestedAt(Instant.now());
        int version = platform.getRowVersion() == null ? 1 : platform.getRowVersion();
        platform.setLastTestTime(result.getTestedAt());
        platform.setLastTestSuccess(result.isSuccess());
        platform.setLastTestMessage(truncate(result.getMessage(), 500));
        platform.setUpdateTime(Instant.now());
        repository.update(platform, version);
        platform.setRowVersion(version + 1);
        enrich(platform);
        if (result.isSuccess()) {
            auditService.success(operator, "SERVER_PLATFORM_TEST", "SERVER_PLATFORM", String.valueOf(id), null, result);
        } else {
            auditService.failure(operator, "SERVER_PLATFORM_TEST", "SERVER_PLATFORM", String.valueOf(id), null,
                    result, result.getMessage());
        }
        return result;
    }

    public Map<String, Object> status(Long id) {
        ServerPlatform platform = detail(id);
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("id", platform.getId() == null ? null : String.valueOf(platform.getId()));
        status.put("code", platform.getCode());
        status.put("name", platform.getName());
        status.put("runState", platform.getRunState());
        status.put("connectionCount", platform.getConnectionCount());
        status.put("lastConnectedTime", platform.getLastConnectedTime());
        status.put("lastTestTime", platform.getLastTestTime());
        status.put("lastTestSuccess", platform.getLastTestSuccess());
        status.put("lastTestMessage", platform.getLastTestMessage());
        status.put("diagnostics", platform.getDiagnostics());
        return status;
    }

    private void handleCredential(ServerPlatform platform, ServerPlatformCommand command, String operator) {
        if (StringUtils.hasText(command.getCredentialValue())) {
            String ref = StringUtils.hasText(platform.getCredentialRef()) ? platform.getCredentialRef()
                    : "cred_sp_" + (platform.getId() == null ? platform.getCode() : platform.getId());
            platform.setCredentialRef(ref);
            credentialService.configure(ref, command.getCredentialValue(), "PASSWORD", operator);
        } else if (StringUtils.hasText(command.getCredentialRef())) {
            credentialService.ensureReference(platform.getCredentialRef(), operator);
        }
    }

    public void enrich(ServerPlatform platform) {
        if (platform == null) return;
        platform.setTypeName(PlatformType.labelOf(platform.getType()));
        credentialService.enrich(platform);
        if (platform.getDiagnostics() == null) {
            platform.setDiagnostics(diagnostics(platform));
        }
    }

    private String diagnostics(ServerPlatform p) {
        StringBuilder sb = new StringBuilder();
        sb.append("runState=").append(p.getRunState() == null ? "UNKNOWN" : p.getRunState());
        sb.append(", connectionCount=").append(p.getConnectionCount() == null ? 0 : p.getConnectionCount());
        if (p.getLastTestMessage() != null) sb.append(", lastTestMessage=").append(p.getLastTestMessage());
        return sb.toString();
    }

    private void validate(ServerPlatformCommand command) {
        if (command == null) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        if (!StringUtils.hasText(command.getName())) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "name 不能为空");
        if (!StringUtils.hasText(command.getCode())) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "code 不能为空");
        if (command.getCode().trim().length() > 64) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "code 长度不能超过 64");
        if (command.getProtocol() != null) parseProtocol(command.getProtocol(), null);
        if (command.getType() != null) parseType(command.getType(), null);
        if (command.getPort() != null) parsePort(command.getPort());
        if (command.getAccessStatus() != null) normalizeAccessStatus(command.getAccessStatus(), null);
    }

    private Integer parseType(String value, Integer defaultValue) {
        if (!StringUtils.hasText(value)) return defaultValue == null ? 1 : defaultValue;
        Integer code = PlatformType.codeOf(value);
        if (code == null) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "type 非法（1 国标/2 地标/3 企标）");
        return code;
    }

    private String parseProtocol(String value, String defaultValue) {
        if (!StringUtils.hasText(value)) return defaultValue == null ? "2025" : defaultValue;
        return ProtocolVersion.fromCode(value)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED, "协议版本不支持: " + value)).getCode();
    }

    private Integer parsePort(Integer port) {
        if (port == null) return null;
        if (port < 1 || port > 65535) throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "port 必须在 1~65535");
        return port;
    }

    private String normalizeAccessStatus(String accessStatus, String defaultValue) {
        if (!StringUtils.hasText(accessStatus)) return defaultValue == null ? "APPROVED" : defaultValue;
        try {
            return PlatformAccessStatus.valueOf(accessStatus.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "accessStatus 非法");
        }
    }

    private ServerPlatform copy(ServerPlatform source) {
        ServerPlatform target = new ServerPlatform();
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
