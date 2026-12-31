package net.hwyz.iov.cloud.iov.rsms.service.adapter.platform;

import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;

import java.util.Map;

public final class PlatformMappingJson {

    private PlatformMappingJson() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parse(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        Object obj = JsonUtils.parseObject(json);
        if (obj instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    public static String str(Map<String, Object> map, String key, String defaultValue) {
        Object v = map.get(key);
        return v == null ? defaultValue : String.valueOf(v);
    }

    public static Boolean bool(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (v == null) return null;
        if (v instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(v));
    }

    public static Integer integer(Map<String, Object> map, String key, Integer defaultValue) {
        Object v = map.get(key);
        if (v == null) return defaultValue;
        try {
            return Integer.parseInt(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
