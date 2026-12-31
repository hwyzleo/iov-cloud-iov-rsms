package net.hwyz.iov.cloud.iov.rsms.service.common.exception;

import net.hwyz.iov.cloud.framework.common.exception.BusinessException;
import net.hwyz.iov.cloud.framework.common.exception.ErrorCode;

/**
 * IOV-RSMS 业务异常（携带 610xxx 错误码）。
 */
public class RsmsException extends BusinessException {

    public RsmsException(ErrorCode errorCode) {
        super(errorCode);
    }

    public RsmsException(ErrorCode errorCode, String detail) {
        super(errorCode, detail);
    }

    public RsmsException(ErrorCode errorCode, Throwable cause) {
        super(errorCode, cause);
    }
}
