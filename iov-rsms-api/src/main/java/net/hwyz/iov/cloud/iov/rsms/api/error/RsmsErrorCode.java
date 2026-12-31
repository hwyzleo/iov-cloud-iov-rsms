package net.hwyz.iov.cloud.iov.rsms.api.error;

import lombok.AllArgsConstructor;
import lombok.Getter;
import net.hwyz.iov.cloud.framework.common.exception.ErrorCode;

/**
 * IOV-RSMS 错误码（共享契约 VFR-12-004 §3：610xxx）。
 *
 * @author hwyz_leo
 */
@Getter
@AllArgsConstructor
public enum RsmsErrorCode implements ErrorCode {

    INVALID_ARGUMENT("610001", "参数校验失败"),
    NOT_FOUND("610002", "资源不存在"),
    CONFLICT("610003", "资源冲突"),
    DEPENDENCY_UNAVAILABLE("610004", "依赖服务暂不可用"),
    CREDENTIAL_INVALID("610005", "凭据无效"),
    PERMISSION_DENIED("610006", "无权限执行该操作"),
    VERSION_UNSUPPORTED("610007", "协议版本不支持"),
    DUPLICATE("610008", "重复数据"),
    RESEND_NOT_ALLOWED("610009", "当前数据不允许补报"),
    INTERNAL_ERROR("610010", "系统内部错误");

    private final String code;
    private final String message;
}
