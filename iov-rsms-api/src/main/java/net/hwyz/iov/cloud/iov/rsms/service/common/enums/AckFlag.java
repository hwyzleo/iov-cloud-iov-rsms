package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

/**
 * 应答标志（表4）。
 *
 * @author hwyz_leo
 */
public enum AckFlag {
    SUCCESS(0x01, "成功"),
    OTHER_ERROR(0x02, "其他错误"),
    VIN_DUPLICATE(0x03, "VIN重复"),
    VIN_NOT_FOUND(0x04, "VIN不存在"),
    SIGNATURE_ERROR(0x05, "验签错误"),
    STRUCTURE_ERROR(0x06, "数据结构错误"),
    DECRYPT_ERROR(0x07, "解密错误"),
    COMMAND(0xFE, "命令"),
    UNKNOWN(-1, "未知");

    private final int code;
    private final String description;

    AckFlag(int code, String description) {
        this.code = code;
        this.description = description;
    }

    public int getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public static AckFlag fromCode(int code) {
        for (AckFlag value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return UNKNOWN;
    }

    public static boolean isValid(ProtocolVersion version, int code) {
        if (version == ProtocolVersion.V2016) {
            return code == 0x01 || code == 0x02 || code == 0x03 || code == 0xFE;
        }
        return code == 0x01 || code == 0x02 || code == 0x03 || code == 0x04 || code == 0x05
                || code == 0x06 || code == 0x07 || code == 0xFE;
    }

    public static boolean isValidSuccessAck(ProtocolVersion version, int code) {
        return code == 0x01 && isValid(version, code);
    }
}
