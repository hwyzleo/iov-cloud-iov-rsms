package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import jakarta.servlet.http.HttpServletResponse;
import net.hwyz.iov.cloud.edd.mpt.api.exception.NotPermissionException;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RsmsExceptionHandlerTest {

    @Test
    void notPermissionReturnsHttp403WithPermissionDeniedCode() {
        RsmsExceptionHandler handler = new RsmsExceptionHandler();
        MockHttpServletResponse response = new MockHttpServletResponse();
        ResponseEntity<ApiResponse<Void>> result = handler.handleNotPermission(
                new NotPermissionException("iov:rsms:simulator:config"), response);
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(result.getBody()).isNotNull();
        assertThat(result.getBody().getCode()).isEqualTo(RsmsErrorCode.PERMISSION_DENIED.getCode());
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }
}
