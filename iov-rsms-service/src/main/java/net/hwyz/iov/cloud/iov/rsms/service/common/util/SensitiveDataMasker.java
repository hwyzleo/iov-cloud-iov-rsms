package net.hwyz.iov.cloud.iov.rsms.service.common.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 敏感字段脱敏：凭据/口令/密钥/令牌/密码等字段在审计、日志、响应中不得回显明文。
 */
public final class SensitiveDataMasker {

    private static final String MASK = "******";

    private static final Pattern SENSITIVE_ASSIGNMENT = Pattern.compile(
            "(?i)(password|passwd|pwd|secret|token|credentialvalue|credential|encryptkey|privatekey|apikey|api[_-]?token|authorization)\\s*([:=])\\s*(\"[^\"]*\"|'[^']*'|[^\\s,;]+)");
    private static final Pattern BEARER_TOKEN = Pattern.compile("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/=-]+");
    private static final Pattern URL_CREDENTIALS = Pattern.compile("://[^/\\s:@]+:[^/\\s@]+@");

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

    /** 文本脱敏：保留可读错误信息，仅掩掉 password/token/secret/key 等敏感赋值与 Bearer 凭据。 */
    public static String sanitizeText(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String out = SENSITIVE_ASSIGNMENT.matcher(text).replaceAll("$1$2" + MASK);
        out = BEARER_TOKEN.matcher(out).replaceAll("$1 " + MASK);
        out = URL_CREDENTIALS.matcher(out).replaceAll("://" + MASK + "@");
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

    /**
     * 标识类字段脱敏（用户名/唯一识别码等）：空值返回“未配置”，长度<=2 返回 ***，否则保留首尾字符。
     * 已脱敏值（含 ***）原样返回，保证代理兜底脱敏幂等。
     */
    public static String maskIdentifier(String value) {
        if (value == null) {
            return "未配置";
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return "未配置";
        }
        if (trimmed.equals("***") || trimmed.contains("***")) {
            return trimmed;
        }
        if (trimmed.length() <= 2) {
            return "***";
        }
        return trimmed.charAt(0) + "***" + trimmed.charAt(trimmed.length() - 1);
    }

    /** 会话用户名兜底脱敏：null 保持 null，其余复用标识脱敏规则。 */
    public static String maskSessionUsername(String value) {
        return value == null ? null : maskIdentifier(value);
    }

    /** 逗号分隔的期望唯一识别码逐项脱敏；未配置返回“未配置”。 */
    public static String maskUniqueCodes(Object value) {
        if (value == null) {
            return "未配置";
        }
        if (value instanceof Collection<?> collection) {
            List<String> masked = new ArrayList<>();
            for (Object item : collection) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    masked.add(maskIdentifier(String.valueOf(item)));
                }
            }
            return masked.isEmpty() ? "未配置" : String.join(",", masked);
        }
        String raw = String.valueOf(value).trim();
        if (raw.isEmpty()) {
            return "未配置";
        }
        List<String> masked = new ArrayList<>();
        for (String item : raw.split(",")) {
            String code = item.trim();
            if (!code.isEmpty()) {
                masked.add(maskIdentifier(code));
            }
        }
        return masked.isEmpty() ? "未配置" : String.join(",", masked);
    }
}
