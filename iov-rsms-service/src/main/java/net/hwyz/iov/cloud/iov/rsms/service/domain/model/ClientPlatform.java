package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/** 领域模型 ClientPlatform。 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientPlatform {
    private Long id;
    private String serverPlatformCode;
    private String uniqueCode;
    private Integer collectFrequency;
    private Integer reportFrequency;
    private Integer encryptType;
    private String encryptKey;
    private Boolean enable;
    private String hostname;
    private String description;
    private String vehicleScope;
    private String messageMapping;
    private String accessStatus;
    private Instant lastTestTime;
    private Boolean lastTestSuccess;
    private String lastTestMessage;
    private Instant lastConnectedTime;
    private Instant certExpireTime;
    private Integer rowVersion;
    private Instant createTime;
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
    private String serverPlatformName;
    private String encryptTypeName;
    private Boolean encryptKeyConfigured;
    private String encryptKeyMasked;
    private String sessionState;
    private ClientPlatformState session;
    private Integer accountCount;
}
