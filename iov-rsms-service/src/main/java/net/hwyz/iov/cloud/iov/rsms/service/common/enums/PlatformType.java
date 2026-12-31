package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

/** 服务端平台类型（tb_server_platform.type）：1 国标/2 地标/3 企标。 */
public enum PlatformType {
    NATIONAL(1, "国标"),
    LOCAL(2, "地标"),
    ENTERPRISE(3, "企标");

    private final int code;
    private final String label;

    PlatformType(int code, String label) {
        this.code = code;
        this.label = label;
    }

    public int getCode() { return code; }
    public String getLabel() { return label; }

    public static Integer codeOf(String value) {
        if (value == null) return null;
        String v = value.trim();
        for (PlatformType t : values()) {
            if (t.name().equalsIgnoreCase(v) || String.valueOf(t.code).equals(v)) return t.code;
        }
        return null;
    }

    public static String nameOf(Integer code) {
        if (code == null) return null;
        for (PlatformType t : values()) {
            if (t.code == code) return t.name();
        }
        return null;
    }

    public static String labelOf(Integer code) {
        if (code == null) return null;
        for (PlatformType t : values()) {
            if (t.code == code) return t.label;
        }
        return null;
    }
}
