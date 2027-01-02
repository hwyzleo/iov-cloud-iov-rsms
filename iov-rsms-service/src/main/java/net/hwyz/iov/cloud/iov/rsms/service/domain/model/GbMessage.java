package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * 领域模型 GbMessage.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class GbMessage {

    private Long id;
    private String messageId;
    private String vin;
    private String protocolVersion;
    private Integer commandFlag;
    private String messageType;
    private Integer ackFlag;
    private Integer encryptionMethod;
    private Instant samplingTime;
    private Instant receiveTime;
    private byte[] rawPayload;
    private String rawHex;
    private Integer payloadLength;
    private String parsedJson;
    private String rawFieldsJson;
    private String derivedFieldsJson;
    private String rawVsDerivedJson;
    private String validationStatus;
    private String errorCode;
    private String errorMessage;
    private Boolean duplicateFlag;
    private Boolean outOfOrderFlag;
    private Boolean lateFlag;
    private String traceId;
    private String sourceMessageId;
    private String externalMessageId;
    private String deviceId;
    private String dedupKey;
    private String sampleKey;
    private Instant createTime;
    private Instant updateTime;
    /** 非持久化投递信息：仅用于列表/导出/详情装配，不映射数据库。 */
    private List<TargetDelivery> deliveries;
}
