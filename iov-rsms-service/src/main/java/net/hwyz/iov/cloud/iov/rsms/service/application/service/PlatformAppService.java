package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.PlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformAccessStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformRole;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.PlatformQuery;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;

/**
 * 服务端/客户端平台目标管理（配置/启停/准入/连通性测试/凭据脱敏/审计）。
 */
@Service
@RequiredArgsConstructor
public class PlatformAppService {

    private final PlatformRepository platformRepository;
    private final CredentialService credentialService;
    private final PlatformAdapterRegistry adapterRegistry;
    private final AuditService auditService;

    public PageSlice<PlatformTarget> list(PlatformRole role, PlatformQuery query) {
        query.setRole(role.name());
        PageSlice<PlatformTarget> page = platformRepository.pagePlatforms(query);
        page.getRecords().forEach(credentialService::enrich);
        return page;
    }

    public PlatformTarget detail(PlatformRole role, String id) {
        PlatformTarget target = platformRepository.findPlatformById(id)
                .filter(t -> role.name().equalsIgnoreCase(t.getPlatformRole()))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "平台不存在: " + id));
        credentialService.enrich(target);
        return target;
    }

    public PlatformTarget create(PlatformRole role, PlatformCommand command, String operator) {
        validate(role, command, null);
        String code = command.getCode().trim();
        if (platformRepository.findPlatformByCode(role.name(), code).isPresent()) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "平台编码已存在: " + code);
        }
        Instant now = Instant.now();
        String targetId = IdGenerator.next("PT");
        PlatformTarget target = PlatformTarget.builder()
                .targetId(targetId)
                .platformRole(role.name())
                .platformType(role == PlatformRole.CLIENT ? command.getPlatformType().trim().toUpperCase(Locale.ROOT) : null)
                .name(command.getName().trim())
                .code(code)
                .regionCode(trimToNull(command.getRegionCode()))
                .protocolVersion(ProtocolVersion.fromCode(command.getProtocolVersion())
                        .orElseThrow(() -> new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                                "协议版本不支持: " + command.getProtocolVersion())).getCode())
                .endpointUrl(trimToNull(command.getEndpointUrl()))
                .username(trimToNull(command.getUsername()))
                .credentialRef(trimToNull(command.getCredentialRef()))
                .vehicleScope(command.getVehicleScope())
                .messageMapping(command.getMessageMapping())
                .enabled(command.getEnabled() == null ? Boolean.TRUE : command.getEnabled())
                .accessStatus(normalizeAccessStatus(command.getAccessStatus()))
                .connectionParams(command.getConnectionParams())
                .networkParams(command.getNetworkParams())
                .securityParams(command.getSecurityParams())
                .certExpireTime(command.getCertExpireTime())
                .rowVersion(1)
                .deleted(false)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .build();
        handleCredential(target, command, operator);
        platformRepository.insertPlatform(target);
        credentialService.enrich(target);
        auditService.success(operator, "PLATFORM_CREATE", "PLATFORM", targetId, null, target);
        return target;
    }

    public PlatformTarget update(PlatformRole role, String id, PlatformCommand command, String operator) {
        PlatformTarget existing = platformRepository.findPlatformById(id)
                .filter(t -> role.name().equalsIgnoreCase(t.getPlatformRole()))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "平台不存在: " + id));
        int existingVersion = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
        if (command.getRowVersion() != null && !command.getRowVersion().equals(existingVersion)) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "平台配置版本冲突");
        }
        validate(role, command, id);
        PlatformTarget before = copyForAudit(existing);
        if (StringUtils.hasText(command.getCode()) && !command.getCode().trim().equals(existing.getCode())) {
            platformRepository.findPlatformByCode(role.name(), command.getCode().trim())
                    .filter(other -> !other.getTargetId().equals(id))
                    .ifPresent(other -> {
                        throw new RsmsException(RsmsErrorCode.CONFLICT, "平台编码已存在: " + command.getCode());
                    });
            existing.setCode(command.getCode().trim());
        }
        if (StringUtils.hasText(command.getName())) existing.setName(command.getName().trim());
        if (StringUtils.hasText(command.getRegionCode())) existing.setRegionCode(command.getRegionCode().trim());
        if (StringUtils.hasText(command.getProtocolVersion())) {
            existing.setProtocolVersion(ProtocolVersion.fromCode(command.getProtocolVersion())
                    .orElseThrow(() -> new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                            "协议版本不支持: " + command.getProtocolVersion())).getCode());
        }
        if (role == PlatformRole.CLIENT && StringUtils.hasText(command.getPlatformType())) {
            existing.setPlatformType(command.getPlatformType().trim().toUpperCase(Locale.ROOT));
        }
        if (command.getEndpointUrl() != null) existing.setEndpointUrl(trimToNull(command.getEndpointUrl()));
        if (command.getUsername() != null) existing.setUsername(trimToNull(command.getUsername()));
        if (command.getVehicleScope() != null) existing.setVehicleScope(command.getVehicleScope());
        if (command.getMessageMapping() != null) existing.setMessageMapping(command.getMessageMapping());
        if (command.getEnabled() != null) existing.setEnabled(command.getEnabled());
        if (StringUtils.hasText(command.getAccessStatus())) {
            existing.setAccessStatus(normalizeAccessStatus(command.getAccessStatus()));
        }
        if (command.getConnectionParams() != null) existing.setConnectionParams(command.getConnectionParams());
        if (command.getNetworkParams() != null) existing.setNetworkParams(command.getNetworkParams());
        if (command.getSecurityParams() != null) existing.setSecurityParams(command.getSecurityParams());
        if (command.getCertExpireTime() != null) existing.setCertExpireTime(command.getCertExpireTime());
        if (command.getCredentialRef() != null) existing.setCredentialRef(trimToNull(command.getCredentialRef()));
        handleCredential(existing, command, operator);
        existing.setUpdateTime(Instant.now());
        existing.setUpdateBy(operator);
        int updated = platformRepository.updatePlatform(existing, existingVersion);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "平台配置已被并发修改");
        }
        existing.setRowVersion(existingVersion + 1);
        credentialService.enrich(existing);
        auditService.success(operator, "PLATFORM_UPDATE", "PLATFORM", id, before, existing);
        return existing;
    }

    public void delete(PlatformRole role, String id, String operator) {
        PlatformTarget existing = platformRepository.findPlatformById(id)
                .filter(t -> role.name().equalsIgnoreCase(t.getPlatformRole()))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "平台不存在: " + id));
        PlatformTarget before = copyForAudit(existing);
        int updated = platformRepository.softDeletePlatform(id, Instant.now(), operator);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.NOT_FOUND, "平台不存在或已删除: " + id);
        }
        auditService.success(operator, "PLATFORM_DELETE", "PLATFORM", id, before, null);
    }

    public ConnectivityResult testConnectivity(PlatformRole role, String id, String operator) {
        PlatformTarget target = platformRepository.findPlatformById(id)
                .filter(t -> role.name().equalsIgnoreCase(t.getPlatformRole()))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "平台不存在: " + id));
        ConnectivityResult result;
        try {
            result = adapterRegistry.select(target).testConnectivity(target);
        } catch (RuntimeException e) {
            result = ConnectivityResult.builder().success(false)
                    .message("连通性测试异常: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " - " + e.getMessage()))
                    .testedAt(Instant.now()).build();
        }
        if (result.getTestedAt() == null) {
            result.setTestedAt(Instant.now());
        }
        int version = target.getRowVersion() == null ? 1 : target.getRowVersion();
        target.setLastTestTime(result.getTestedAt());
        target.setLastTestSuccess(result.isSuccess());
        target.setLastTestMessage(result.getMessage() == null ? null
                : result.getMessage().substring(0, Math.min(result.getMessage().length(), 500)));
        target.setUpdateTime(Instant.now());
        platformRepository.updatePlatform(target, version);
        target.setRowVersion(version + 1);
        credentialService.enrich(target);
        if (result.isSuccess()) {
            auditService.success(operator, "PLATFORM_TEST", "PLATFORM", id, null, result);
        } else {
            auditService.failure(operator, "PLATFORM_TEST", "PLATFORM", id, null, result, result.getMessage());
        }
        return result;
    }

    private void handleCredential(PlatformTarget target, PlatformCommand command, String operator) {
        if (StringUtils.hasText(command.getCredentialValue())) {
            String ref = StringUtils.hasText(target.getCredentialRef()) ? target.getCredentialRef()
                    : "cred_" + target.getTargetId();
            target.setCredentialRef(ref);
            credentialService.configure(ref, command.getCredentialValue(), "PASSWORD", operator);
        } else if (StringUtils.hasText(target.getCredentialRef())) {
            credentialService.ensureReference(target.getCredentialRef(), operator);
        }
    }

    private void validate(PlatformRole role, PlatformCommand command, String existingId) {
        if (command == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        }
        if (!StringUtils.hasText(command.getName())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "name 不能为空");
        }
        if (!StringUtils.hasText(command.getCode())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "code 不能为空");
        }
        if (!StringUtils.hasText(command.getProtocolVersion())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "protocolVersion 不能为空");
        }
        if (ProtocolVersion.fromCode(command.getProtocolVersion()).isEmpty()) {
            throw new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                    "协议版本不支持: " + command.getProtocolVersion());
        }
        if (role == PlatformRole.CLIENT) {
            if (!StringUtils.hasText(command.getPlatformType())) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "platformType 不能为空");
            }
            try {
                PlatformType.valueOf(command.getPlatformType().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "platformType 非法");
            }
        }
        if (StringUtils.hasText(command.getAccessStatus())) {
            normalizeAccessStatus(command.getAccessStatus());
        }
    }

    private String normalizeAccessStatus(String accessStatus) {
        if (!StringUtils.hasText(accessStatus)) {
            return PlatformAccessStatus.PENDING.name();
        }
        try {
            return PlatformAccessStatus.valueOf(accessStatus.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "accessStatus 非法");
        }
    }

    private PlatformTarget copyForAudit(PlatformTarget target) {
        PlatformTarget copy = PlatformTarget.builder().build();
        org.springframework.beans.BeanUtils.copyProperties(target, copy);
        return copy;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
