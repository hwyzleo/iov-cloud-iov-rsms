package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler;

import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.edd.mpt.api.exception.NotPermissionException;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * IOV-RSMS 统一异常处理：610xxx 错误码 + ApiResponse 信封（沿用云服务 HTTP 状态约定）。
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class RsmsExceptionHandler {

    @ExceptionHandler(RsmsException.class)
    public ResponseEntity<ApiResponse<Void>> handleRsmsException(RsmsException exception, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        RsmsErrorCode errorCode = exception.getErrorCode() instanceof RsmsErrorCode rsms
                ? rsms : RsmsErrorCode.INTERNAL_ERROR;
        String detail = exception.getMessage() == null || exception.getMessage().isBlank()
                ? errorCode.getMessage() : exception.getMessage();
        log.warn("RSMS 业务异常: code={}, message={}", errorCode.getCode(), detail);
        return ResponseEntity.status(statusOf(errorCode)).body(ApiResponse.fail(errorCode, detail));
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    public ResponseEntity<ApiResponse<Void>> handleValidation(BindException exception, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        String detail = exception.getBindingResult().getFieldErrors().stream().findFirst()
                .map(e -> e.getField() + ": " + e.getDefaultMessage()).orElse("请求参数校验失败");
        return badRequest(detail);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiResponse<Void>> handleMissingParameter(MissingServletRequestParameterException exception,
                                                                   HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return badRequest("缺少必填参数: " + exception.getParameterName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiResponse<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
                                                               HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        return badRequest("参数类型不合法: " + exception.getName());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> handleUnreadable(HttpMessageNotReadableException exception,
                                                             HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        log.warn("RSMS 请求体解析失败: {}", exception.getMessage());
        return badRequest("请求体格式不合法");
    }

    @ExceptionHandler(NotPermissionException.class)
    public ResponseEntity<ApiResponse<Void>> handleNotPermission(NotPermissionException exception,
                                                                 HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        log.warn("RSMS 权限校验失败: permission={}", exception.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiResponse.fail(RsmsErrorCode.PERMISSION_DENIED, "没有访问权限，请联系管理员授权"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleGeneric(Exception exception, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        log.error("RSMS 未处理异常", exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.fail(RsmsErrorCode.INTERNAL_ERROR));
    }

    private ResponseEntity<ApiResponse<Void>> badRequest(String detail) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ApiResponse.fail(RsmsErrorCode.INVALID_ARGUMENT, detail));
    }

    private HttpStatus statusOf(RsmsErrorCode errorCode) {
        return switch (errorCode) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT, DUPLICATE -> HttpStatus.CONFLICT;
            case DEPENDENCY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case PERMISSION_DENIED -> HttpStatus.FORBIDDEN;
            case INTERNAL_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
            default -> HttpStatus.BAD_REQUEST;
        };
    }
}
