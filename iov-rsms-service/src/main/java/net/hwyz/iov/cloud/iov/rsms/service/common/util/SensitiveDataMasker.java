package net.hwyz.iov.cloud.iov.rsms.service.common.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 敏感字段脱敏：凭据/口令/密钥/令牌/密码等字段在审计、日志、响应中不得回显明文。
 */
public final class SensitiveDataMasker {

    private static final String MASK = "******";

    private SensitiveDataMasker() {
    }

    public static boolean isSensitiveKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.equals("credentialconfigured") || lower.equals("credentialmasked")
                || lower.equals("credentialrefmasked") || lower.equals("credentialrequired")) {
            return false;
        }
        return lower.contains("password") || lower.contains("passwd") || lower.contains("secret")
                || lower.contains("token") || lower.contains("privatekey") || lower.contains("encryptkey")
                || lower.contains("credentialvalue") || lower.equals("credential") || lower.equals("credentialref")
                || lower.contains("ciphertext") || lower.equals("iv") || lower.contains("keymaterial");
    }

    public static Object maskValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> {
                String key = String.valueOf(k);
                out.put(key, isSensitiveKey(key) ? MASK : maskValue(v));
            });
            return out;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>();
            list.forEach(v -> out.add(maskValue(v)));
            return out;
        }
        return value;
    }

    public static Map<String, Object> maskMap(Map<String, Object> map) {
        if (map == null) {
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(k, isSensitiveKey(k) ? MASK : maskValue(v)));
        return out;
    }

    public static String maskText(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        if (text.length() <= 4) {
            return MASK;
        }
        return MASK + text.substring(text.length() - 4);
    }

    public static String toMaskedJson(Object value) {
        if (value == null) {
            return null;
        }
        Object masked = maskValue(JsonUtils.mapper().convertValue(value, Object.class));
        return JsonUtils.toJson(masked);
    }
}
