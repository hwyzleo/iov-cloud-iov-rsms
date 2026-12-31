package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import net.hwyz.iov.cloud.iov.rsms.service.common.enums.FieldQuality;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * 字段采集器：同时记录 raw 原始值、derived 业务衍生值、质量标识（VALID/ABNORMAL/INVALID/OUT_OF_RANGE）。
 * 多字节/单字节协议特殊值（0xFE/0xFF..）不参与数值换算，derived 置空。
 */
public class FieldCollector {

    private final Map<String, Object> rawFields = new LinkedHashMap<>();
    private final Map<String, Object> derivedFields = new LinkedHashMap<>();
    private final Map<String, FieldValue> fieldValues = new LinkedHashMap<>();

    public Map<String, Object> rawFields() {
        return rawFields;
    }

    public Map<String, Object> derivedFields() {
        return derivedFields;
    }

    public Map<String, FieldValue> fieldValues() {
        return fieldValues;
    }

    public void addRaw(String key, Object raw, String rawHex, Object derived, String unit, FieldQuality quality) {
        rawFields.put(key, raw);
        derivedFields.put(key, derived);
        fieldValues.put(key, new FieldValue(raw, rawHex, derived, unit, quality.name()));
    }

    public void addString(String key, String value) {
        addRaw(key, value, null, value, null, FieldQuality.VALID);
    }

    public void addMaskedString(String key, int length, String mask) {
        addRaw(key, mask, null, mask, "length=" + length, FieldQuality.VALID);
    }

    public void addHexBytes(String key, int length, byte[] bytes) {
        String hex = net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils.toHex(bytes);
        addRaw(key, hex, hex, hex, "bytes", FieldQuality.VALID);
    }

    public void addByteEnum(String key, int raw, Map<Integer, String> enumMap) {
        FieldQuality quality = qualityOfByte(raw);
        String derived = null;
        if (quality == FieldQuality.VALID) {
            derived = enumMap.get(raw);
            if (derived == null) {
                derived = "UNKNOWN(0x" + Integer.toHexString(raw) + ")";
                quality = FieldQuality.OUT_OF_RANGE;
                derived = null;
            }
        }
        addRaw(key, raw, String.format("%02x", raw), derived, null, quality);
    }

    public void addByteNumber(String key, int raw, double min, double max, double scale, double offset, String unit) {
        FieldQuality quality = qualityOfByte(raw);
        Double derived = null;
        if (quality == FieldQuality.VALID) {
            if (raw < min || raw > max) {
                quality = FieldQuality.OUT_OF_RANGE;
            } else {
                derived = derived(raw, scale, offset);
            }
        }
        addRaw(key, raw, String.format("%02x", raw), derived, unit, quality);
    }

    public void addWordNumber(String key, long raw, double min, double max, double scale, double offset, String unit) {
        FieldQuality quality = qualityOfWord(raw);
        Double derived = null;
        if (quality == FieldQuality.VALID) {
            if (raw < min || raw > max) {
                quality = FieldQuality.OUT_OF_RANGE;
            } else {
                derived = derived(raw, scale, offset);
            }
        }
        addRaw(key, raw, String.format("%04x", raw), derived, unit, quality);
    }

    public void addDwordNumber(String key, long raw, double min, double max, double scale, double offset, String unit) {
        FieldQuality quality = qualityOfDword(raw);
        Double derived = null;
        if (quality == FieldQuality.VALID) {
            if (raw < min || raw > max) {
                quality = FieldQuality.OUT_OF_RANGE;
            } else {
                derived = derived(raw, scale, offset);
            }
        }
        addRaw(key, raw, String.format("%08x", raw), derived, unit, quality);
    }

    public void addWordArray(String key, List<Long> rawList, double min, double max, double scale, double offset,
                             String unit) {
        List<Double> derivedList = new ArrayList<>();
        FieldQuality overall = FieldQuality.VALID;
        for (Long raw : rawList) {
            FieldQuality quality = qualityOfWord(raw);
            Double dv = null;
            if (quality == FieldQuality.VALID) {
                if (raw < min || raw > max) {
                    quality = FieldQuality.OUT_OF_RANGE;
                } else {
                    dv = derived(raw, scale, offset);
                }
            }
            derivedList.add(dv);
            overall = worst(overall, quality);
        }
        addRaw(key, rawList, null, derivedList, unit, overall);
    }

    public void addByteArray(String key, List<Integer> rawList, double min, double max, double scale, double offset,
                             String unit) {
        List<Double> derivedList = new ArrayList<>();
        FieldQuality overall = FieldQuality.VALID;
        for (Integer raw : rawList) {
            FieldQuality quality = qualityOfByte(raw);
            Double dv = null;
            if (quality == FieldQuality.VALID) {
                if (raw < min || raw > max) {
                    quality = FieldQuality.OUT_OF_RANGE;
                } else {
                    dv = derived(raw, scale, offset);
                }
            }
            derivedList.add(dv);
            overall = worst(overall, quality);
        }
        addRaw(key, rawList, null, derivedList, unit, overall);
    }

    public void mergeInto(InfoItem item) {
        item.getRawFields().putAll(rawFields);
        item.getDerivedFields().putAll(derivedFields);
        item.getFieldValues().putAll(fieldValues);
    }

    public void mergeInto(GbPacket packet) {
        packet.getCommandFields().putAll(rawFields);
        packet.getRawFields().putAll(rawFields);
        packet.getDerivedFields().putAll(derivedFields);
        packet.getFieldValues().putAll(fieldValues);
    }

    public static FieldQuality qualityOfByte(int raw) {
        if (raw == 0xFF) {
            return FieldQuality.INVALID;
        }
        if (raw == 0xFE) {
            return FieldQuality.ABNORMAL;
        }
        return FieldQuality.VALID;
    }

    public static FieldQuality qualityOfWord(long raw) {
        if (raw == 0xFFFFL) {
            return FieldQuality.INVALID;
        }
        if (raw == 0xFFFEL) {
            return FieldQuality.ABNORMAL;
        }
        return FieldQuality.VALID;
    }

    public static FieldQuality qualityOfDword(long raw) {
        if (raw == 0xFFFFFFFFL) {
            return FieldQuality.INVALID;
        }
        if (raw == 0xFFFFFFFEL) {
            return FieldQuality.ABNORMAL;
        }
        return FieldQuality.VALID;
    }

    public static FieldQuality worst(FieldQuality a, FieldQuality b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        int ra = rank(a);
        int rb = rank(b);
        return ra >= rb ? a : b;
    }

    private static int rank(FieldQuality q) {
        switch (q) {
            case INVALID:
                return 4;
            case ABNORMAL:
                return 3;
            case OUT_OF_RANGE:
                return 2;
            default:
                return 1;
        }
    }

    private static double derived(long raw, double scale, double offset) {
        BigDecimal value = BigDecimal.valueOf(raw).multiply(BigDecimal.valueOf(scale))
                .add(BigDecimal.valueOf(offset));
        return value.setScale(6, RoundingMode.HALF_UP).doubleValue();
    }

    public static void addEnumDerived(FieldCollector c, String key, Object raw, String rawHex,
                                      Function<Object, String> fn) {
        c.addRaw(key, raw, rawHex, fn.apply(raw), null, FieldQuality.VALID);
    }
}
