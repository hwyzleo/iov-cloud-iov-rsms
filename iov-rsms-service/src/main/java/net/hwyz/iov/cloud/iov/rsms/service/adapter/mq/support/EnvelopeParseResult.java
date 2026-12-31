package net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.support;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EnvelopeParseResult {
    private boolean valid;
    private String error;
    private byte[] rawEnvelope;
    private byte[] payload;
    private String vin;
    private String deviceId;
    private String messageId;
    private String requestId;
    private String correlationId;
    private String traceId;
    private String service;
    private String protocolVersion;
    private String payloadType;
    private Long timestampMs;
    private Long expireAtMs;
}
