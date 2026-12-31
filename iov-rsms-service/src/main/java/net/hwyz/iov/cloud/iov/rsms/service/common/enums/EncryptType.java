package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

/** 数据单元加密方式（GB/T 32960.3 表2/表29/表31）：0x01 不加密/0x02 RSA/0x03 AES/0x04 SM2/0x05 SM4。 */
public enum EncryptType {
    NONE(1, 0x01, "不加密"),
    RSA(2, 0x02, "RSA"),
    AES(3, 0x03, "AES"),
    SM2(4, 0x04, "SM2"),
    SM4(5, 0x05, "SM4");

    private final int code;
    private final int wireCode;
    private final String description;

    EncryptType(int code, int wireCode, String description) {
        this.code = code;
        this.wireCode = wireCode;
        this.description = description;
    }

    public int getCode() { return code; }
    public int getWireCode() { return wireCode; }
    public String getDescription() { return description; }

    public static EncryptType fromCode(Integer code) {
        if (code == null) return null;
        for (EncryptType t : values()) {
            if (t.code == code) return t;
        }
        return null;
    }

    public static String nameOf(Integer code) {
        EncryptType t = fromCode(code);
        return t == null ? null : t.description;
    }
}
