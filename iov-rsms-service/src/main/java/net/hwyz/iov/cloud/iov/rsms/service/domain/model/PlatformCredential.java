package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * 领域模型 PlatformCredential.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PlatformCredential {

    private Long id;
    private String credentialRef;
    private String credentialType;
    private String cipherText;
    private String keyId;
    private String algorithm;
    private String iv;
    private String maskedValue;
    private Boolean configured;
    private Instant createTime;
    private Instant updateTime;
}
