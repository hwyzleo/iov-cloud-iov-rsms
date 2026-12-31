package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.mq.producer.RsmsDownlinkProducer;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ClientCommandType;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbDownlinkEncoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformCmdRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.PlatformReconnectPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * P0 车辆下行命令/应答服务：
 * 生成真实 GB/T 32960 下行帧（0x80 查询/0x81 设置/0x82 控制/0x0A 激活应答/0x0B 密钥交换等，按原文附录B/7.6）
 * 通过 Kafka iov.rsms.downlink（Envelope payload_type=rsms.downlink，Key=VIN）下发；
 * 命令状态/重试/超时持久化于 tb_client_platform_cmd；车端上行应答按应答标志/应答码匹配后标记 ACKED。
 * 车辆上行按协议生成应答帧（0x01 成功/错误码）并通过下行 Kafka 返回。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VehicleDownlinkService {

    private final ClientPlatformCmdRepository cmdRepository;
    private final RsmsDownlinkProducer downlinkProducer;
    private final PlatformTcpProperties tcpProperties;

    private static final List<String> VEHICLE_CMD_TYPES = List.of(
            ClientCommandType.QUERY.name(), ClientCommandType.SETTING.name(), ClientCommandType.CONTROL.name(),
            ClientCommandType.ACTIVATION_ACK.name(), ClientCommandType.KEY_EXCHANGE.name());

    public ClientPlatformCmd createAndSendVehicleCommand(String vin, String cmdType, ProtocolVersion version,
                                                         int commandFlag, byte[] dataUnit, String traceId,
                                                         String operator) {
        if (!StringUtils.hasText(vin)) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "vin 不能为空");
        }
        if (version == null) version = ProtocolVersion.V2025;
        if (!GbDownlinkEncoder.supportsDownlink(version, commandFlag)) {
            throw new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                    "协议版本 " + version.getCode() + " 不支持下行命令 0x" + String.format("%02x", commandFlag));
        }
        byte[] frame = GbDownlinkEncoder.frame(version, commandFlag, vin, dataUnit);
        Instant now = Instant.now();
        String commandId = IdGenerator.next("DLC");
        String effectiveTrace = StringUtils.hasText(traceId) ? traceId : commandId;
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("vin", vin);
        payload.put("protocolVersion", version.getCode());
        payload.put("commandFlag", commandFlag);
        payload.put("frameHex", HexUtils.toHex(frame));
        payload.put("operator", operator);
        ClientPlatformCmd cmd = ClientPlatformCmd.builder()
                .commandId(commandId)
                .cmdType(cmdType.trim().toUpperCase(Locale.ROOT))
                .payload(JsonUtils.toJson(payload))
                .status(CommandStatus.PENDING.name())
                .retryCount(0)
                .traceId(effectiveTrace)
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .rowValid(true)
                .build();
        cmdRepository.insert(cmd);
        boolean sent = downlinkProducer.publishDownlink(vin, null, commandId, null, effectiveTrace, frame);
        if (sent) {
            cmd.setStatus(CommandStatus.SENT.name());
            cmd.setSentAt(now);
        } else {
            cmd.setStatus(CommandStatus.FAILED.name());
            cmd.setError("KAFKA_DOWNLINK_SEND_FAILED");
        }
        cmd.setUpdateTime(Instant.now());
        cmdRepository.update(cmd);
        return cmd;
    }

    /** 车端上行按协议生成应答帧（0x01 成功/错误码）并通过下行 Kafka 返回。 */
    public boolean sendUplinkAck(byte[] rawRequest, GbPacket packet, String errorCode, String traceId) {
        if (packet == null || rawRequest == null || rawRequest.length < 25 || packet.getVersion() == null) {
            return false;
        }
        int command = packet.getCommandFlag();
        if (command == 0x05 || command == 0x06 || command == 0x0A) {
            return false;
        }
        if (command < 0x01 || command > 0x0B) {
            return false;
        }
        int ackCode = resolveAckCode(packet.getVersion(), errorCode);
        byte[] ackFrame;
        try {
            ackFrame = Gb32960Encoder.buildAck(rawRequest, ackCode);
        } catch (RuntimeException e) {
            log.warn("车辆上行应答帧生成失败: command={}, error={}", command, e.getClass().getSimpleName());
            return false;
        }
        String vin = packet.getVin();
        if (!StringUtils.hasText(vin)) return false;
        String messageId = "ACK-" + IdGenerator.next("DL").substring(3);
        return downlinkProducer.publishDownlink(vin, null, messageId, null, traceId, ackFrame);
    }

    public int resolveAckCode(ProtocolVersion version, String errorCode) {
        if (!StringUtils.hasText(errorCode)) {
            return AckFlag.SUCCESS.getCode();
        }
        String code = errorCode.trim().toUpperCase(Locale.ROOT);
        if (version == ProtocolVersion.V2016) {
            return AckFlag.OTHER_ERROR.getCode();
        }
        if (code.contains("ENCRYPT")) return 0x07;
        if (code.contains("SIGN")) return 0x05;
        if (code.contains("VIN_NOT") || code.contains("PERMISSION") || code.contains("ACCESS")) return 0x04;
        if (code.contains("VIN_DUPLICATE")) return 0x03;
        if (code.contains("PARSE") || code.contains("STRUCT") || code.contains("LENGTH") || code.contains("BCC")
                || code.contains("COMMAND") || code.contains("INFO_TYPE")) return 0x06;
        return AckFlag.OTHER_ERROR.getCode();
    }

    /** 车端上行应答匹配下行命令：按应答标志/应答码匹配后 ACKED（仅 0x01 成功）。 */
    public ClientPlatformCmd handleVehicleResponse(GbPacket packet) {
        if (packet == null || packet.getAckFlag() == 0xFE || !StringUtils.hasText(packet.getVin())) {
            return null;
        }
        String cmdType = cmdTypeForCommandFlag(packet.getCommandFlag());
        if (cmdType == null) return null;
        List<ClientPlatformCmd> pending = cmdRepository.listByStatusAndTypes(CommandStatus.SENT.name(),
                cmdType.equals("KEY_EXCHANGE") ? List.of("KEY_EXCHANGE") : List.of(cmdType));
        ClientPlatformCmd matched = null;
        for (ClientPlatformCmd cmd : pending) {
            Map<String, Object> payload = parsePayload(cmd.getPayload());
            if (packet.getVin().equalsIgnoreCase(String.valueOf(payload.get("vin")))) {
                matched = cmd;
                if (matched.getId() != null && pending.size() > 1) {
                    // 选择最近创建的命令
                }
            }
        }
        if (matched == null) return null;
        Instant now = Instant.now();
        ProtocolVersion version = packet.getVersion() == null ? ProtocolVersion.V2025 : packet.getVersion();
        if (packet.getAckFlag() == AckFlag.SUCCESS.getCode()) {
            matched.setStatus(CommandStatus.ACKED.name());
            matched.setAckAt(now);
            matched.setError(null);
        } else {
            matched.setStatus(CommandStatus.FAILED.name());
            matched.setError("VEHICLE_REJECTED ack=0x" + String.format("%02x", packet.getAckFlag()));
        }
        matched.setUpdateTime(now);
        cmdRepository.update(matched);
        return matched;
    }

    /** 下行命令重试/超时：查询/设置 3 次、控制每 1min 3 次，达到次数终止 FAILED。 */
    public int retryPendingVehicleCommands(Instant now) {
        Instant at = now == null ? Instant.now() : now;
        List<ClientPlatformCmd> sent = cmdRepository.listByStatusAndTypes(CommandStatus.SENT.name(), VEHICLE_CMD_TYPES);
        int retried = 0;
        for (ClientPlatformCmd cmd : sent) {
            Map<String, Object> payload = parsePayload(cmd.getPayload());
            String frameHex = payload.get("frameHex") == null ? null : String.valueOf(payload.get("frameHex"));
            if (!StringUtils.hasText(frameHex)) continue;
            long interval = PlatformReconnectPolicy.commandRetryDelayMillis(cmd.getCmdType(),
                    tcpProperties.getVehicleCommandRetryIntervalMs());
            Instant baseline = cmd.getSentAt() != null ? cmd.getSentAt() : cmd.getCreateTime();
            if (baseline != null && baseline.plusMillis(interval).isAfter(at)) continue;
            int retryCount = cmd.getRetryCount() == null ? 0 : cmd.getRetryCount();
            int maxRetries = tcpProperties.getVehicleCommandMaxRetries();
            if (retryCount >= maxRetries) {
                cmd.setStatus(CommandStatus.FAILED.name());
                cmd.setError("DOWNLINK_TIMEOUT_AFTER_RETRIES");
                cmd.setUpdateTime(at);
                cmdRepository.update(cmd);
                continue;
            }
            String vin = String.valueOf(payload.get("vin"));
            boolean sentOk = downlinkProducer.publishDownlink(vin, null, cmd.getCommandId(), null,
                    cmd.getTraceId(), HexUtils.fromHex(frameHex));
            cmd.setRetryCount(retryCount + 1);
            cmd.setSentAt(at);
            cmd.setStatus(sentOk ? CommandStatus.SENT.name() : CommandStatus.FAILED.name());
            if (!sentOk) cmd.setError("KAFKA_DOWNLINK_SEND_FAILED");
            cmd.setUpdateTime(at);
            cmdRepository.update(cmd);
            retried++;
        }
        return retried;
    }

    public ClientPlatformCmd findByCommandId(String commandId) {
        return cmdRepository.findByCommandId(commandId)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "下行命令不存在: " + commandId));
    }

    public void handleVehicleUplinkMessage(GbMessage message, GbPacket packet, String errorCode) {
        if (packet != null && packet.getAckFlag() != 0xFE) {
            handleVehicleResponse(packet);
        }
        if (packet != null && packet.getMessageType() != null
                && !"PLATFORM_LOGIN".equals(packet.getMessageType())
                && !"PLATFORM_LOGOUT".equals(packet.getMessageType())) {
            sendUplinkAck(packet.getRawPacket(), packet, errorCode, message == null ? null : message.getTraceId());
        }
    }

    private String cmdTypeForCommandFlag(int flag) {
        return switch (flag) {
            case 0x80 -> ClientCommandType.QUERY.name();
            case 0x81 -> ClientCommandType.SETTING.name();
            case 0x82 -> ClientCommandType.CONTROL.name();
            case 0x0A -> ClientCommandType.ACTIVATION_ACK.name();
            case 0x0B -> ClientCommandType.KEY_EXCHANGE.name();
            default -> null;
        };
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parsePayload(String payloadJson) {
        if (!StringUtils.hasText(payloadJson)) return Map.of();
        Object parsed = JsonUtils.parseObject(payloadJson);
        if (parsed instanceof Map<?, ?> m) return (Map<String, Object>) m;
        return Map.of();
    }
}
