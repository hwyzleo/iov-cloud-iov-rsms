package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import org.springframework.util.StringUtils;

import java.time.Instant;

public final class RequestParseSupport {

    private RequestParseSupport() {
    }

    public static Instant parseInstant(String value, String name) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        try {
            if (trimmed.matches("^-?\\d+$")) {
                return Instant.ofEpochMilli(Long.parseLong(trimmed));
            }
            return Instant.parse(trimmed);
        } catch (RuntimeException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, name + " 时间格式非法（需 ISO-8601 或毫秒时间戳）");
        }
    }
}
