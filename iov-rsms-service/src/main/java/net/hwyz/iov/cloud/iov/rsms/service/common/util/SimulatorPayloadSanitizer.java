package net.hwyz.iov.cloud.iov.rsms.service.common.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 模拟器代理响应脱敏：
 * 1) 配置仅输出白名单字段，expectedUniqueCodes/expectedUsername 脱敏，密码/令牌只保留 configured 布尔；
 * 2) 代理数据递归删除 apiToken/api_token/password 等敏感字段，兜底脱敏 expectedUniqueCodes/expectedUsername；
 * 3) 会话列表兜底脱敏 username。
 */
public final class SimulatorPayloadSanitizer {

    private SimulatorPayloadSanitizer() {
    }

    public static Map<String, Object> sanitizeConfig(Map<String, Object> raw) {
        Map<String, Object> source = raw == null ? Map.of() : raw;
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("policy", source.get("policy"));
        out.put("delayMs", source.get("delayMs"));
        out.put("rateLimitMaxPerWindow", source.get("rateLimitMaxPerWindow"));
        out.put("rateLimitWindowMs", source.get("rateLimitWindowMs"));
        out.put("invalidFrameAction", source.get("invalidFrameAction"));
        out.put("host", source.get("host"));
        out.put("port", source.get("port"));
        out.put("protocolVersion", source.get("protocolVersion"));
        out.put("expectedUniqueCodes", SensitiveDataMasker.maskUniqueCodes(source.get("expectedUniqueCodes")));
        out.put("expectedUsername", SensitiveDataMasker.maskIdentifier(
                source.get("expectedUsername") == null ? null : String.valueOf(source.get("expectedUsername"))));
        out.put("expectedPasswordConfigured", passwordConfigured(source));
        out.put("persistenceEnabled", source.get("persistenceEnabled"));
        out.put("tablePrefix", source.get("tablePrefix"));
        out.put("retentionDays", source.get("retentionDays"));
        return out;
    }

    /** 递归清理敏感字段并脱敏配置敏感项（不额外脱敏会话 username）。 */
    public static Object sanitize(Object value) {
        return sanitize(value, false);
    }

    /** 会话列表脱敏：在通用清理基础上兜底脱敏 username。 */
    public static Object sanitizeSessions(Object value) {
        return sanitize(value, true);
    }

    private static Object sanitize(Object value, boolean maskUsername) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                if (isRemovedSecretKey(key)) {
                    continue;
                }
                Object v = entry.getValue();
                if (key.equalsIgnoreCase("expectedUniqueCodes")) {
                    out.put(key, SensitiveDataMasker.maskUniqueCodes(v));
                } else if (key.equalsIgnoreCase("expectedUsername")) {
                    out.put(key, SensitiveDataMasker.maskIdentifier(v == null ? null : String.valueOf(v)));
                } else if (maskUsername && key.equalsIgnoreCase("username")) {
                    out.put(key, SensitiveDataMasker.maskSessionUsername(v == null ? null : String.valueOf(v)));
                } else {
                    out.put(key, sanitize(v, maskUsername));
                }
            }
            return out;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>();
            for (Object item : list) {
                out.add(sanitize(item, maskUsername));
            }
            return out;
        }
        return value;
    }

    private static boolean isRemovedSecretKey(String key) {
        if (key == null) {
            return false;
        }
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith("configured")) {
            return false;
        }
        return lower.contains("token") || lower.contains("password") || lower.contains("passwd")
                || lower.contains("secret");
    }

    private static Boolean passwordConfigured(Map<String, Object> source) {
        Object configured = source.get("expectedPasswordConfigured");
        if (configured instanceof Boolean b) {
            return b;
        }
        if (configured != null) {
            return Boolean.parseBoolean(String.valueOf(configured));
        }
        Object password = source.get("expectedPassword");
        return password != null && !String.valueOf(password).isBlank();
    }
}
