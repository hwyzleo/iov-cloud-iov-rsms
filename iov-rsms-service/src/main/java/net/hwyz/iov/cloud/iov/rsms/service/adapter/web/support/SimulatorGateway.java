package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSimulatorProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模拟器内网 HTTP 网关：统一附加 X-Simulator-Token、可配置超时、解包 {code,message,data}。
 * 所有网络/解析/服务端异常都转换为内部结果对象（online / notFound / invalid / offline），不向调用方抛 500。
 * 严禁在日志、响应、异常消息中输出 apiToken 或带敏感 query 的 URL。
 */
@Slf4j
@Component
public class SimulatorGateway {

    public static final String TOKEN_HEADER = "X-Simulator-Token";
    public static final String BASE_PATH = "/api/rsms-sim/v1";
    public static final String OFFLINE_MESSAGE = "模拟器未运行或不可达";

    private final RsmsSimulatorProperties properties;
    private final RestTemplate restTemplate;

    @Autowired
    public SimulatorGateway(RsmsSimulatorProperties properties) {
        this(properties, createRestTemplate(properties));
    }

    public SimulatorGateway(RsmsSimulatorProperties properties, RestTemplate restTemplate) {
        this.properties = properties;
        this.restTemplate = restTemplate;
    }

    private static RestTemplate createRestTemplate(RsmsSimulatorProperties properties) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(1, properties.getConnectTimeoutMs()));
        factory.setReadTimeout(Math.max(1, properties.getReadTimeoutMs()));
        return new RestTemplate(factory);
    }

    public Result get(String path) {
        return get(path, Map.of());
    }

    public Result get(String path, Map<String, String> queryParams) {
        return execute(HttpMethod.GET, path, queryParams, null);
    }

    public Result put(String path, Map<String, Object> body) {
        return execute(HttpMethod.PUT, path, Map.of(), body);
    }

    private Result execute(HttpMethod method, String path, Map<String, String> queryParams, Object body) {
        URI uri;
        try {
            uri = buildUri(path, queryParams);
        } catch (RuntimeException e) {
            log.warn("模拟器代理地址非法: method={}, path={}, error={}", method, path, e.getClass().getSimpleName());
            return Result.offline();
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            String token = properties.getApiToken();
            headers.set(TOKEN_HEADER, token == null ? "" : token);
            if (body != null) {
                headers.setContentType(MediaType.APPLICATION_JSON);
            }
            HttpEntity<Object> entity = new HttpEntity<>(body, headers);
            ResponseEntity<String> response = restTemplate.exchange(uri, method, entity, String.class);
            return parseSuccess(path, response.getBody());
        } catch (HttpStatusCodeException e) {
            int status = e.getStatusCode().value();
            if (status == 404) {
                return Result.notFound(extractMessage(e.getResponseBodyAsString(), "模拟器资源不存在"));
            }
            if (status >= 400 && status < 500) {
                return Result.invalid(extractMessage(e.getResponseBodyAsString(), "模拟器请求参数非法"));
            }
            log.warn("模拟器代理离线: method={}, path={}, status={}", method, path, status);
            return Result.offline();
        } catch (RestClientException e) {
            log.warn("模拟器代理离线: method={}, path={}, error={}", method, path, e.getClass().getSimpleName());
            return Result.offline();
        } catch (RuntimeException e) {
            log.warn("模拟器代理异常: method={}, path={}, error={}", method, path, e.getClass().getSimpleName());
            return Result.offline();
        }
    }

    private URI buildUri(String path, Map<String, String> queryParams) {
        String base = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String normalizedPath = path == null ? "" : path.trim();
        if (!normalizedPath.startsWith("/")) {
            normalizedPath = "/" + normalizedPath;
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(base)
                .path(BASE_PATH)
                .path(normalizedPath);
        if (queryParams != null) {
            queryParams.forEach((key, value) -> {
                if (key != null && value != null && !value.isBlank()) {
                    builder.queryParam(key, value);
                }
            });
        }
        return builder.build().encode(StandardCharsets.UTF_8).toUri();
    }

    private Result parseSuccess(String path, String body) {
        if (body == null || body.isBlank()) {
            log.warn("模拟器响应为空视为离线: path={}", path);
            return Result.offline();
        }
        try {
            JsonNode root = JsonUtils.mapper().readTree(body);
            if (root == null || root.isNull() || root.isMissingNode()) {
                log.warn("模拟器响应为空视为离线: path={}", path);
                return Result.offline();
            }
            if (root.isArray()) {
                return Result.online(JsonUtils.mapper().convertValue(root, Object.class));
            }
            if (!root.isObject()) {
                log.warn("模拟器响应格式不可识别视为离线: path={}", path);
                return Result.offline();
            }
            boolean envelope = root.has("data") || (root.has("code") && root.has("message"));
            if (envelope) {
                String code = root.hasNonNull("code") ? root.get("code").asText() : null;
                if (code != null && !isSuccessCode(code)) {
                    String message = root.hasNonNull("message") ? root.get("message").asText() : "模拟器返回业务失败";
                    message = redactToken(message);
                    if ("610002".equals(code) || "404".equals(code)) {
                        return Result.notFound(message);
                    }
                    return Result.invalid(message);
                }
                JsonNode data = root.get("data");
                if (data == null || data.isNull() || data.isMissingNode()) {
                    log.warn("模拟器响应缺少 data 视为离线: path={}", path);
                    return Result.offline();
                }
                return Result.online(JsonUtils.mapper().convertValue(data, Object.class));
            }
            return Result.online(JsonUtils.mapper().convertValue(root, Object.class));
        } catch (Exception e) {
            log.warn("模拟器响应非 JSON/解析失败视为离线: path={}, error={}", path, e.getClass().getSimpleName());
            return Result.offline();
        }
    }

    private boolean isSuccessCode(String code) {
        String normalized = code.trim();
        return "000000".equals(normalized) || "0".equals(normalized)
                || "200".equals(normalized) || "SUCCESS".equalsIgnoreCase(normalized);
    }

    private String extractMessage(String body, String fallback) {
        if (body != null && !body.isBlank()) {
            try {
                JsonNode root = JsonUtils.mapper().readTree(body);
                if (root != null && root.hasNonNull("message")) {
                    String message = root.get("message").asText();
                    if (!message.isBlank()) {
                        return redactToken(message);
                    }
                }
            } catch (Exception ignored) {
                // 非 JSON 错误响应使用兜底消息，不输出原始响应体
            }
        }
        return fallback;
    }

    private String redactToken(String text) {
        if (text == null) {
            return null;
        }
        String token = properties.getApiToken();
        if (token == null || token.isBlank()) {
            return text;
        }
        return text.replace(token, "******");
    }

    /** 模拟器代理统一结果：区分在线成功 / 404 不存在 / 4xx 非法 / 不可达离线。 */
    public static final class Result {

        public enum Status {
            ONLINE, NOT_FOUND, INVALID, OFFLINE
        }

        private final Status status;
        private final Object data;
        private final String message;

        private Result(Status status, Object data, String message) {
            this.status = status;
            this.data = data;
            this.message = message;
        }

        public static Result online(Object data) {
            return new Result(Status.ONLINE, data, null);
        }

        public static Result notFound(String message) {
            return new Result(Status.NOT_FOUND, null, message == null ? "模拟器资源不存在" : message);
        }

        public static Result invalid(String message) {
            return new Result(Status.INVALID, null, message == null ? "模拟器请求参数非法" : message);
        }

        public static Result offline() {
            return new Result(Status.OFFLINE, null, OFFLINE_MESSAGE);
        }

        public Status getStatus() {
            return status;
        }

        public Object getData() {
            return data;
        }

        public String getMessage() {
            return message;
        }

        public boolean isOnline() {
            return status == Status.ONLINE;
        }

        public boolean isNotFound() {
            return status == Status.NOT_FOUND;
        }

        public boolean isInvalid() {
            return status == Status.INVALID;
        }

        public boolean isOffline() {
            return status == Status.OFFLINE;
        }
    }
}
