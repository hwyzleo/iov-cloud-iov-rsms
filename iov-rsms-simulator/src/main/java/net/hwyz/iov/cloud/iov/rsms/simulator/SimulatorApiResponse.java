package net.hwyz.iov.cloud.iov.rsms.simulator;

import java.util.LinkedHashMap;
import java.util.Map;

/** 模拟器独立 API 响应信封（不依赖主服务/框架，避免引入 Nacos/生产依赖）。 */
public final class SimulatorApiResponse {
    private SimulatorApiResponse() {
    }

    public static Map<String, Object> ok(Object data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", "000000");
        m.put("message", "成功");
        m.put("data", data);
        m.put("timestamp", System.currentTimeMillis());
        return m;
    }

    public static Map<String, Object> fail(String code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("message", message);
        m.put("data", null);
        m.put("timestamp", System.currentTimeMillis());
        return m;
    }
}
