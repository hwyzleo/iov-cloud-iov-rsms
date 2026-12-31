package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support;

import net.hwyz.iov.cloud.framework.security.util.SecurityUtils;

/**
 * 当前操作者解析：取自 SecurityContext（不信任请求体自报）；安全上下文缺失时回退 system。
 */
public final class OperatorResolver {

    private OperatorResolver() {
    }

    public static String currentOperator() {
        try {
            String username = SecurityUtils.getUsername();
            if (username != null && !username.isBlank()) {
                return username;
            }
            Long userId = SecurityUtils.getUserId();
            if (userId != null) {
                return String.valueOf(userId);
            }
        } catch (RuntimeException ignored) {
            // 无安全上下文（内部/定时任务）回退 system
        }
        return "system";
    }
}
