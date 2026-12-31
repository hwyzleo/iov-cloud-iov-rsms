package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class ParsedJsonBuilder {

    public Map<String, Object> build(GbPacket packet, byte[] rawPayload) {
        Map<String, Object> root = new LinkedHashMap<>();
        if (packet == null) {
            return root;
        }
        root.put("protocolVersion", packet.getVersion() == null ? null : packet.getVersion().getCode());
        root.put("versionDetected", packet.isVersionDetected());
        root.put("commandFlag", packet.getCommandFlag());
        root.put("commandName", packet.getCommandName());
        root.put("messageType", packet.getMessageType());
        root.put("ackFlag", packet.getAckFlag());
        root.put("ackName", packet.getAckName());
        root.put("vin", packet.getVin());
        root.put("encryptionMethod", packet.getEncryptionMethod());
        root.put("dataLength", packet.getDataLength());
        root.put("checksum", String.format("%02x", packet.getChecksum() & 0xFF));
        root.put("expectedChecksum", packet.getExpectedChecksum() == null ? null
                : String.format("%02x", packet.getExpectedChecksum() & 0xFF));
        root.put("checksumValid", packet.isChecksumValid());
        root.put("parseSuccess", packet.isParseSuccess());
        root.put("errorCode", packet.getErrorCode());
        root.put("errorMessage", packet.getErrorMessage());
        root.put("samplingTime", packet.getSamplingTime());
        root.put("commandFields", packet.getCommandFields());
        root.put("rawFields", packet.getRawFields());
        root.put("derivedFields", packet.getDerivedFields());
        root.put("rawVsDerived", packet.getFieldValues());
        root.put("infoItems", packet.getInfoItems());
        root.put("signature", packet.getSignature());
        root.put("issues", packet.getIssues());
        root.put("rawPayloadLength", rawPayload == null ? 0 : rawPayload.length);
        return root;
    }

    public String parsedJson(GbPacket packet, byte[] rawPayload) {
        return JsonUtils.toJson(build(packet, rawPayload));
    }

    public String rawFieldsJson(GbPacket packet) {
        return packet == null ? null : JsonUtils.toJson(packet.getRawFields());
    }

    public String derivedFieldsJson(GbPacket packet) {
        return packet == null ? null : JsonUtils.toJson(packet.getDerivedFields());
    }

    public String rawVsDerivedJson(GbPacket packet) {
        return packet == null ? null : JsonUtils.toJson(packet.getFieldValues());
    }
}
