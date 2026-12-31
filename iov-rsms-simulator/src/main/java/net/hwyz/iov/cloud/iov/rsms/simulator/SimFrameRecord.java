package net.hwyz.iov.cloud.iov.rsms.simulator;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimFrameRecord {
    private Long id;
    private String sessionId;
    private String sourceIp;
    private String protocolVersion;
    private String vin;
    private String messageType;
    private Integer commandFlag;
    private Integer ackFlag;
    private Integer encryptionMethod;
    private String rawHex;
    private String rawBase64;
    private String parsedFieldsJson;
    private String validationStatus;
    private String issuesJson;
    private Instant receivedAt;
    private String responsePolicy;
    private Integer responseAckCode;
    private Boolean responseSent;
    private String error;
}
