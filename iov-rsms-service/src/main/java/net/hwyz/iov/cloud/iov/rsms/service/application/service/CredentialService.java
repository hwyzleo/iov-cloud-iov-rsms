package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SensitiveDataMasker;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Optional;

/**
 * 凭据加密/引用存储服务：响应只输出 credentialConfigured / 掩码，绝不明文落日志/回显。
 */
@Service
@RequiredArgsConstructor
public class CredentialService {

    private final ServerPlatformRepository platformRepository;
    private final CredentialCipher credentialCipher;
    private final AuditService auditService;

    public void configure(String credentialRef, String credentialValue, String credentialType, String operator) {
        if (!StringUtils.hasText(credentialRef)) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "credentialRef 不能为空");
        }
        Optional<PlatformCredential> existing = platformRepository.findCredentialByRef(credentialRef);
        PlatformCredential credential = existing.orElseGet(() -> PlatformCredential.builder()
                .credentialRef(credentialRef)
                .createTime(Instant.now())
                .build());
        Object before = SensitiveDataMasker.maskMap(credentialSummary(credential));
        if (StringUtils.hasText(credentialValue)) {
            String cipher = credentialCipher.encrypt(credentialValue);
            credential.setCredentialType(StringUtils.hasText(credentialType) ? credentialType : "PASSWORD");
            credential.setCipherText(cipher);
            credential.setKeyId("rsms.credential-key");
            credential.setAlgorithm("AES-GCM");
            credential.setIv("embedded");
            credential.setMaskedValue(maskSecret(credentialValue));
            credential.setConfigured(true);
        } else {
            if (credential.getCredentialType() == null) {
                credential.setCredentialType(StringUtils.hasText(credentialType) ? credentialType : "REFERENCE");
            }
            if (credential.getMaskedValue() == null) {
                credential.setMaskedValue("******");
            }
            credential.setConfigured(true);
        }
        credential.setCreateTime(credential.getCreateTime() == null ? Instant.now() : credential.getCreateTime());
        credential.setUpdateTime(Instant.now());
        platformRepository.saveCredential(credential);
        auditService.success(operator, "CREDENTIAL_CONFIGURE", "CREDENTIAL", credentialRef, before,
                credentialSummary(credential));
    }

    public void ensureReference(String credentialRef, String operator) {
        if (!StringUtils.hasText(credentialRef)) {
            return;
        }
        Optional<PlatformCredential> existing = platformRepository.findCredentialByRef(credentialRef);
        if (existing.isEmpty()) {
            configure(credentialRef, null, "REFERENCE", operator);
        }
    }

    public boolean isConfigured(ServerPlatform target) {
        if (target == null) {
            return false;
        }
        if (StringUtils.hasText(target.getCredentialRef())) {
            return true;
        }
        return false;
    }

    public String maskedValue(String credentialRef) {
        if (!StringUtils.hasText(credentialRef)) {
            return null;
        }
        return platformRepository.findCredentialByRef(credentialRef)
                .map(PlatformCredential::getMaskedValue)
                .orElseGet(() -> SensitiveDataMasker.maskText(credentialRef));
    }

    public Optional<String> resolveSecret(String credentialRef) {
        if (!StringUtils.hasText(credentialRef)) {
            return Optional.empty();
        }
        return platformRepository.findCredentialByRef(credentialRef)
                .map(PlatformCredential::getCipherText)
                .filter(StringUtils::hasText)
                .map(credentialCipher::decrypt);
    }

    public void enrich(ServerPlatform target) {
        if (target == null) {
            return;
        }
        target.setCredentialConfigured(isConfigured(target));
        target.setCredentialMasked(maskedValue(target.getCredentialRef()));
    }

    private String maskSecret(String value) {
        return SensitiveDataMasker.maskText(value);
    }

    private java.util.Map<String, Object> credentialSummary(PlatformCredential credential) {
        java.util.Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("credentialRef", credential.getCredentialRef());
        map.put("credentialType", credential.getCredentialType());
        map.put("maskedValue", credential.getMaskedValue());
        map.put("configured", credential.getConfigured());
        map.put("algorithm", credential.getAlgorithm());
        return map;
    }
}
