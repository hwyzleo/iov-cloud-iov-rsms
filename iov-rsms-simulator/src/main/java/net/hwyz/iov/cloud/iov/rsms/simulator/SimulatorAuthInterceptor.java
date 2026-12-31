package net.hwyz.iov.cloud.iov.rsms.simulator;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

/** 模拟平台管理 API 可选令牌鉴权（rsms.simulator.api-token 非空时要求 X-Simulator-Token）。 */
@Component
public class SimulatorAuthInterceptor implements HandlerInterceptor {
    private final SimulatorProperties properties;

    public SimulatorAuthInterceptor(SimulatorProperties properties) {
        this.properties = properties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String token = properties.getApiToken();
        if (token == null || token.isBlank()) return true;
        String provided = request.getHeader("X-Simulator-Token");
        if (token.equals(provided)) return true;
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getOutputStream().write("{\"code\":\"610006\",\"message\":\"模拟平台 API 令牌无效\"}"
                .getBytes(StandardCharsets.UTF_8));
        return false;
    }
}
