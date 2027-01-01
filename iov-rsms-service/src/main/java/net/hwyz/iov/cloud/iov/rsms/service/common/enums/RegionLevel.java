package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

import java.util.Locale;

/**
 * 行政区划层级（省/市/县）。
 *
 * @author hwyz_leo
 */
public enum RegionLevel {
    PROVINCE,
    CITY,
    COUNTY;

    /**
     * 解析层级参数（trim + 忽略大小写），非法值返回 null。
     *
     * @param value 原始层级文本
     * @return 层级枚举，无法识别时返回 null
     */
    public static RegionLevel parse(String value) {
        if (value == null) {
            return null;
        }
        String text = value.trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return RegionLevel.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
