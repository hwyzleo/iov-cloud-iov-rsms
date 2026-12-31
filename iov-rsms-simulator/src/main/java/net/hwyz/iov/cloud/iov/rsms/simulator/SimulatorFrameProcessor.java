package net.hwyz.iov.cloud.iov.rsms.simulator;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Encoder;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbFrameUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 模拟服务端平台协议处理：平台登入 0x05/登出 0x06/实时 0x02/补发 0x03/平台心跳 0x07，
 * 应答 0x01 成功 / 0x02 错误 / 0x03 VIN 重复；按配置注入不回应/无效应答/延迟/拒绝/限流/断开。
 */
@Component
public class SimulatorFrameProcessor {

    private static final Gb32960Parser PARSER = new Gb32960Parser();

    private final SimulatorProperties properties;
    private final SimulatorRuntimeConfig runtimeConfig;
    private final SimulatorValidator validator;
    private final SimulatorStore store;

    private final Map<String, Instant> lastSamplingByVin = new ConcurrentHashMap<>();
    private final Map<String, RateWindow> rateWindows = new ConcurrentHashMap<>();

    public SimulatorFrameProcessor(SimulatorProperties properties, SimulatorRuntimeConfig runtimeConfig,
                                   SimulatorValidator validator, SimulatorStore store) {
        this.properties = properties;
        this.runtimeConfig = runtimeConfig;
        this.validator = validator;
        this.store = store;
    }

    public FrameProcessResult process(SimSession session, String sourceIp, byte[] rawFrame, Instant now) {
        Instant receivedAt = now == null ? Instant.now() : now;
        int count = 0;
        List<String> validationErrors = new java.util.ArrayList<>();
        GbPacket packet;
        try {
            packet = PARSER.parse(rawFrame);
        } catch (RuntimeException e) {
            packet = new GbPacket();
            packet.setRawPacket(rawFrame);
            packet.setParseSuccess(false);
            packet.setErrorCode("PARSE_ERROR");
            packet.setErrorMessage(e.getMessage());
            validationErrors.add("PARSE_ERROR");
        }
        String vin = packet.getVin() == null ? null : packet.getVin().trim();
        String version = packet.getVersion() == null ? null : packet.getVersion().getCode();
        Instant previousSampling = vin == null ? null : lastSamplingByVin.get(vin);
        SimValidationResult validation = validator.validate(packet, rawFrame, properties, previousSampling);
        boolean frameBccInvalid = rawFrame == null || rawFrame.length < 25 || !GbFrameUtils.bccValid(rawFrame);
        boolean invalidFrame = frameBccInvalid || validation.hasError() || !packet.isParseSuccess();
        String invalidAction = runtimeConfig.getInvalidFrameAction();

        SimulatorPolicy policy = runtimeConfig.policy();
        if (runtimeConfig.getRateLimitMaxPerWindow() > 0 && session != null) {
            if (rateLimited(session.getSessionId(), receivedAt)) {
                policy = SimulatorPolicy.RATE_LIMIT;
            }
        }
        if (invalidFrame && ("DISCONNECT".equals(invalidAction) || "IGNORE".equals(invalidAction))) {
            policy = "DISCONNECT".equals(invalidAction) ? SimulatorPolicy.DISCONNECT : SimulatorPolicy.IGNORE;
        }

        boolean loginCommand = packet.getVersion() != null && packet.getCommandFlag() == 0x05;
        boolean logoutCommand = packet.getVersion() != null && packet.getCommandFlag() == 0x06;
        boolean loggedInBefore = session != null && Boolean.TRUE.equals(session.getLoggedIn());
        boolean loginValid = true;
        if (loginCommand) {
            loginValid = validateLogin(packet, validation);
        }
        if (packet.getVersion() != null && packet.getCommandFlag() != 0x05 && !loggedInBefore) {
            validation.add("NOT_LOGGED_IN", "ERROR", "PERMISSION_DENIED", "session", null, "平台尚未登入(0x05)");
            validation.setStatus("INVALID");
            invalidFrame = true;
        }

        Integer ackCode = null;
        boolean sendAck = false;
        boolean close = false;
        long delayMs = 0L;
        byte[] ackFrame = null;
        switch (policy) {
            case SUCCESS, DELAY -> {
                if (invalidFrame || !loginValid) {
                    ackCode = 0x02;
                } else if (loginCommand) {
                    ackCode = 0x01;
                } else {
                    ackCode = 0x01;
                }
                ackFrame = buildAck(rawFrame, packet, ackCode);
                sendAck = ackFrame != null;
                if (policy == SimulatorPolicy.DELAY) delayMs = Math.max(1L, runtimeConfig.getDelayMs());
            }
            case ERROR, REJECT -> {
                ackCode = 0x02;
                ackFrame = buildAck(rawFrame, packet, ackCode);
                sendAck = ackFrame != null;
            }
            case VIN_DUPLICATE -> {
                ackCode = 0x03;
                ackFrame = buildAck(rawFrame, packet, ackCode);
                sendAck = ackFrame != null;
            }
            case INVALID_ACK -> {
                byte[] normal = buildAck(rawFrame, packet, 0x01);
                if (normal != null) {
                    ackFrame = Arrays.copyOf(normal, normal.length);
                    ackFrame[ackFrame.length - 1] = (byte) (ackFrame[ackFrame.length - 1] ^ 0xFF);
                    sendAck = true;
                }
                ackCode = null;
            }
            case NO_RESPONSE, IGNORE, RATE_LIMIT -> {
                sendAck = false;
            }
            case DISCONNECT -> {
                close = true;
                sendAck = false;
            }
        }

        // 会话状态更新（仅在校验通过且成功应答时完成登入/登出）
        if (session != null) {
            session.setLastActivityAt(receivedAt);
            session.setFrameCount((session.getFrameCount() == null ? 0 : session.getFrameCount()) + 1);
            if (loginCommand && loginValid && !invalidFrame && sendAck && ackCode != null && ackCode == 0x01) {
                session.setLoggedIn(true);
                session.setStatus("LOGGED_IN");
                session.setProtocolVersion(version);
                session.setUsername(extractLoginUsername(packet));
                session.setUniqueCode(vin);
            }
            if (logoutCommand && sendAck && ackCode != null && ackCode == 0x01) {
                session.setLoggedIn(false);
                session.setStatus("LOGGED_OUT");
                session.setLogoutAt(receivedAt);
            }
            store.updateSession(session);
        }
        if (loginCommand && !loginValid && validation.getIssues().stream()
                .noneMatch(i -> "ACCOUNT_INVALID".equals(i.getType()))) {
            validation.add("ACCOUNT_INVALID", "ERROR", "PERMISSION_DENIED", "username",
                    extractLoginUsername(packet), "平台登入账号/企业唯一识别码/密码校验失败");
            validation.setStatus("INVALID");
        }
        if (packet.getVersion() != null && packet.getSamplingTime() != null && vin != null) {
            lastSamplingByVin.put(vin, packet.getSamplingTime());
        }

        SimFrameRecord record = SimFrameRecord.builder()
                .sessionId(session == null ? null : session.getSessionId())
                .sourceIp(sourceIp)
                .protocolVersion(version)
                .vin(vin)
                .messageType(packet.getMessageType())
                .commandFlag(packet.getVersion() == null ? null : packet.getCommandFlag())
                .ackFlag(packet.getVersion() == null ? null : packet.getAckFlag())
                .encryptionMethod(packet.getVersion() == null ? null : packet.getEncryptionMethod())
                .rawHex(net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils.toHex(rawFrame))
                .rawBase64(rawFrame == null ? null : Base64.getEncoder().encodeToString(rawFrame))
                .parsedFieldsJson(buildParsedFieldsJson(packet))
                .validationStatus(validation.getStatus())
                .issuesJson(SimulatorJson.toJson(SimulatorJson.mask(validation.getIssues())))
                .receivedAt(receivedAt)
                .responsePolicy(policy.name())
                .responseAckCode(ackCode)
                .responseSent(sendAck)
                .error(invalidFrame ? (validation.getIssues().stream()
                        .filter(i -> "ERROR".equalsIgnoreCase(i.getSeverity())).map(i -> i.getType())
                        .findFirst().orElse(packet.getErrorCode())) : null)
                .build();
        store.saveFrame(record);

        FrameProcessResult.FrameProcessResultBuilder result = FrameProcessResult.builder()
                .delayMs(delayMs).closeConnection(close).record(record);
        if (sendAck && ackFrame != null) result.responses(List.of(ackFrame));
        return result.build();
    }

    private boolean rateLimited(String sessionId, Instant now) {
        long windowMs = Math.max(1L, runtimeConfig.getRateLimitWindowMs());
        RateWindow window = rateWindows.computeIfAbsent(sessionId, k -> new RateWindow(now, 0));
        synchronized (window) {
            if (window.start == null || window.start.plusMillis(windowMs).isBefore(now)) {
                window.start = now;
                window.count = 0;
            }
            window.count++;
            return window.count > runtimeConfig.getRateLimitMaxPerWindow();
        }
    }

    private boolean validateLogin(GbPacket packet, SimValidationResult validation) {
        byte[] data = packet.getDataUnit();
        if (data == null || data.length != 41) {
            validation.add("LOGIN_DATA_LENGTH", "ERROR", "INVALID_LENGTH", "platformLogin",
                    String.valueOf(data == null ? 0 : data.length), "平台登入数据单元应为 41 字节（表29/表21）");
            return false;
        }
        String username = GbFrameUtils.asciiTrim(data, 8, 12);
        String password = GbFrameUtils.asciiTrim(data, 20, 20);
        int rule = data[40] & 0xFF;
        if (rule < 0x01 || rule > 0x05) {
            validation.add("LOGIN_ENCRYPTION_RULE", "ERROR", "UNSUPPORTED_ENCRYPTION", "encryptionRule",
                    String.format("%02x", rule), "加密规则非法（表29：0x01~0x05）");
            return false;
        }
        String identifier = packet.getVin() == null ? "" : packet.getVin().trim();
        if (StringUtils.hasText(properties.getExpectedUniqueCodes())) {
            boolean match = Arrays.stream(properties.getExpectedUniqueCodes().split(","))
                    .map(String::trim).filter(StringUtils::hasText)
                    .anyMatch(code -> code.equals(identifier));
            if (!match) {
                validation.add("UNIQUE_CODE_MISMATCH", "ERROR", "PERMISSION_DENIED", "uniqueCode", identifier,
                        "企业唯一识别码不在期望列表");
                return false;
            }
        }
        if (StringUtils.hasText(properties.getExpectedUsername())
                && !properties.getExpectedUsername().equals(username)) {
            validation.add("USERNAME_MISMATCH", "ERROR", "PERMISSION_DENIED", "username", username,
                    "平台登入用户名不匹配");
            return false;
        }
        if (StringUtils.hasText(properties.getExpectedPassword())
                && !properties.getExpectedPassword().equals(password)) {
            validation.add("PASSWORD_MISMATCH", "ERROR", "PERMISSION_DENIED", "password", "******",
                    "平台登入密码不匹配");
            return false;
        }
        return true;
    }

    private String extractLoginUsername(GbPacket packet) {
        byte[] data = packet.getDataUnit();
        if (data == null || data.length < 41) return null;
        return GbFrameUtils.asciiTrim(data, 8, 12);
    }

    private byte[] buildAck(byte[] rawFrame, GbPacket packet, int ackCode) {
        if (rawFrame == null || rawFrame.length < 25 || packet.getVersion() == null) return null;
        try {
            return Gb32960Encoder.buildAck(rawFrame, ackCode);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private String buildParsedFieldsJson(GbPacket packet) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("protocolVersion", packet.getVersion() == null ? null : packet.getVersion().getCode());
        root.put("commandFlag", packet.getCommandFlag());
        root.put("messageType", packet.getMessageType());
        root.put("ackFlag", packet.getAckFlag());
        root.put("vin", packet.getVin());
        root.put("encryptionMethod", packet.getEncryptionMethod());
        root.put("samplingTime", packet.getSamplingTime());
        root.put("parseSuccess", packet.isParseSuccess());
        root.put("errorCode", packet.getErrorCode());
        root.put("errorMessage", packet.getErrorMessage());
        root.put("commandFields", SimulatorJson.mask(packet.getCommandFields()));
        root.put("rawFields", SimulatorJson.mask(packet.getRawFields()));
        root.put("derivedFields", SimulatorJson.mask(packet.getDerivedFields()));
        root.put("infoItems", SimulatorJson.mask(packet.getInfoItems()));
        root.put("signature", SimulatorJson.mask(packet.getSignature()));
        return SimulatorJson.toJson(root);
    }

    private static class RateWindow {
        Instant start;
        int count;

        RateWindow(Instant start, int count) {
            this.start = start;
            this.count = count;
        }
    }
}
