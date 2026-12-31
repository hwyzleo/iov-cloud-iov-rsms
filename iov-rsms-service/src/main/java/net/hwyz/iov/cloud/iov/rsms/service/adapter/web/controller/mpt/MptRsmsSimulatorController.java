package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.audit.annotation.Log;
import net.hwyz.iov.cloud.framework.audit.enums.BusinessType;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.SimulatorGateway;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SimulatorPayloadSanitizer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 管理后台模拟器代理 API（/api/mpt/rsms/v1/simulator）：
 * 代理调用内网模拟器查询/配置接口，统一 ApiResponse 信封；模拟器不可达/未部署返回 HTTP 200 离线业务态；
 * 配置写操作校验、审计（脱敏前后值）与 @Log；敏感字段服务端脱敏。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/simulator")
public class MptRsmsSimulatorController {

    private static final String OFFLINE_MESSAGE = SimulatorGateway.OFFLINE_MESSAGE;
    private static final Set<String> ALLOWED_POLICIES = Set.of(
            "SUCCESS", "ERROR", "VIN_DUPLICATE", "NO_RESPONSE", "INVALID_ACK",
            "DELAY", "REJECT", "RATE_LIMIT", "DISCONNECT", "IGNORE");
    private static final Set<String> ALLOWED_INVALID_FRAME_ACTIONS = Set.of("IGNORE", "DISCONNECT");
    private static final List<String> EDITABLE_CONFIG_KEYS = List.of(
            "policy", "delayMs", "rateLimitMaxPerWindow", "rateLimitWindowMs", "invalidFrameAction");

    private final SimulatorGateway gateway;
    private final AuditService auditService;

    @RequiresPermissions("iov:rsms:simulator:list")
    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        String checkedAt = Instant.now().toString();
        SimulatorGateway.Result configResult = gateway.get("/config");
        if (!configResult.isOnline()) {
            return ApiResponse.ok(offlineStatus(checkedAt));
        }
        SimulatorGateway.Result statsResult = gateway.get("/stats");
        if (!statsResult.isOnline()) {
            return ApiResponse.ok(offlineStatus(checkedAt));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("online", true);
        data.put("config", SimulatorPayloadSanitizer.sanitizeConfig(asMap(configResult.getData())));
        data.put("stats", SimulatorPayloadSanitizer.sanitize(statsResult.getData()));
        data.put("checkedAt", checkedAt);
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/config")
    public ApiResponse<Map<String, Object>> config() {
        SimulatorGateway.Result result = gateway.get("/config");
        if (result.isOnline()) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("online", true);
            data.put("config", SimulatorPayloadSanitizer.sanitizeConfig(asMap(result.getData())));
            return ApiResponse.ok(data);
        }
        if (result.isOffline()) {
            return ApiResponse.ok(offlineConfigPayload());
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("online", true);
        data.put("message", result.getMessage());
        data.put("config", null);
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:config")
    @PutMapping("/config")
    @Log(title = "模拟器配置", businessType = BusinessType.UPDATE,
            excludeParamNames = {"token", "apiToken", "password", "expectedPassword"})
    public ApiResponse<Map<String, Object>> updateConfig(@RequestBody Map<String, Object> body) {
        Map<String, Object> updates = validateConfigUpdates(body == null ? Map.of() : body);
        SimulatorGateway.Result beforeResult = gateway.get("/config");
        if (beforeResult.isOffline()) {
            return ApiResponse.ok(offlineConfigPayload());
        }
        if (!beforeResult.isOnline()) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, beforeResult.getMessage());
        }
        Map<String, Object> beforeConfig = SimulatorPayloadSanitizer.sanitizeConfig(asMap(beforeResult.getData()));
        SimulatorGateway.Result putResult = gateway.put("/config", updates);
        if (putResult.isOffline()) {
            return ApiResponse.ok(offlineConfigPayload());
        }
        if (!putResult.isOnline()) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, putResult.getMessage());
        }
        Map<String, Object> afterConfig = SimulatorPayloadSanitizer.sanitizeConfig(asMap(putResult.getData()));
        String operator = OperatorResolver.currentOperator();
        auditService.success(operator, "SIMULATOR_CONFIG_UPDATE", "SIMULATOR", "default",
                editableSnapshot(beforeConfig), editableSnapshot(afterConfig));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("online", true);
        data.put("config", afterConfig);
        data.put("updatedBy", operator);
        data.put("updatedAt", Instant.now().toString());
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/stats")
    public ApiResponse<Map<String, Object>> stats() {
        SimulatorGateway.Result result = gateway.get("/stats");
        Map<String, Object> data = new LinkedHashMap<>();
        if (result.isOnline()) {
            data.put("online", true);
            data.put("stats", SimulatorPayloadSanitizer.sanitize(result.getData()));
            data.put("checkedAt", Instant.now().toString());
        } else if (result.isOffline()) {
            data.put("online", false);
            data.put("message", OFFLINE_MESSAGE);
            data.put("stats", null);
        } else {
            data.put("online", true);
            data.put("message", result.getMessage());
            data.put("stats", null);
        }
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/frames")
    public ApiResponse<Map<String, Object>> frames(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "messageType", required = false) String messageType,
            @RequestParam(value = "protocolVersion", required = false) String protocolVersion,
            @RequestParam(value = "validationStatus", required = false) String validationStatus,
            @RequestParam(value = "sourceIp", required = false) String sourceIp,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        int pn = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int ps = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        Map<String, String> query = new LinkedHashMap<>();
        query.put("pageNum", String.valueOf(pn));
        query.put("pageSize", String.valueOf(ps));
        putIfNotBlank(query, "vin", vin);
        putIfNotBlank(query, "messageType", messageType);
        putIfNotBlank(query, "protocolVersion", protocolVersion);
        putIfNotBlank(query, "validationStatus", validationStatus);
        putIfNotBlank(query, "sourceIp", sourceIp);
        putIfNotBlank(query, "startTime", startTime);
        putIfNotBlank(query, "endTime", endTime);
        SimulatorGateway.Result result = gateway.get("/frames", query);
        Map<String, Object> data = new LinkedHashMap<>();
        if (result.isOnline()) {
            Map<String, Object> raw = asMap(result.getData());
            List<Object> records = normalizeRecordIds(sanitizeRecords(raw.get("records")));
            data.put("online", true);
            data.put("records", records);
            data.put("total", asLong(raw.get("total"), records.size()));
            data.put("pageNum", asInt(raw.get("pageNum"), pn));
            data.put("pageSize", asInt(raw.get("pageSize"), ps));
        } else if (result.isOffline()) {
            data.put("online", false);
            data.put("message", OFFLINE_MESSAGE);
            data.put("records", List.of());
            data.put("total", 0L);
            data.put("pageNum", pn);
            data.put("pageSize", ps);
        } else {
            data.put("online", true);
            data.put("message", result.getMessage());
            data.put("records", List.of());
            data.put("total", 0L);
            data.put("pageNum", pn);
            data.put("pageSize", ps);
        }
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/frames/{id}")
    public ApiResponse<Map<String, Object>> frameDetail(@PathVariable("id") Long id) {
        SimulatorGateway.Result result = gateway.get("/frames/" + id);
        Map<String, Object> data = new LinkedHashMap<>();
        if (result.isOnline()) {
            data.put("online", true);
            Map<String, Object> frame = SimulatorPayloadSanitizer.sanitize(asMap(result.getData())) instanceof Map<?, ?> map
                    ? toStringKeyMap(map) : new LinkedHashMap<>();
            data.put("frame", normalizeRecordId(frame));
        } else if (result.isOffline()) {
            data.put("online", false);
            data.put("message", OFFLINE_MESSAGE);
            data.put("frame", null);
        } else {
            data.put("online", true);
            data.put("frame", null);
            data.put("notFound", true);
            data.put("message", result.getMessage());
        }
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/check-results")
    public ApiResponse<Map<String, Object>> checkResults(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "validationStatus", required = false) String validationStatus,
            @RequestParam(value = "messageType", required = false) String messageType) {
        Map<String, String> query = new LinkedHashMap<>();
        putIfNotBlank(query, "vin", vin);
        putIfNotBlank(query, "validationStatus", validationStatus);
        putIfNotBlank(query, "messageType", messageType);
        SimulatorGateway.Result result = gateway.get("/validation", query);
        Map<String, Object> data = new LinkedHashMap<>();
        if (result.isOnline()) {
            data.put("online", true);
            data.put("records", normalizeRecordIds(sanitizeRecords(extractRecords(result.getData()))));
        } else if (result.isOffline()) {
            data.put("online", false);
            data.put("message", OFFLINE_MESSAGE);
            data.put("records", List.of());
        } else {
            data.put("online", true);
            data.put("message", result.getMessage());
            data.put("records", List.of());
        }
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/sessions")
    public ApiResponse<Map<String, Object>> sessions() {
        SimulatorGateway.Result result = gateway.get("/sessions");
        Map<String, Object> data = new LinkedHashMap<>();
        if (result.isOnline()) {
            Object sanitized = SimulatorPayloadSanitizer.sanitizeSessions(extractRecords(result.getData()));
            List<Object> records = sanitized instanceof List<?> list ? new ArrayList<>(list) : new ArrayList<>();
            data.put("online", true);
            data.put("records", normalizeRecordIds(records));
        } else if (result.isOffline()) {
            data.put("online", false);
            data.put("message", OFFLINE_MESSAGE);
            data.put("records", List.of());
        } else {
            data.put("online", true);
            data.put("message", result.getMessage());
            data.put("records", List.of());
        }
        return ApiResponse.ok(data);
    }

    @RequiresPermissions("iov:rsms:simulator:query")
    @GetMapping("/export")
    public ApiResponse<Map<String, Object>> export(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "messageType", required = false) String messageType,
            @RequestParam(value = "validationStatus", required = false) String validationStatus,
            @RequestParam(value = "protocolVersion", required = false) String protocolVersion,
            @RequestParam(value = "sourceIp", required = false) String sourceIp,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        Instant start = parseIsoTime(startTime, "startTime");
        Instant end = parseIsoTime(endTime, "endTime");
        Map<String, String> query = new LinkedHashMap<>();
        putIfNotBlank(query, "vin", vin);
        putIfNotBlank(query, "messageType", messageType);
        putIfNotBlank(query, "validationStatus", validationStatus);
        SimulatorGateway.Result result = gateway.get("/export", query);
        Map<String, Object> data = new LinkedHashMap<>();
        if (result.isOnline()) {
            List<Object> records = normalizeRecordIds(sanitizeRecords(extractRecords(result.getData())));
            List<Object> filtered = new ArrayList<>();
            for (Object item : records) {
                if (!(item instanceof Map<?, ?> map)) {
                    continue;
                }
                Map<String, Object> record = toStringKeyMap(map);
                if (matchesExportFilters(record, protocolVersion, sourceIp, start, end)) {
                    filtered.add(record);
                }
            }
            data.put("online", true);
            data.put("records", filtered);
        } else if (result.isOffline()) {
            data.put("online", false);
            data.put("message", OFFLINE_MESSAGE);
            data.put("records", List.of());
        } else {
            data.put("online", true);
            data.put("message", result.getMessage());
            data.put("records", List.of());
        }
        return ApiResponse.ok(data);
    }

    private Map<String, Object> offlineStatus(String checkedAt) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("online", false);
        data.put("message", OFFLINE_MESSAGE);
        data.put("config", null);
        data.put("stats", null);
        data.put("checkedAt", checkedAt);
        return data;
    }

    private Map<String, Object> offlineConfigPayload() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("online", false);
        data.put("message", OFFLINE_MESSAGE);
        data.put("config", null);
        return data;
    }

    private Map<String, Object> validateConfigUpdates(Map<String, Object> body) {
        Map<String, Object> updates = new LinkedHashMap<>();
        if (body.containsKey("policy") && body.get("policy") != null) {
            String policy = String.valueOf(body.get("policy")).trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_POLICIES.contains(policy)) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "policy 非法: " + body.get("policy"));
            }
            updates.put("policy", policy);
        }
        if (body.containsKey("delayMs") && body.get("delayMs") != null) {
            long delayMs = parseLongValue(body.get("delayMs"), "delayMs");
            if (delayMs < 0) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "delayMs 必须 >= 0");
            }
            updates.put("delayMs", delayMs);
        }
        if (body.containsKey("rateLimitMaxPerWindow") && body.get("rateLimitMaxPerWindow") != null) {
            long max = parseLongValue(body.get("rateLimitMaxPerWindow"), "rateLimitMaxPerWindow");
            if (max < 0) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "rateLimitMaxPerWindow 必须 >= 0");
            }
            updates.put("rateLimitMaxPerWindow", max);
        }
        if (body.containsKey("rateLimitWindowMs") && body.get("rateLimitWindowMs") != null) {
            long window = parseLongValue(body.get("rateLimitWindowMs"), "rateLimitWindowMs");
            if (window < 1) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "rateLimitWindowMs 必须 >= 1");
            }
            updates.put("rateLimitWindowMs", window);
        }
        if (body.containsKey("invalidFrameAction") && body.get("invalidFrameAction") != null) {
            String action = String.valueOf(body.get("invalidFrameAction")).trim().toUpperCase(Locale.ROOT);
            if (!ALLOWED_INVALID_FRAME_ACTIONS.contains(action)) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT,
                        "invalidFrameAction 非法: " + body.get("invalidFrameAction"));
            }
            updates.put("invalidFrameAction", action);
        }
        return updates;
    }

    private long parseLongValue(Object value, String field) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, field + " 必须为整数");
        }
    }

    private Map<String, Object> editableSnapshot(Map<String, Object> sanitizedConfig) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        for (String key : EDITABLE_CONFIG_KEYS) {
            snapshot.put(key, sanitizedConfig.get(key));
        }
        return snapshot;
    }

    private Instant parseIsoTime(String value, String field) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return Instant.parse(trimmed);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(trimmed).toInstant();
            } catch (DateTimeParseException e) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT,
                        field + " 时间格式非法（ISO-8601）");
            }
        }
    }

    private boolean matchesExportFilters(Map<String, Object> record, String protocolVersion,
                                         String sourceIp, Instant start, Instant end) {
        if (protocolVersion != null && !protocolVersion.isBlank()) {
            Object value = record.get("protocolVersion");
            if (value == null || !protocolVersion.trim().equalsIgnoreCase(String.valueOf(value).trim())) {
                return false;
            }
        }
        if (sourceIp != null && !sourceIp.isBlank()) {
            Object value = record.get("sourceIp");
            if (value == null || !sourceIp.trim().equals(String.valueOf(value).trim())) {
                return false;
            }
        }
        if (start != null || end != null) {
            Instant receivedAt = parseRecordInstant(record.get("receivedAt"));
            if (receivedAt == null) {
                return false;
            }
            if (start != null && receivedAt.isBefore(start)) {
                return false;
            }
            if (end != null && receivedAt.isAfter(end)) {
                return false;
            }
        }
        return true;
    }

    private Instant parseRecordInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof Number number) {
            return Instant.ofEpochMilli(number.longValue());
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return Instant.parse(text);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(text).toInstant();
            } catch (DateTimeParseException e) {
                return null;
            }
        }
    }

    private List<Object> extractRecords(Object data) {
        if (data instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        if (data instanceof Map<?, ?> map) {
            Object records = map.get("records");
            if (records instanceof List<?> list) {
                return new ArrayList<>(list);
            }
        }
        return new ArrayList<>();
    }

    private List<Object> sanitizeRecords(Object records) {
        Object sanitized = SimulatorPayloadSanitizer.sanitize(records);
        return sanitized instanceof List<?> list ? new ArrayList<>(list) : new ArrayList<>();
    }

    private List<Object> normalizeRecordIds(List<Object> records) {
        List<Object> out = new ArrayList<>(records.size());
        for (Object item : records) {
            if (item instanceof Map<?, ?> map) {
                out.add(normalizeRecordId(toStringKeyMap(map)));
            } else {
                out.add(item);
            }
        }
        return out;
    }

    private Map<String, Object> normalizeRecordId(Map<String, Object> record) {
        Object id = record.get("id");
        if (id instanceof Number) {
            record.put("id", String.valueOf(id));
        }
        return record;
    }

    private Map<String, Object> asMap(Object data) {
        if (data instanceof Map<?, ?> map) {
            return toStringKeyMap(map);
        }
        return new LinkedHashMap<>();
    }

    private Map<String, Object> toStringKeyMap(Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private void putIfNotBlank(Map<String, String> query, String key, String value) {
        if (value != null && !value.isBlank()) {
            query.put(key, value);
        }
    }

    private long asLong(Object value, long fallback) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private int asInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }
}
