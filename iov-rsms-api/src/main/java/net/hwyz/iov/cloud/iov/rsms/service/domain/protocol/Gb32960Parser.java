package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.FieldQuality;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GB/T 32960.3 协议解析器（2025 主 + 2016 兼容，版本严格隔离）。
 * <p>
 * 解析结果同时保留原始值与业务衍生值；结构/字段异常写入 issues，不修改原始 bytes。
 *
 * @author hwyz_leo
 */
public class Gb32960Parser {

    private static final ZoneOffset BEIJING = ZoneOffset.ofHours(8);
    private static final Charset GB18030 = Charset.forName("GB18030");

    private static final Map<Integer, String> VEHICLE_STATE = Map.of(0x01, "车辆启动状态", 0x02, "熄火", 0x03, "其他状态");
    private static final Map<Integer, String> CHARGE_STATE = Map.of(0x01, "停车充电", 0x02, "行驶充电", 0x03, "未充电状态", 0x04, "充电完成");
    private static final Map<Integer, String> RUN_MODE = Map.of(0x01, "纯电", 0x02, "混动", 0x03, "燃油");
    private static final Map<Integer, String> DCDC_STATE = Map.of(0x01, "工作", 0x02, "断开");
    private static final Map<Integer, String> MOTOR_STATE = Map.of(0x01, "耗电", 0x02, "发电", 0x03, "关闭状态", 0x04, "准备状态");
    private static final Map<Integer, String> COORDINATE_SYSTEM = Map.of(0x01, "WGS84", 0x02, "GCJ02", 0x03, "其他");
    private static final Map<Integer, String> ACTIVATION_STATUS = Map.of(0x01, "激活成功", 0x02, "激活失败");
    private static final Map<Integer, String> ACTIVATION_INFO = Map.of(0x00, "激活成功", 0x01, "芯片已激活", 0x02, "VIN重复");
    private static final Map<Integer, String> KEY_TYPE = Map.of(0x02, "RSA", 0x03, "AES", 0x04, "SM2", 0x05, "SM4");
    private static final Map<Integer, String> ENGINE_STATE_2016 = Map.of(0x01, "启动状态", 0x02, "关闭状态");
    private static final Map<Integer, String> ENCRYPT_RULE = Map.of(0x01, "不加密", 0x02, "RSA", 0x03, "AES",
            0x04, "SM2", 0x05, "SM4");

    private static final Map<Integer, String> GENERAL_ALARM_2025 = new LinkedHashMap<>();
    private static final Map<Integer, String> GENERAL_ALARM_2016 = new LinkedHashMap<>();

    static {
        String[] names2025 = {
                "温度差异报警", "电池高温报警", "车载储能装置类型过压报警", "车载储能装置类型欠压报警",
                "SOC低报警", "最小并联单元过压报警", "最小并联单元欠压报警", "SOC过高报警",
                "SOC跳变报警", "可充电储能系统不匹配报警", "最小并联单元一致性差报警", "绝缘电阻失效报警",
                "DC-DC温度报警", "制动系统报警", "DC-DC状态报警", "驱动电机控制器温度报警",
                "高压互锁状态报警", "驱动电机温度报警", "车载储能装置类型过充报警", "驱动电机超速报警",
                "驱动电机过流报警", "超级电容过温报警", "超级电容过压报警", "可充电储能装置热事件报警",
                "氢气泄漏异常报警", "车载氢系统压力异常报警", "车载氢系统温度异常报警", "燃料电池电堆超温报警"
        };
        for (int i = 0; i < names2025.length; i++) {
            GENERAL_ALARM_2025.put(i, names2025[i]);
        }
        String[] names2016 = {
                "温度差异报警", "电池高温报警", "车载储能装置类型过压报警", "车载储能装置类型欠压报警",
                "SOC低报警", "单体电池过压报警", "单体电池欠压报警", "SOC过高报警",
                "SOC跳变报警", "可充电储能系统不匹配报警", "电池单体一致性差报警", "绝缘报警",
                "DC-DC温度报警", "制动系统报警", "DC-DC状态报警", "驱动电机控制器温度报警",
                "高压互锁状态报警", "驱动电机温度报警", "车载储能装置类型过充"
        };
        for (int i = 0; i < names2016.length; i++) {
            GENERAL_ALARM_2016.put(i, names2016[i]);
        }
    }

    public GbPacket parse(byte[] raw) {
        return parse(raw, null);
    }

    public GbPacket parse(byte[] raw, ProtocolVersion expectedVersion) {
        GbPacket packet = new GbPacket();
        packet.setRawPacket(raw);
        if (raw == null || raw.length < 2) {
            return fatal(packet, "INVALID_START", "报文为空或长度不足起始符", List.of(new ValidationIssue(
                    "INVALID_START", "ERROR", "INVALID_START", "startSymbol", null, "报文为空或长度不足")));
        }
        var detected = ProtocolVersion.fromStart(raw);
        if (detected.isEmpty()) {
            return fatal(packet, "INVALID_START", "起始符非法（2025=$$，2016=##）", List.of(new ValidationIssue(
                    "INVALID_START", "ERROR", "INVALID_START", "startSymbol",
                    HexUtils.toHex(raw, 0, Math.min(2, raw.length)), "起始符非法")));
        }
        packet.setVersion(detected.get());
        packet.setVersionDetected(true);
        if (expectedVersion != null && expectedVersion != detected.get()) {
            packet.getIssues().add(new ValidationIssue("VERSION_MISMATCH", "ERROR", "VERSION_UNSUPPORTED",
                    "version", detected.get().getCode(), "报文起始符版本 " + detected.get().getCode()
                    + " 与期望版本 " + expectedVersion.getCode() + " 不一致"));
        }
        if (raw.length < 25) {
            packet.setErrorCode("INVALID_LENGTH");
            packet.setErrorMessage("报文长度不足最小数据包头");
            packet.getIssues().add(new ValidationIssue("INVALID_LENGTH", "ERROR", "INVALID_LENGTH", "packetLength",
                    String.valueOf(raw.length), "长度不足 25 字节"));
            return packet;
        }

        int command = raw[2] & 0xFF;
        int ack = raw[3] & 0xFF;
        String vin = new String(raw, 4, 17, StandardCharsets.US_ASCII).trim();
        int encryption = raw[21] & 0xFF;
        int dataLength = ((raw[22] & 0xFF) << 8) | (raw[23] & 0xFF);
        packet.setCommandFlag(command);
        CommandFlag commandFlag = CommandFlag.fromCode(command);
        packet.setCommandName(commandFlag.getName());
        packet.setMessageType(commandFlag.getType());
        packet.setAckFlag(ack);
        packet.setAckName(AckFlag.fromCode(ack).name());
        packet.setVin(vin);
        packet.setEncryptionMethod(encryption);
        packet.setDataLength(dataLength);

        int expectedTotal = 24 + dataLength + 1;
        boolean lengthOk = raw.length == expectedTotal;
        if (!lengthOk) {
            packet.getIssues().add(new ValidationIssue("INVALID_LENGTH", "ERROR", "INVALID_LENGTH", "dataLength",
                    String.valueOf(dataLength), "声明长度 " + dataLength + " 期望总长度 " + expectedTotal
                    + "，实际总长度 " + raw.length));
        }
        int actualDataLen = Math.max(0, Math.min(dataLength, raw.length - 25));
        byte[] dataUnit = new byte[actualDataLen];
        System.arraycopy(raw, 24, dataUnit, 0, actualDataLen);
        packet.setDataUnit(dataUnit);

        int checksum = raw[raw.length - 1] & 0xFF;
        packet.setChecksum(checksum);
        int bcc = 0;
        for (int i = 2; i < raw.length - 1; i++) {
            bcc ^= (raw[i] & 0xFF);
        }
        packet.setExpectedChecksum(bcc);
        boolean bccOk = bcc == checksum;
        packet.setChecksumValid(bccOk);
        if (!bccOk) {
            packet.getIssues().add(new ValidationIssue("INVALID_BCC", "ERROR", "INVALID_BCC", "checksum",
                    String.format("%02x", checksum), String.format("期望校验码 %02x", bcc)));
        }

        if (!AckFlag.isValid(detected.get(), ack)) {
            packet.getIssues().add(new ValidationIssue("INVALID_ACK_FLAG", "ERROR", "INVALID_ACK_FLAG", "ackFlag",
                    String.format("%02x", ack), "协议版本 " + detected.get().getCode() + " 未定义该应答标志"));
        }
        boolean commandSupported = detected.get() == ProtocolVersion.V2025
                ? CommandFlag.isSupported2025(command) : CommandFlag.isSupported2016(command);
        if (!commandSupported) {
            packet.getIssues().add(new ValidationIssue("UNSUPPORTED_COMMAND", "ERROR", "UNSUPPORTED_COMMAND",
                    "commandFlag", String.format("%02x", command), "协议版本未定义该命令标识"));
        }
        if (encryption != 0x01) {
            packet.getIssues().add(new ValidationIssue("UNSUPPORTED_ENCRYPTION", "ERROR", "UNSUPPORTED_ENCRYPTION",
                    "encryptionMethod", String.format("%02x", encryption),
                    encryption == 0xFE ? "加密方式异常(0xFE)" : encryption == 0xFF ? "加密方式无效(0xFF)"
                            : "当前仅解析未加密数据单元(0x01)，密文原始保留"));
            packet.setErrorCode("UNSUPPORTED_ENCRYPTION");
            packet.setErrorMessage("加密方式不支持直接解析");
            packet.setParseSuccess(false);
            return packet;
        }
        if (!commandSupported) {
            packet.setErrorCode("UNSUPPORTED_COMMAND");
            packet.setErrorMessage("不支持的命令标识");
            packet.setParseSuccess(false);
            return packet;
        }

        Cursor cursor = new Cursor(dataUnit);
        boolean fatalParse = !lengthOk || !bccOk;
        try {
            parseCommandData(cursor, packet);
        } catch (ParseAbort abort) {
            packet.getIssues().add(new ValidationIssue(abort.type, "ERROR", abort.type, abort.field,
                    abort.rawValue, abort.getMessage()));
            fatalParse = true;
            if (packet.getErrorCode() == null) {
                packet.setErrorCode(abort.type);
                packet.setErrorMessage(abort.getMessage());
            }
        } catch (RuntimeException e) {
            packet.getIssues().add(new ValidationIssue("PARSE_ERROR", "ERROR", "PARSE_ERROR", null, null,
                    e.getClass().getSimpleName() + ": " + e.getMessage()));
            fatalParse = true;
            if (packet.getErrorCode() == null) {
                packet.setErrorCode("PARSE_ERROR");
                packet.setErrorMessage(e.getMessage());
            }
        }
        if (!lengthOk && packet.getErrorCode() == null) {
            packet.setErrorCode("INVALID_LENGTH");
            packet.setErrorMessage("数据单元长度不一致");
        }
        if (!bccOk && packet.getErrorCode() == null) {
            packet.setErrorCode("INVALID_BCC");
            packet.setErrorMessage("BCC 校验失败");
        }
        boolean hasErrorIssue = packet.getIssues().stream()
                .anyMatch(i -> "ERROR".equalsIgnoreCase(i.getSeverity()));
        if (hasErrorIssue) {
            fatalParse = true;
        }
        if (!lengthOk) {
            packet.setErrorCode("INVALID_LENGTH");
            packet.setErrorMessage("数据单元长度与声明不一致");
        } else if (!bccOk) {
            packet.setErrorCode("INVALID_BCC");
            packet.setErrorMessage("BCC 校验失败");
        } else if (fatalParse && packet.getErrorCode() == null) {
            packet.getIssues().stream().filter(i -> "ERROR".equalsIgnoreCase(i.getSeverity())).findFirst()
                    .ifPresent(i -> {
                        packet.setErrorCode(i.getErrorCode() == null ? i.getType() : i.getErrorCode());
                        packet.setErrorMessage(i.getDetail());
                    });
        }
        packet.setParseSuccess(!fatalParse);
        if (fatalParse && packet.getErrorCode() == null) {
            packet.setErrorCode("PARSE_ERROR");
            packet.setErrorMessage("解析失败");
        }
        return packet;
    }

    private GbPacket fatal(GbPacket packet, String code, String message, List<ValidationIssue> issues) {
        packet.setParseSuccess(false);
        packet.setErrorCode(code);
        packet.setErrorMessage(message);
        packet.getIssues().addAll(issues);
        return packet;
    }

    private void parseCommandData(Cursor c, GbPacket packet) {
        ProtocolVersion version = packet.getVersion();
        int command = packet.getCommandFlag();
        FieldCollector f = new FieldCollector();
        // 6.3.2 应答构造：服务端应答变更应答标志、保留报文时间(6B)、删除其余内容并重算校验位。
        // 对 6 字节仅时间应答帧按应答包解析，不按主动报文完整布局解析（如平台登入 41B）。
        if (packet.getAckFlag() != AckFlag.COMMAND.getCode()
                && packet.getDataUnit() != null && packet.getDataUnit().length == 6
                && command != 0x07 && command != 0x08) {
            Instant time = readTime6(c, packet, f, "samplingTime");
            packet.setSamplingTime(time);
            f.mergeInto(packet);
            return;
        }
        switch (command) {
            case 0x01:
                parseVehicleLogin(c, packet, version, f);
                break;
            case 0x02:
            case 0x03:
                parseRealtime(c, packet, version);
                break;
            case 0x04:
                parseLogout(c, packet, f, "logout");
                break;
            case 0x05:
                parsePlatformLogin(c, packet, version, f);
                break;
            case 0x06:
                parseLogout(c, packet, f, "platformLogout");
                break;
            case 0x07:
            case 0x08:
                if (c.remaining() != 0) {
                    packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "ERROR", "TRAILING_BYTES", null,
                            HexUtils.toHex(c.remainingBytes()), "心跳/校时数据单元应为空"));
                }
                break;
            case 0x09:
                parseActivation(c, packet, f);
                break;
            case 0x0A:
                parseActivationAck(c, packet, f);
                break;
            case 0x0B:
                parseKeyExchange(c, packet, f);
                break;
            case 0x80:
                parseQueryCommand(c, packet, version, f);
                break;
            case 0x81:
                parseSettingCommand(c, packet, version, f);
                break;
            case 0x82:
                parseControlCommand(c, packet, version, f);
                break;
            default:
                if (command >= 0xC0 && command <= 0xFE) {
                    f.addHexBytes("customData", c.remaining(), c.remainingBytes());
                    c.pos = c.end;
                }
                break;
        }
        f.mergeInto(packet);
    }

    private void parseVehicleLogin(Cursor c, GbPacket packet, ProtocolVersion version, FieldCollector f) {
        Instant time = readTime6(c, packet, f, "samplingTime");
        packet.setSamplingTime(time);
        int seq = c.u16();
        f.addWordNumber("loginSequence", seq, 0, 65531, 1, 0, null);
        String iccid = c.asciiTrim(20);
        f.addString("iccid", iccid);
        if (version == ProtocolVersion.V2025) {
            int bmsCount = c.u8();
            f.addByteNumber("bmsCount", bmsCount, 0, 20, 1, 0, null);
            int effectiveBmsCount = bmsCount;
            if (isSpecialByte(bmsCount)) {
                effectiveBmsCount = 0;
            } else if (bmsCount > 20) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", "bmsCount", String.format("%02x", bmsCount),
                        "电池管理系统数异常/无效或超出 0~20，无法继续解析包编码");
            }
            List<Integer> packCounts = new ArrayList<>();
            for (int i = 0; i < effectiveBmsCount; i++) {
                int m = c.u8();
                String packCountKey = "bms" + (i + 1) + ".packCount";
                f.addByteNumber(packCountKey, m, 0, 50, 1, 0, null);
                if (isSpecialByte(m)) {
                    packCounts.add(0);
                } else if (m > 50) {
                    throw new ParseAbort("FIELD_OUT_OF_RANGE", packCountKey,
                            String.format("%02x", m), "BMS 对应动力蓄电池包个数异常/无效或超出 0~50");
                } else {
                    packCounts.add(m);
                }
            }
            int totalPack = 0;
            for (int i = 0; i < packCounts.size(); i++) {
                for (int j = 0; j < packCounts.get(i); j++) {
                    String code = c.asciiTrim(24);
                    f.addString("bms" + (i + 1) + ".pack" + (j + 1) + ".code", code);
                    totalPack++;
                }
            }
            f.addWordNumber("batteryPackTotal", totalPack, 0, 65531, 1, 0, null);
        } else {
            int subsystemCount = c.u8();
            f.addByteNumber("energyStorageSubsystemCount", subsystemCount, 0, 250, 1, 0, null);
            int encodeLen = c.u8();
            f.addByteNumber("energyStorageEncodeLength", encodeLen, 0, 50, 1, 0, null);
            boolean subsystemSpecial = isSpecialByte(subsystemCount);
            boolean encodeLenSpecial = isSpecialByte(encodeLen);
            if ((!subsystemSpecial && subsystemCount > 250) || (!encodeLenSpecial && encodeLen > 50)) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", "energyStorageSubsystemCount",
                        subsystemCount + "/" + encodeLen, "2016 可充电储能子系统数/编码长度异常或超范围");
            }
            // 特殊值(0xFE/0xFF)按 0 条子系统/0 字节编码跳过，继续解析后续数据单元
            int effectiveSubsystemCount = subsystemSpecial ? 0 : subsystemCount;
            int effectiveEncodeLen = (subsystemSpecial || encodeLenSpecial) ? 0 : encodeLen;
            int totalCodes = effectiveSubsystemCount * effectiveEncodeLen;
            if (totalCodes > 0) {
                if (totalCodes > c.remaining()) {
                    throw new ParseAbort("TRUNCATED_DATA_UNIT", "energyStorageCodes", null,
                            "2016 可充电储能系统编码不足 n*m 字节");
                }
                Cursor codeCursor = c.subCursor(totalCodes);
                for (int i = 0; i < effectiveSubsystemCount; i++) {
                    String code = effectiveEncodeLen == 0 ? "" : codeCursor.asciiTrim(effectiveEncodeLen);
                    f.addString("energyStorageSubsystem" + (i + 1) + ".code", code);
                }
            }
        }
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "车辆登入数据单元存在未解析尾部字节"));
        }
    }

    private void parseRealtime(Cursor c, GbPacket packet, ProtocolVersion version) {
        FieldCollector timeFields = new FieldCollector();
        Instant time = readTime6(c, packet, timeFields, "samplingTime");
        packet.setSamplingTime(time);
        packet.getCommandFields().putAll(timeFields.rawFields());
        packet.getRawFields().putAll(timeFields.rawFields());
        packet.getDerivedFields().putAll(timeFields.derivedFields());
        packet.getFieldValues().putAll(timeFields.fieldValues());

        Map<Integer, Integer> typeCounts = new LinkedHashMap<>();
        while (c.remaining() > 0) {
            int typePos = c.pos;
            if (version == ProtocolVersion.V2025 && (c.peek() & 0xFF) == 0xFF) {
                c.u8();
                packet.setSignature(parseSignature(c, packet));
                if (c.remaining() > 0) {
                    packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                            HexUtils.toHex(c.remainingBytes()), "签名信息后存在未解析尾部字节"));
                }
                return;
            }
            if (version == ProtocolVersion.V2025 && packet.getSignature() == null && looksLikeSignature(c)) {
                packet.setSignature(parseSignature(c, packet));
                return;
            }
            int typeCode = c.peek() & 0xFF;
            String typeName = infoTypeName(version, typeCode);
            boolean supported = isSupportedInfoType(version, typeCode);
            if (!supported) {
                packet.getIssues().add(new ValidationIssue("UNSUPPORTED_INFO_TYPE", "ERROR", "UNSUPPORTED_INFO_TYPE",
                        "infoType", String.format("%02x", typeCode),
                        "协议版本 " + version.getCode() + " 未定义/未给出统一布局的信息类型 0x"
                                + String.format("%02x", typeCode) + "，剩余字节保留于原始报文"));
                c.pos = c.end;
                break;
            }
            c.u8();
            int count = typeCounts.merge(typeCode, 1, Integer::sum);
            InfoItem item = new InfoItem();
            item.setTypeCode(typeCode);
            item.setTypeName(typeName);
            item.setIndex(count);
            int bodyStart = c.pos;
            try {
                parseInfoBody(c, version, typeCode, item, packet);
                int bodyEnd = c.pos;
                byte[] bodyBytes = new byte[Math.max(0, bodyEnd - bodyStart)];
                System.arraycopy(packet.getDataUnit(), bodyStart, bodyBytes, 0, bodyBytes.length);
                item.setRawHex(HexUtils.toHex(bodyBytes));
                packet.getInfoItems().add(item);
                flattenItem(packet, item);
            } catch (ParseAbort abort) {
                int bodyEnd = c.pos;
                byte[] bodyBytes = new byte[Math.max(0, bodyEnd - bodyStart)];
                System.arraycopy(packet.getDataUnit(), bodyStart, bodyBytes, 0, bodyBytes.length);
                item.setRawHex(HexUtils.toHex(bodyBytes));
                if (!item.getRawFields().isEmpty() || !item.getDerivedFields().isEmpty()) {
                    packet.getInfoItems().add(item);
                    flattenItem(packet, item);
                }
                throw abort;
            }
        }
    }

    private void flattenItem(GbPacket packet, InfoItem item) {
        String prefix = item.getTypeName() + (item.getIndex() > 1 ? "_" + item.getIndex() : "");
        item.getRawFields().forEach((k, v) -> packet.getRawFields().put(prefix + "." + k, v));
        item.getDerivedFields().forEach((k, v) -> packet.getDerivedFields().put(prefix + "." + k, v));
        item.getFieldValues().forEach((k, v) -> packet.getFieldValues().put(prefix + "." + k, v));
    }

    private boolean looksLikeSignature(Cursor c) {
        if (c.remaining() < 7) {
            return false;
        }
        int first = c.data[c.pos] & 0xFF;
        if (first < 0x01 || first > 0x03) {
            return false;
        }
        int rLen = c.u16At(c.pos + 1);
        long sLenPos = (long) c.pos + 3 + rLen;
        if (sLenPos + 2 > c.end) {
            return false;
        }
        int sLen = c.u16At((int) sLenPos);
        long total = 3L + rLen + 2L + sLen;
        return total == c.remaining();
    }

    private SignatureInfo parseSignature(Cursor c, GbPacket packet) {
        int type = c.u8();
        int rLen = c.u16();
        int effectiveRLen = rLen;
        if (isSpecialWord(rLen)) {
            effectiveRLen = 0;
        } else if (rLen > c.remaining()) {
            throw new ParseAbort("TRUNCATED_DATA_UNIT", "signature.r", String.valueOf(rLen), "签名 R 值长度超出剩余字节");
        }
        byte[] r = c.bytes(effectiveRLen);
        int sLen = c.u16();
        int effectiveSLen = sLen;
        if (isSpecialWord(sLen)) {
            effectiveSLen = 0;
        } else if (sLen > c.remaining()) {
            throw new ParseAbort("TRUNCATED_DATA_UNIT", "signature.s", String.valueOf(sLen), "签名 S 值长度超出剩余字节");
        }
        byte[] s = c.bytes(effectiveSLen);
        SignatureInfo info = new SignatureInfo();
        info.setPresent(true);
        info.setSignatureType(type);
        info.setSignatureTypeName(type == 0x01 ? "SM2" : type == 0x02 ? "RSA" : type == 0x03 ? "ECC" : "RESERVED");
        info.setRLength(rLen);
        info.setRHex(HexUtils.toHex(r));
        info.setSLength(sLen);
        info.setSHex(HexUtils.toHex(s));
        FieldCollector f = new FieldCollector();
        f.addByteEnum("signature.type", type, Map.of(0x01, "SM2", 0x02, "RSA", 0x03, "ECC"));
        f.addWordNumber("signature.rLength", rLen, 0, 65531, 1, 0, "bytes");
        f.addWordNumber("signature.sLength", sLen, 0, 65531, 1, 0, "bytes");
        f.addRaw("signature.rHex", info.getRHex(), info.getRHex(), info.getRHex(), null, FieldQuality.VALID);
        f.addRaw("signature.sHex", info.getSHex(), info.getSHex(), info.getSHex(), null, FieldQuality.VALID);
        packet.getRawFields().putAll(f.rawFields());
        packet.getDerivedFields().putAll(f.derivedFields());
        packet.getFieldValues().putAll(f.fieldValues());
        return info;
    }

    private String infoTypeName(ProtocolVersion version, int typeCode) {
        if (version == ProtocolVersion.V2025) {
            switch (typeCode) {
                case 0x01: return "VEHICLE";
                case 0x02: return "DRIVE_MOTOR";
                case 0x03: return "FUEL_CELL_HYDROGEN";
                case 0x04: return "ENGINE";
                case 0x05: return "POSITION";
                case 0x06: return "ALARM";
                case 0x07: return "BATTERY_MIN_PARALLEL_VOLTAGE";
                case 0x08: return "BATTERY_TEMPERATURE";
                case 0x30: return "FUEL_CELL_STACK";
                case 0x31: return "SUPER_CAPACITOR";
                case 0x32: return "SUPER_CAPACITOR_EXTREMUM";
                case 0xFF: return "SIGNATURE";
                default: return typeCode >= 0x80 ? "CUSTOM" : "UNKNOWN_" + Integer.toHexString(typeCode);
            }
        }
        switch (typeCode) {
            case 0x01: return "VEHICLE";
            case 0x02: return "DRIVE_MOTOR";
            case 0x03: return "FUEL_CELL";
            case 0x04: return "ENGINE";
            case 0x05: return "POSITION";
            case 0x06: return "EXTREMUM";
            case 0x07: return "ALARM";
            case 0x08: return "ENERGY_STORAGE_VOLTAGE";
            case 0x09: return "ENERGY_STORAGE_TEMPERATURE";
            default: return typeCode >= 0x80 ? "CUSTOM" : "UNKNOWN_" + Integer.toHexString(typeCode);
        }
    }

    private boolean isSupportedInfoType(ProtocolVersion version, int typeCode) {
        if (version == ProtocolVersion.V2025) {
            return typeCode == 0x01 || typeCode == 0x02 || typeCode == 0x03 || typeCode == 0x04
                    || typeCode == 0x05 || typeCode == 0x06 || typeCode == 0x07 || typeCode == 0x08
                    || typeCode == 0x30 || typeCode == 0x31 || typeCode == 0x32
                    || (typeCode >= 0x80 && typeCode <= 0xFE);
        }
        return typeCode == 0x01 || typeCode == 0x02 || typeCode == 0x03 || typeCode == 0x04
                || typeCode == 0x05 || typeCode == 0x06 || typeCode == 0x07 || typeCode == 0x08
                || typeCode == 0x09 || (typeCode >= 0x80 && typeCode <= 0xFE);
    }

    private void parseInfoBody(Cursor c, ProtocolVersion version, int typeCode, InfoItem item, GbPacket packet) {
        FieldCollector f = new FieldCollector();
        if (version == ProtocolVersion.V2025) {
            switch (typeCode) {
                case 0x01: parseVehicle2025(c, f); break;
                case 0x02: parseMotor2025(c, f); break;
                case 0x03: parseFuelHydrogen2025(c, f); break;
                case 0x04: parseEngine2025(c, f); break;
                case 0x05: parsePosition2025(c, f); break;
                case 0x06: parseAlarm(c, f, packet, true); break;
                case 0x07: parseMinParallelVoltage2025(c, f); break;
                case 0x08: parseBatteryTemperature2025(c, f); break;
                case 0x30: parseFuelStack2025(c, f); break;
                case 0x31: parseSuperCapacitor2025(c, f); break;
                case 0x32: parseSuperCapacitorExtremum2025(c, f); break;
                default:
                    if (typeCode >= 0x80 && typeCode <= 0xFE) {
                        parseCustom(c, f);
                    } else {
                        throw new ParseAbort("UNSUPPORTED_INFO_TYPE", "infoType",
                                String.format("%02x", typeCode), "不支持的信息类型");
                    }
            }
        } else {
            switch (typeCode) {
                case 0x01: parseVehicle2016(c, f); break;
                case 0x02: parseMotor2016(c, f); break;
                case 0x03: parseFuelCell2016(c, f); break;
                case 0x04: parseEngine2016(c, f); break;
                case 0x05: parsePosition2016(c, f); break;
                case 0x06: parseExtremum2016(c, f); break;
                case 0x07: parseAlarm(c, f, packet, false); break;
                case 0x08: parseEnergyStorageVoltage2016(c, f); break;
                case 0x09: parseEnergyStorageTemperature2016(c, f); break;
                default:
                    if (typeCode >= 0x80 && typeCode <= 0xFE) {
                        parseCustom(c, f);
                    } else {
                        throw new ParseAbort("UNSUPPORTED_INFO_TYPE", "infoType",
                                String.format("%02x", typeCode), "不支持的信息类型");
                    }
            }
        }
        f.mergeInto(item);
    }

    private void parseVehicle2025(Cursor c, FieldCollector f) {
        int start = c.pos;
        f.addByteEnum("vehicleStatus", c.u8(), VEHICLE_STATE);
        f.addByteEnum("chargingStatus", c.u8(), CHARGE_STATE);
        f.addByteEnum("runningMode", c.u8(), RUN_MODE);
        f.addWordNumber("speed", c.u16(), 0, 5000, 0.1, 0, "km/h");
        f.addDwordNumber("totalOdometer", c.u32(), 0, 9999999, 0.1, 0, "km");
        f.addWordNumber("totalVoltage", c.u16(), 0, 60000, 0.1, 0, "V");
        f.addWordNumber("totalCurrent", c.u16(), 0, 60000, 0.1, -3000.0, "A");
        f.addByteNumber("soc", c.u8(), 0, 100, 1, 0, "%");
        f.addByteEnum("dcdcStatus", c.u8(), DCDC_STATE);
        addGear(c, f);
        f.addWordNumber("insulationResistance", c.u16(), 0, 60000, 1, 0, "kΩ");
        requireConsumed(c, start, 18, "vehicle");
    }

    private void parseVehicle2016(Cursor c, FieldCollector f) {
        int start = c.pos;
        f.addByteEnum("vehicleStatus", c.u8(), VEHICLE_STATE);
        f.addByteEnum("chargingStatus", c.u8(), CHARGE_STATE);
        f.addByteEnum("runningMode", c.u8(), RUN_MODE);
        f.addWordNumber("speed", c.u16(), 0, 2200, 0.1, 0, "km/h");
        f.addDwordNumber("totalOdometer", c.u32(), 0, 9999999, 0.1, 0, "km");
        f.addWordNumber("totalVoltage", c.u16(), 0, 10000, 0.1, 0, "V");
        f.addWordNumber("totalCurrent", c.u16(), 0, 20000, 0.1, -1000.0, "A");
        f.addByteNumber("soc", c.u8(), 0, 100, 1, 0, "%");
        f.addByteEnum("dcdcStatus", c.u8(), DCDC_STATE);
        addGear(c, f);
        f.addWordNumber("insulationResistance", c.u16(), 0, 60000, 1, 0, "kΩ");
        f.addByteNumber("accelerationPedalTravel", c.u8(), 0, 100, 1, 0, "%");
        int brake = c.u8();
        FieldQuality brakeQ = FieldCollector.qualityOfByte(brake);
        String brakeDerived = brakeQ != FieldQuality.VALID ? null
                : (brake == 0 ? "制动关" : (brake == 0x65 ? "制动有效" : (brake <= 100 ? "行程" + brake + "%" : null)));
        if (brakeQ == FieldQuality.VALID && brake > 100 && brake != 0x65) {
            brakeQ = FieldQuality.OUT_OF_RANGE;
            brakeDerived = null;
        }
        f.addRaw("brakePedalStatus", brake, String.format("%02x", brake), brakeDerived, "%", brakeQ);
        requireConsumed(c, start, 20, "vehicle-2016");
    }

    private void addGear(Cursor c, FieldCollector f) {
        int gear = c.u8();
        FieldQuality quality = FieldQuality.VALID;
        Map<String, Object> derived = new LinkedHashMap<>();
        derived.put("gearInvalid", (gear & 0x80) != 0);
        derived.put("reserved", (gear >> 6) & 0x01);
        derived.put("drivingForce", (gear & 0x20) != 0);
        derived.put("brakingForce", (gear & 0x10) != 0);
        int code = gear & 0x0F;
        String gearName;
        if (code == 0) gearName = "空挡";
        else if (code >= 1 && code <= 6) gearName = code + "挡";
        else if (code == 13) gearName = "倒挡";
        else if (code == 14) gearName = "自动D挡";
        else if (code == 15) gearName = "停车P挡";
        else gearName = "未知(" + code + ")";
        derived.put("gear", gearName);
        derived.put("gearCode", code);
        f.addRaw("gear", gear, String.format("%02x", gear), derived, null, quality);
    }

    private void parseMotor2025(Cursor c, FieldCollector f) {
        int count = c.u8();
        f.addByteNumber("motorCount", count, 1, 253, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count < 1 || count > 253) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "motorCount", String.format("%02x", count),
                    "驱动电机个数异常/无效或超出 1~253");
        }
        for (int i = 1; i <= effectiveCount; i++) {
            String p = "motor" + i + ".";
            f.addByteNumber(p + "sequence", c.u8(), 1, 253, 1, 0, null);
            f.addByteEnum(p + "status", c.u8(), MOTOR_STATE);
            f.addByteNumber(p + "controllerTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
            f.addWordNumber(p + "speed", c.u16(), 0, 65531, 1, -32000.0, "r/min");
            f.addDwordNumber(p + "torque", c.u32(), 0, 400000, 0.1, -20000.0, "N·m");
            f.addByteNumber(p + "temperature", c.u8(), 0, 250, 1, -40.0, "℃");
        }
    }

    private void parseMotor2016(Cursor c, FieldCollector f) {
        int count = c.u8();
        f.addByteNumber("motorCount", count, 1, 253, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count < 1 || count > 253) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "motorCount", String.format("%02x", count),
                    "驱动电机个数异常/无效或超出 1~253");
        }
        for (int i = 1; i <= effectiveCount; i++) {
            String p = "motor" + i + ".";
            f.addByteNumber(p + "sequence", c.u8(), 1, 253, 1, 0, null);
            f.addByteEnum(p + "status", c.u8(), MOTOR_STATE);
            f.addByteNumber(p + "controllerTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
            f.addWordNumber(p + "speed", c.u16(), 0, 65531, 1, -20000.0, "r/min");
            f.addWordNumber(p + "torque", c.u16(), 0, 65531, 0.1, -2000.0, "N·m");
            f.addByteNumber(p + "temperature", c.u8(), 0, 250, 1, -40.0, "℃");
            f.addWordNumber(p + "controllerInputVoltage", c.u16(), 0, 60000, 0.1, 0, "V");
            f.addWordNumber(p + "controllerDcBusCurrent", c.u16(), 0, 20000, 0.1, -1000.0, "A");
        }
    }

    private void parseFuelHydrogen2025(Cursor c, FieldCollector f) {
        f.addWordNumber("hydrogenSystemMaxTemperature", c.u16(), 0, 250, 1, -40.0, "℃");
        f.addByteNumber("hydrogenMaxTemperatureProbeCode", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("hydrogenMaxConcentration", c.u16(), 0, 60000, 0.0001, 0, "%");
        f.addByteNumber("hydrogenMaxConcentrationSensorCode", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("hydrogenMaxPressure", c.u16(), 0, 1000, 0.1, 0, "MPa");
        f.addByteNumber("hydrogenMaxPressureSensorCode", c.u8(), 1, 253, 1, 0, null);
        f.addByteEnum("hvDcdcStatus", c.u8(), DCDC_STATE);
        f.addByteNumber("remainingHydrogenPercent", c.u8(), 0, 100, 1, 0, "%");
        f.addByteNumber("hvDcdcControllerTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
    }

    private void parseFuelCell2016(Cursor c, FieldCollector f) {
        f.addWordNumber("fuelCellVoltage", c.u16(), 0, 20000, 0.1, 0, "V");
        f.addWordNumber("fuelCellCurrent", c.u16(), 0, 20000, 0.1, 0, "A");
        f.addWordNumber("fuelConsumptionRate", c.u16(), 0, 60000, 0.01, 0, "kg/100km");
        int probeCount = c.u16();
        f.addWordNumber("temperatureProbeCount", probeCount, 0, 65531, 1, 0, null);
        int effectiveProbeCount = probeCount;
        if (isSpecialWord(probeCount)) {
            effectiveProbeCount = 0;
        } else if (probeCount > 65531) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "temperatureProbeCount", String.valueOf(probeCount),
                    "2016 燃料电池温度探针总数异常/无效");
        }
        List<Integer> temps = new ArrayList<>();
        for (int i = 0; i < effectiveProbeCount; i++) {
            temps.add(c.u8());
        }
        f.addByteArray("probeTemperatures", temps, 0, 240, 1, -40.0, "℃");
        f.addWordNumber("hydrogenSystemMaxTemperature", c.u16(), 0, 2400, 0.1, -40.0, "℃");
        f.addByteNumber("hydrogenMaxTemperatureProbeCode", c.u8(), 1, 252, 1, 0, null);
        f.addWordNumber("hydrogenMaxConcentration", c.u16(), 0, 60000, 1, 0, "mg/kg");
        f.addByteNumber("hydrogenMaxConcentrationSensorCode", c.u8(), 1, 252, 1, 0, null);
        f.addWordNumber("hydrogenMaxPressure", c.u16(), 0, 1000, 0.1, 0, "MPa");
        f.addByteNumber("hydrogenMaxPressureSensorCode", c.u8(), 1, 252, 1, 0, null);
        f.addByteEnum("hvDcdcStatus", c.u8(), DCDC_STATE);
    }

    private void parseEngine2025(Cursor c, FieldCollector f) {
        f.addWordNumber("crankshaftSpeed", c.u16(), 0, 60000, 1, 0, "r/min");
    }

    private void parseEngine2016(Cursor c, FieldCollector f) {
        f.addByteEnum("engineStatus", c.u8(), ENGINE_STATE_2016);
        f.addWordNumber("crankshaftSpeed", c.u16(), 0, 60000, 1, 0, "r/min");
        f.addWordNumber("fuelConsumptionRate", c.u16(), 0, 60000, 0.01, 0, "L/100km");
    }

    private void parsePosition2025(Cursor c, FieldCollector f) {
        addPositioningStatus(c, f);
        f.addByteEnum("coordinateSystem", c.u8(), COORDINATE_SYSTEM);
        f.addDwordNumber("longitude", c.u32(), 0, 180000000, 0.000001, 0, "°");
        f.addDwordNumber("latitude", c.u32(), 0, 90000000, 0.000001, 0, "°");
    }

    private void parsePosition2016(Cursor c, FieldCollector f) {
        addPositioningStatus(c, f);
        f.addDwordNumber("longitude", c.u32(), 0, 180000000, 0.000001, 0, "°");
        f.addDwordNumber("latitude", c.u32(), 0, 90000000, 0.000001, 0, "°");
    }

    private void addPositioningStatus(Cursor c, FieldCollector f) {
        int status = c.u8();
        Map<String, Object> derived = new LinkedHashMap<>();
        derived.put("validPosition", (status & 0x01) == 0);
        derived.put("southLatitude", (status & 0x02) != 0);
        derived.put("westLongitude", (status & 0x04) != 0);
        derived.put("reservedBits", (status >> 3) & 0x1F);
        FieldQuality q = FieldCollector.qualityOfByte(status);
        f.addRaw("positioningStatus", status, String.format("%02x", status),
                q == FieldQuality.VALID ? derived : null, null, q);
    }

    private void parseExtremum2016(Cursor c, FieldCollector f) {
        f.addByteNumber("maxVoltageSubsystemNo", c.u8(), 1, 250, 1, 0, null);
        f.addByteNumber("maxVoltageCellCode", c.u8(), 1, 250, 1, 0, null);
        f.addWordNumber("maxCellVoltage", c.u16(), 0, 15000, 0.001, 0, "V");
        f.addByteNumber("minVoltageSubsystemNo", c.u8(), 1, 250, 1, 0, null);
        f.addByteNumber("minVoltageCellCode", c.u8(), 1, 250, 1, 0, null);
        f.addWordNumber("minCellVoltage", c.u16(), 0, 15000, 0.001, 0, "V");
        f.addByteNumber("maxTemperatureSubsystemNo", c.u8(), 1, 250, 1, 0, null);
        f.addByteNumber("maxTemperatureProbeCode", c.u8(), 1, 250, 1, 0, null);
        f.addByteNumber("maxTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
        f.addByteNumber("minTemperatureSubsystemNo", c.u8(), 1, 250, 1, 0, null);
        f.addByteNumber("minTemperatureProbeCode", c.u8(), 1, 250, 1, 0, null);
        f.addByteNumber("minTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
    }

    private void parseAlarm(Cursor c, FieldCollector f, GbPacket packet, boolean v2025) {
        int maxLevel = v2025 ? 4 : 3;
        int level = c.u8();
        f.addByteNumber("highestAlarmLevel", level, 0, maxLevel, 1, 0, null);
        long flags = c.u32();
        Map<Integer, String> alarmNames = v2025 ? GENERAL_ALARM_2025 : GENERAL_ALARM_2016;
        List<Integer> activeBits = new ArrayList<>();
        List<String> activeNames = new ArrayList<>();
        for (int bit = 0; bit < 32; bit++) {
            if (((flags >> bit) & 1L) == 1L) {
                activeBits.add(bit);
                activeNames.add(alarmNames.getOrDefault(bit, "预留位" + bit));
            }
        }
        f.addRaw("generalAlarmFlags", flags, String.format("%08x", flags), activeBits, null, FieldQuality.VALID);
        f.addRaw("generalAlarmNames", activeNames, null, activeNames, null, FieldQuality.VALID);
        readFaultList(c, f, "batteryFault", v2025 ? 253 : 252);
        readFaultList(c, f, "motorFault", v2025 ? 253 : 252);
        readFaultList(c, f, "engineFault", v2025 ? 253 : 252);
        readFaultList(c, f, "otherFault", v2025 ? 253 : 252);
        if (v2025) {
            int n5 = c.u8();
            f.addByteNumber("generalAlarmFaultCount", n5, 0, 253, 1, 0, null);
            int effectiveN5 = n5;
            if (isSpecialByte(n5)) {
                effectiveN5 = 0;
            } else if (n5 > 253) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", "generalAlarmFaultCount", String.format("%02x", n5),
                        "通用报警故障总数异常/无效或超出 0~253");
            }
            List<Map<String, Object>> pairs = new ArrayList<>();
            List<Integer> flat = new ArrayList<>();
            for (int i = 0; i < effectiveN5; i++) {
                int bit = c.u8();
                int faultLevel = c.u8();
                Map<String, Object> pair = new LinkedHashMap<>();
                pair.put("bitIndex", bit);
                pair.put("level", faultLevel);
                pair.put("name", alarmNames.getOrDefault(bit, "预留位" + bit));
                pairs.add(pair);
                flat.add(bit);
                flat.add(faultLevel);
            }
            f.addRaw("generalAlarmFaultLevels", flat, null, pairs, null, FieldQuality.VALID);
        }
        // 热事件位（2025 表24 bit23）出现即 4 级故障；在 packet.extra 中保留派生提示
        if (v2025 && ((flags >> 23) & 1L) == 1L) {
            packet.getRawFields().put("thermalEventAlarm", 1);
            packet.getDerivedFields().put("thermalEventAlarm", true);
        }
    }

    private void readFaultList(Cursor c, FieldCollector f, String prefix, int maxCount) {
        int count = c.u8();
        f.addByteNumber(prefix + "Count", count, 0, maxCount, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count > maxCount) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", prefix + "Count", String.format("%02x", count),
                    "故障总数异常/无效或超出有效范围");
        }
        List<Long> codes = new ArrayList<>();
        for (int i = 0; i < effectiveCount; i++) {
            codes.add(c.u32());
        }
        f.addRaw(prefix + "Codes", codes, null, codes, null, FieldQuality.VALID);
    }

    private void parseMinParallelVoltage2025(Cursor c, FieldCollector f) {
        int packCount = c.u8();
        f.addByteNumber("packCount", packCount, 0, 50, 1, 0, null);
        int effectivePackCount = packCount;
        if (isSpecialByte(packCount)) {
            effectivePackCount = 0;
        } else if (packCount > 50) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "packCount", String.format("%02x", packCount),
                    "动力蓄电池包个数异常/无效或超出 0~50");
        }
        for (int i = 1; i <= effectivePackCount; i++) {
            String p = "pack" + i + ".";
            f.addByteNumber(p + "packNo", c.u8(), 1, 50, 1, 0, null);
            f.addWordNumber(p + "packVoltage", c.u16(), 0, 60000, 0.1, 0, "V");
            f.addWordNumber(p + "packCurrent", c.u16(), 0, 60000, 0.1, -3000.0, "A");
            int n = c.u16();
            f.addWordNumber(p + "minParallelUnitTotal", n, 1, 65531, 1, 0, null);
            int effectiveN = n;
            if (isSpecialWord(n)) {
                effectiveN = 0;
            } else if (n < 1 || n > 65531) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", p + "minParallelUnitTotal", String.valueOf(n),
                        "最小并联单元总数异常/无效或超出 1~65531");
            }
            List<Long> voltages = new ArrayList<>();
            for (int j = 0; j < effectiveN; j++) {
                voltages.add((long) c.u16());
            }
            f.addWordArray(p + "minParallelUnitVoltages", voltages, 0, 60000, 0.001, 0, "V");
        }
    }

    private void parseBatteryTemperature2025(Cursor c, FieldCollector f) {
        int packCount = c.u8();
        f.addByteNumber("packCount", packCount, 0, 50, 1, 0, null);
        int effectivePackCount = packCount;
        if (isSpecialByte(packCount)) {
            effectivePackCount = 0;
        } else if (packCount > 50) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "packCount", String.format("%02x", packCount),
                    "动力蓄电池包个数异常/无效或超出 0~50");
        }
        for (int i = 1; i <= effectivePackCount; i++) {
            String p = "pack" + i + ".";
            f.addByteNumber(p + "packNo", c.u8(), 1, 50, 1, 0, null);
            int n = c.u16();
            f.addWordNumber(p + "temperatureProbeTotal", n, 1, 65531, 1, 0, null);
            int effectiveN = n;
            if (isSpecialWord(n)) {
                effectiveN = 0;
            } else if (n < 1 || n > 65531) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", p + "temperatureProbeTotal", String.valueOf(n),
                        "温度探针个数异常/无效或超出 1~65531");
            }
            List<Integer> temps = new ArrayList<>();
            for (int j = 0; j < effectiveN; j++) {
                temps.add(c.u8());
            }
            f.addByteArray(p + "probeTemperatures", temps, 0, 250, 1, -40.0, "℃");
        }
    }

    private void parseFuelStack2025(Cursor c, FieldCollector f) {
        int count = c.u8();
        f.addByteNumber("stackCount", count, 1, 253, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count < 1 || count > 253) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "stackCount", String.format("%02x", count),
                    "燃料电池电堆个数异常/无效或超出 1~253");
        }
        for (int i = 1; i <= effectiveCount; i++) {
            String p = "stack" + i + ".";
            f.addByteNumber(p + "sequence", c.u8(), 1, 253, 1, 0, null);
            f.addWordNumber(p + "voltage", c.u16(), 0, 20000, 0.1, 0, "V");
            f.addWordNumber(p + "current", c.u16(), 0, 20000, 0.1, 0, "A");
            f.addWordNumber(p + "hydrogenInletPressure", c.u16(), 0, 5000, 0.1, -100.0, "kPa");
            f.addWordNumber(p + "airInletPressure", c.u16(), 0, 5000, 0.1, -100.0, "kPa");
            f.addByteNumber(p + "airInletTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
            int n = c.u16();
            f.addWordNumber(p + "coolingWaterOutletProbeTotal", n, 0, 65531, 1, 0, null);
            int effectiveN = n;
            if (isSpecialWord(n)) {
                effectiveN = 0;
            } else if (n > 65531) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", p + "coolingWaterOutletProbeTotal", String.valueOf(n),
                        "冷却水出水口温度探针总数异常/无效");
            }
            List<Integer> temps = new ArrayList<>();
            for (int j = 0; j < effectiveN; j++) {
                temps.add(c.u8());
            }
            f.addByteArray(p + "coolingWaterOutletTemperatures", temps, 0, 250, 1, -40.0, "℃");
        }
    }

    private void parseSuperCapacitor2025(Cursor c, FieldCollector f) {
        f.addByteNumber("managementSystemNo", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("totalVoltage", c.u16(), 0, 10000, 0.1, 0, "V");
        f.addWordNumber("totalCurrent", c.u16(), 0, 60000, 0.1, -3000.0, "A");
        int m = c.u16();
        f.addWordNumber("cellTotal", m, 1, 65531, 1, 0, null);
        int effectiveM = m;
        if (isSpecialWord(m)) {
            effectiveM = 0;
        } else if (m < 1 || m > 65531) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "cellTotal", String.valueOf(m),
                    "超级电容单体总数异常/无效或超出 1~65531");
        }
        List<Long> cellVoltages = new ArrayList<>();
        for (int i = 0; i < effectiveM; i++) {
            cellVoltages.add((long) c.u16());
        }
        f.addWordArray("cellVoltages", cellVoltages, 0, 60000, 0.001, 0, "V");
        int n = c.u16();
        f.addWordNumber("temperatureProbeTotal", n, 1, 65531, 1, 0, null);
        int effectiveN = n;
        if (isSpecialWord(n)) {
            effectiveN = 0;
        } else if (n < 1 || n > 65531) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "temperatureProbeTotal", String.valueOf(n),
                    "超级电容温度探针总数异常/无效或超出 1~65531");
        }
        List<Integer> temps = new ArrayList<>();
        for (int i = 0; i < effectiveN; i++) {
            temps.add(c.u8());
        }
        f.addByteArray("probeTemperatures", temps, 0, 250, 1, -40.0, "℃");
    }

    private void parseSuperCapacitorExtremum2025(Cursor c, FieldCollector f) {
        f.addByteNumber("maxVoltageManagementSystemNo", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("maxVoltageCellCode", c.u16(), 1, 65531, 1, 0, null);
        f.addWordNumber("maxCellVoltage", c.u16(), 0, 60000, 0.001, 0, "V");
        f.addByteNumber("minVoltageManagementSystemNo", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("minVoltageCellCode", c.u16(), 1, 65531, 1, 0, null);
        f.addWordNumber("minCellVoltage", c.u16(), 0, 60000, 0.001, 0, "V");
        f.addByteNumber("maxTemperatureManagementSystemNo", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("maxTemperatureProbeCode", c.u16(), 1, 65531, 1, 0, null);
        f.addByteNumber("maxTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
        f.addByteNumber("minTemperatureManagementSystemNo", c.u8(), 1, 253, 1, 0, null);
        f.addWordNumber("minTemperatureProbeCode", c.u16(), 1, 65531, 1, 0, null);
        f.addByteNumber("minTemperature", c.u8(), 0, 250, 1, -40.0, "℃");
    }

    private void parseEnergyStorageVoltage2016(Cursor c, FieldCollector f) {
        int count = c.u8();
        f.addByteNumber("subsystemCount", count, 1, 250, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count < 1 || count > 250) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "subsystemCount", String.format("%02x", count),
                    "2016 可充电储能子系统个数异常/无效或超出 1~250");
        }
        for (int i = 1; i <= effectiveCount; i++) {
            String p = "subsystem" + i + ".";
            f.addByteNumber(p + "subsystemNo", c.u8(), 1, 250, 1, 0, null);
            f.addWordNumber(p + "packVoltage", c.u16(), 0, 10000, 0.1, 0, "V");
            f.addWordNumber(p + "packCurrent", c.u16(), 0, 20000, 0.1, -1000.0, "A");
            int total = c.u16();
            f.addWordNumber(p + "cellTotal", total, 1, 65531, 1, 0, null);
            int startSeq = c.u16();
            f.addWordNumber(p + "frameStartCellSeq", startSeq, 1, 65531, 1, 0, null);
            int m = c.u8();
            f.addByteNumber(p + "frameCellTotal", m, 1, 200, 1, 0, null);
            int effectiveM = m;
            if (isSpecialByte(m)) {
                effectiveM = 0;
            } else if (m < 1 || m > 200) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", p + "frameCellTotal", String.format("%02x", m),
                        "2016 本帧单体电池总数异常/无效或超出 1~200");
            }
            List<Long> voltages = new ArrayList<>();
            for (int j = 0; j < effectiveM; j++) {
                voltages.add((long) c.u16());
            }
            f.addWordArray(p + "cellVoltages", voltages, 0, 60000, 0.001, 0, "V");
        }
    }

    private void parseEnergyStorageTemperature2016(Cursor c, FieldCollector f) {
        int count = c.u8();
        f.addByteNumber("subsystemCount", count, 1, 250, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count < 1 || count > 250) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "subsystemCount", String.format("%02x", count),
                    "2016 可充电储能子系统个数异常/无效或超出 1~250");
        }
        for (int i = 1; i <= effectiveCount; i++) {
            String p = "subsystem" + i + ".";
            f.addByteNumber(p + "subsystemNo", c.u8(), 1, 250, 1, 0, null);
            int n = c.u16();
            f.addWordNumber(p + "temperatureProbeTotal", n, 1, 65531, 1, 0, null);
            int effectiveN = n;
            if (isSpecialWord(n)) {
                effectiveN = 0;
            } else if (n < 1 || n > 65531) {
                throw new ParseAbort("FIELD_OUT_OF_RANGE", p + "temperatureProbeTotal", String.valueOf(n),
                        "2016 温度探针个数异常/无效或超出 1~65531");
            }
            List<Integer> temps = new ArrayList<>();
            for (int j = 0; j < effectiveN; j++) {
                temps.add(c.u8());
            }
            f.addByteArray(p + "probeTemperatures", temps, 0, 250, 1, -40.0, "℃");
        }
    }

    private void parseCustom(Cursor c, FieldCollector f) {
        int len = c.u16();
        f.addWordNumber("customDataLength", len, 1, 65531, 1, 0, "bytes");
        int effectiveLen = len;
        if (isSpecialWord(len)) {
            effectiveLen = 0;
        } else if (len < 1 || len > 65531) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "customDataLength", String.valueOf(len),
                    "自定义数据长度异常/无效或超出 1~65531");
        }
        if (effectiveLen > c.remaining()) {
            throw new ParseAbort("TRUNCATED_DATA_UNIT", "customData", String.valueOf(len),
                    "自定义数据长度超出剩余字节");
        }
        byte[] data = c.bytes(effectiveLen);
        f.addHexBytes("customData", effectiveLen, data);
    }

    private void parseLogout(Cursor c, GbPacket packet, FieldCollector f, String prefix) {
        Instant time = readTime6(c, packet, f, prefix + "Time");
        packet.setSamplingTime(time);
        int seq = c.u16();
        f.addWordNumber(prefix + "Sequence", seq, 0, 65531, 1, 0, null);
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "登出数据单元存在未解析尾部字节"));
        }
    }

    private void parsePlatformLogin(Cursor c, GbPacket packet, ProtocolVersion version, FieldCollector f) {
        Instant time = readTime6(c, packet, f, "platformLoginTime");
        packet.setSamplingTime(time);
        f.addWordNumber("platformLoginSequence", c.u16(), 0, 65531, 1, 0, null);
        f.addString("username", c.asciiTrim(12));
        f.addMaskedString("password", 20, "******");
        c.bytes(20);
        f.addByteEnum("encryptionRule", c.u8(), ENCRYPT_RULE);
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "平台登入数据单元存在未解析尾部字节"));
        }
    }

    private void parseActivation(Cursor c, GbPacket packet, FieldCollector f) {
        Instant time = readTime6(c, packet, f, "activationTime");
        packet.setSamplingTime(time);
        String chipId = c.asciiTrim(16);
        f.addString("chipId", chipId);
        int pubKeyLen = c.u16();
        f.addWordNumber("publicKeyLength", pubKeyLen, 0, 65531, 1, 0, "bytes");
        int effectivePubKeyLen = pubKeyLen;
        if (isSpecialWord(pubKeyLen)) {
            effectivePubKeyLen = 0;
        } else if (pubKeyLen > 65531 || pubKeyLen > c.remaining()) {
            throw new ParseAbort("TRUNCATED_DATA_UNIT", "publicKey", String.valueOf(pubKeyLen),
                    "公钥长度异常或超出剩余字节");
        }
        byte[] pubKey = c.bytes(effectivePubKeyLen);
        f.addHexBytes("publicKey", effectivePubKeyLen, pubKey);
        f.addString("activationVin", c.asciiTrim(17));
        packet.setSignature(parseSignature(c, packet));
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "激活数据单元存在未解析尾部字节"));
        }
    }

    private void parseActivationAck(Cursor c, GbPacket packet, FieldCollector f) {
        f.addByteEnum("activationStatus", c.u8(), ACTIVATION_STATUS);
        f.addByteEnum("activationInfo", c.u8(), ACTIVATION_INFO);
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "激活应答数据单元存在未解析尾部字节"));
        }
    }

    private void parseKeyExchange(Cursor c, GbPacket packet, FieldCollector f) {
        f.addByteEnum("keyType", c.u8(), KEY_TYPE);
        int keyLen = c.u16();
        f.addWordNumber("keyLength", keyLen, 0, 65531, 1, 0, "bytes");
        int effectiveKeyLen = keyLen;
        if (isSpecialWord(keyLen)) {
            effectiveKeyLen = 0;
        } else if (keyLen > c.remaining()) {
            throw new ParseAbort("TRUNCATED_DATA_UNIT", "key", String.valueOf(keyLen), "密钥长度异常或超出剩余字节");
        }
        byte[] key = c.bytes(effectiveKeyLen);
        f.addRaw("keyMaterial", "******", HexUtils.toHex(key), "******", "bytes", FieldQuality.VALID);
        Instant enable = readTime6(c, packet, f, "keyEnableTime");
        Instant expire = readTime6(c, packet, f, "keyExpireTime");
        if (enable != null) {
            packet.getDerivedFields().put("keyEnableTime", enable.toString());
            packet.getCommandFields().put("keyEnableTime", enable.toString());
        }
        if (expire != null) {
            packet.getDerivedFields().put("keyExpireTime", expire.toString());
            packet.getCommandFields().put("keyExpireTime", expire.toString());
        }
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "密钥交换数据单元存在未解析尾部字节"));
        }
    }

    private void parseQueryCommand(Cursor c, GbPacket packet, ProtocolVersion version, FieldCollector f) {
        Instant time = readTime6(c, packet, f, "queryTime");
        packet.setSamplingTime(time);
        int count = c.u8();
        f.addByteNumber("parameterCount", count, 0, 252, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count > 252) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "parameterCount", String.format("%02x", count),
                    "参数总数异常/无效或超出 0~252");
        }
        List<Integer> ids = new ArrayList<>();
        for (int i = 0; i < effectiveCount; i++) {
            ids.add(c.u8());
        }
        f.addRaw("parameterIds", ids, null, ids, null, FieldQuality.VALID);
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "查询命令存在未解析尾部字节"));
        }
    }

    private void parseSettingCommand(Cursor c, GbPacket packet, ProtocolVersion version, FieldCollector f) {
        Instant time = readTime6(c, packet, f, "settingTime");
        packet.setSamplingTime(time);
        int count = c.u8();
        f.addByteNumber("parameterCount", count, 0, 252, 1, 0, null);
        int effectiveCount = count;
        if (isSpecialByte(count)) {
            effectiveCount = 0;
        } else if (count > 252) {
            throw new ParseAbort("FIELD_OUT_OF_RANGE", "parameterCount", String.format("%02x", count),
                    "参数总数异常/无效或超出 0~252");
        }
        for (int i = 0; i < effectiveCount; i++) {
            int id = c.u8();
            f.addRaw("parameter" + i + ".id", id, String.format("%02x", id), id, null, FieldQuality.VALID);
            parseParameterValue(c, version, id, f, "parameter" + i + ".");
        }
        if (c.remaining() > 0) {
            packet.getIssues().add(new ValidationIssue("TRAILING_BYTES", "WARN", "TRAILING_BYTES", null,
                    HexUtils.toHex(c.remainingBytes()), "设置命令存在未解析尾部字节"));
        }
    }

    private void parseParameterValue(Cursor c, ProtocolVersion version, int id, FieldCollector f, String p) {
        if (version == ProtocolVersion.V2025) {
            switch (id) {
                case 0x01, 0x06, 0x0A, 0x0B, 0x0F:
                    f.addWordNumber(p + "value", c.u16(), 0, 65535, 1, 0, null); return;
                case 0x02, 0x03, 0x09, 0x0C, 0x10:
                    f.addByteNumber(p + "value", c.u8(), 0, 255, 1, 0, null); return;
                case 0x04:
                    int m = c.u8();
                    f.addByteNumber(p + "domainLength", m, 0, 255, 1, 0, null);
                    int effectiveM = isSpecialByte(m) ? 0 : m;
                    f.addString(p + "domain", effectiveM > 0 ? c.asciiTrim(effectiveM) : "");
                    return;
                case 0x05:
                    int ml = 0;
                    // 表B.8 0x05 域名长度由 0x04 给出；无上下文时按到包尾处理
                    f.addString(p + "domain", c.remaining() > 0 ? c.asciiTrim(c.remaining()) : "");
                    return;
                case 0x07, 0x08:
                    f.addString(p + "version", c.asciiTrim(5)); return;
                case 0x0D:
                    int n = c.u8();
                    f.addByteNumber(p + "domainLength", n, 0, 255, 1, 0, null);
                    return;
                case 0x0E:
                    f.addString(p + "domain", c.remaining() > 0 ? c.asciiTrim(c.remaining()) : "");
                    return;
                default:
                    if (id >= 0x80 && id <= 0xFE) {
                        f.addHexBytes(p + "customValue", c.remaining(), c.remainingBytes());
                        c.pos = c.end;
                        return;
                    }
                    throw new ParseAbort("UNSUPPORTED_COMMAND", p + "id", String.format("%02x", id),
                            "设置命令参数 ID 未定义长度，无法继续解析");
            }
        }
        switch (id) {
            case 0x01, 0x02, 0x03, 0x06, 0x0A, 0x0B, 0x0F:
                f.addWordNumber(p + "value", c.u16(), 0, 65535, 1, 0, null); return;
            case 0x04:
                int m = c.u8();
                f.addByteNumber(p + "domainLength", m, 0, 255, 1, 0, null);
                int effectiveM = isSpecialByte(m) ? 0 : m;
                f.addString(p + "domain", effectiveM > 0 ? c.asciiTrim(effectiveM) : "");
                return;
            case 0x05:
                f.addString(p + "domain", c.remaining() > 0 ? c.asciiTrim(c.remaining()) : "");
                return;
            case 0x07, 0x08:
                f.addString(p + "version", c.asciiTrim(5)); return;
            case 0x09, 0x0C, 0x10:
                f.addByteNumber(p + "value", c.u8(), 0, 255, 1, 0, null); return;
            case 0x0D:
                f.addByteNumber(p + "domainLength", c.u8(), 0, 255, 1, 0, null); return;
            case 0x0E:
                f.addString(p + "domain", c.remaining() > 0 ? c.asciiTrim(c.remaining()) : ""); return;
            default:
                if (id >= 0x80 && id <= 0xFE) {
                    f.addHexBytes(p + "customValue", c.remaining(), c.remainingBytes());
                    c.pos = c.end;
                    return;
                }
                throw new ParseAbort("UNSUPPORTED_COMMAND", p + "id", String.format("%02x", id),
                        "设置命令参数 ID 未定义长度，无法继续解析");
        }
    }

    private void parseControlCommand(Cursor c, GbPacket packet, ProtocolVersion version, FieldCollector f) {
        Instant time = readTime6(c, packet, f, "controlTime");
        packet.setSamplingTime(time);
        int commandId = c.u8();
        Map<Integer, String> commands = Map.of(0x00, "未用", 0x01, "远程升级", 0x02, "车载终端关机",
                0x03, "车载终端复位", 0x04, "车载终端恢复出厂设置", 0x05, "断开数据通信链路",
                0x06, "车载终端报警/预警", 0x07, "开启抽样监测链路");
        f.addByteEnum("controlCommandId", commandId, commands);
        if (commandId == 0x06 && c.remaining() >= 1) {
            int warningLevel = c.u8();
            Map<Integer, String> levels = Map.of(0x00, "无报警", 0x01, "1级报警", 0x02, "2级报警",
                    0x03, "3级报警", 0x04, "4级报警");
            f.addByteEnum("warningLevel", warningLevel, levels);
        }
        if (c.remaining() > 0) {
            f.addHexBytes("commandParameters", c.remaining(), c.remainingBytes());
            c.pos = c.end;
        }
    }

    /** 单字节计数字段是否为协议特殊值（0xFE 异常 / 0xFF 无效）：按 0 条跳过列表且不视为帧结构错误。 */
    private static boolean isSpecialByte(int raw) {
        return FieldCollector.qualityOfByte(raw) != FieldQuality.VALID;
    }

    /** 双字节计数字段是否为协议特殊值（0xFFFE 异常 / 0xFFFF 无效）：按 0 条跳过列表且不视为帧结构错误。 */
    private static boolean isSpecialWord(int raw) {
        return FieldCollector.qualityOfWord(raw) != FieldQuality.VALID;
    }

    private Instant readTime6(Cursor c, GbPacket packet, FieldCollector f, String key) {
        byte[] raw = c.bytes(6);
        String hex = HexUtils.toHex(raw);
        int year = raw[0] & 0xFF;
        int month = raw[1] & 0xFF;
        int day = raw[2] & 0xFF;
        int hour = raw[3] & 0xFF;
        int minute = raw[4] & 0xFF;
        int second = raw[5] & 0xFF;
        LocalDateTime ldt;
        try {
            ldt = LocalDateTime.of(2000 + year, month, day, hour, minute, second);
        } catch (DateTimeException e) {
            packet.getIssues().add(new ValidationIssue("TIME_INVALID", "ERROR", "TIME_INVALID", key, hex,
                    "时间字段非法: " + year + "-" + month + "-" + day + " " + hour + ":" + minute + ":" + second));
            f.addRaw(key, hex, hex, null, null, FieldQuality.INVALID);
            return null;
        }
        Instant instant = ldt.atOffset(BEIJING).toInstant();
        f.addRaw(key, hex, hex, instant.toString(), null, FieldQuality.VALID);
        return instant;
    }

    private void requireConsumed(Cursor c, int start, int expected, String name) {
        int consumed = c.pos - start;
        if (consumed != expected) {
            throw new ParseAbort("TRUNCATED_DATA_UNIT", name, String.valueOf(consumed),
                    name + " 期望 " + expected + " 字节，实际 " + consumed);
        }
    }

    private static class ParseAbort extends RuntimeException {
        private final String type;
        private final String field;
        private final String rawValue;

        ParseAbort(String type, String field, String rawValue, String message) {
            super(message);
            this.type = type;
            this.field = field;
            this.rawValue = rawValue;
        }
    }

    private static class Cursor {
        private final byte[] data;
        private int pos;
        private final int end;

        Cursor(byte[] data) {
            this(data, 0, data.length);
        }

        Cursor(byte[] data, int pos, int end) {
            this.data = data;
            this.pos = pos;
            this.end = end;
        }

        int remaining() {
            return end - pos;
        }

        int peek() {
            if (pos >= end) {
                throw new ParseAbort("TRUNCATED_DATA_UNIT", null, null, "数据单元意外结束");
            }
            return data[pos] & 0xFF;
        }

        int u8() {
            if (pos + 1 > end) {
                throw new ParseAbort("TRUNCATED_DATA_UNIT", null, null, "读取 BYTE 超出数据单元长度");
            }
            return data[pos++] & 0xFF;
        }

        int u16() {
            if (pos + 2 > end) {
                throw new ParseAbort("TRUNCATED_DATA_UNIT", null, null, "读取 WORD 超出数据单元长度");
            }
            int v = ((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        int u16At(int index) {
            if (index + 2 > end) {
                return 0;
            }
            return ((data[index] & 0xFF) << 8) | (data[index + 1] & 0xFF);
        }

        long u32() {
            if (pos + 4 > end) {
                throw new ParseAbort("TRUNCATED_DATA_UNIT", null, null, "读取 DWORD 超出数据单元长度");
            }
            long v = ((long) (data[pos] & 0xFF) << 24) | ((long) (data[pos + 1] & 0xFF) << 16)
                    | ((long) (data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        byte[] bytes(int n) {
            if (n < 0 || pos + n > end) {
                throw new ParseAbort("TRUNCATED_DATA_UNIT", null, null, "读取字节数组超出数据单元长度");
            }
            byte[] out = new byte[n];
            System.arraycopy(data, pos, out, 0, n);
            pos += n;
            return out;
        }

        String asciiTrim(int n) {
            byte[] b = bytes(n);
            int len = 0;
            while (len < b.length && b[len] != 0) {
                len++;
            }
            String s = new String(b, 0, len, StandardCharsets.US_ASCII);
            return s.trim();
        }

        String gb18030Trim(int n) {
            byte[] b = bytes(n);
            int len = 0;
            while (len < b.length && b[len] != 0) {
                len++;
            }
            return new String(b, 0, len, GB18030).trim();
        }

        byte[] remainingBytes() {
            return bytes(remaining());
        }

        Cursor subCursor(int n) {
            if (pos + n > end) {
                throw new ParseAbort("TRUNCATED_DATA_UNIT", null, null, "子游标超出数据单元长度");
            }
            Cursor sub = new Cursor(data, pos, pos + n);
            pos += n;
            return sub;
        }
    }
}
