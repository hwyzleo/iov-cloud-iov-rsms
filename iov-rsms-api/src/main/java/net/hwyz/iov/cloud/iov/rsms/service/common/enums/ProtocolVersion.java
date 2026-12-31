package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

import java.util.Optional;

/**
 * GB/T 32960 协议版本。
 *
 * @author hwyz_leo
 */
public enum ProtocolVersion {
    V2025("2025", "$$"),
    V2016("2016", "##");

    private final String code;
    private final String startSymbol;

    ProtocolVersion(String code, String startSymbol) {
        this.code = code;
        this.startSymbol = startSymbol;
    }

    public String getCode() {
        return code;
    }

    public String getStartSymbol() {
        return startSymbol;
    }

    public static Optional<ProtocolVersion> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        String normalized = code.trim();
        if (normalized.endsWith(".0") || normalized.endsWith(".2") || normalized.endsWith(".3")
                || normalized.endsWith(".4")) {
            normalized = normalized.substring(0, 4);
        }
        for (ProtocolVersion value : values()) {
            if (value.code.equals(normalized) || value.name().equalsIgnoreCase(normalized)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    public static Optional<ProtocolVersion> fromStart(byte[] raw) {
        if (raw == null || raw.length < 2) {
            return Optional.empty();
        }
        for (ProtocolVersion value : values()) {
            if (raw[0] == value.startSymbol.charAt(0) && raw[1] == value.startSymbol.charAt(1)) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }
}
