package net.hwyz.iov.cloud.iov.rsms.simulator;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模拟服务端平台查询 API（列表/详情/统计/校验结果/导出/会话/配置）；支持 X-Simulator-Token 鉴权与敏感字段脱敏。
 */
@RestController
@RequestMapping("/api/rsms-sim/v1")
public class SimulatorApiController {

    private final SimulatorStore store;
    private final SimulatorProperties properties;
    private final SimulatorRuntimeConfig runtimeConfig;

    public SimulatorApiController(SimulatorStore store, SimulatorProperties properties,
                                  SimulatorRuntimeConfig runtimeConfig) {
        this.store = store;
        this.properties = properties;
        this.runtimeConfig = runtimeConfig;
    }

    @GetMapping("/frames")
    public Map<String, Object> frames(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "messageType", required = false) String messageType,
            @RequestParam(value = "protocolVersion", required = false) String protocolVersion,
            @RequestParam(value = "validationStatus", required = false) String validationStatus,
            @RequestParam(value = "sourceIp", required = false) String sourceIp,
            @RequestParam(value = "startTime", required = false) String startTime,
            @RequestParam(value = "endTime", required = false) String endTime) {
        SimFrameQuery query = buildQuery(pageNum, pageSize, vin, messageType, protocolVersion,
                validationStatus, sourceIp, startTime, endTime);
        List<SimFrameRecord> records = store.listFrames(query);
        long total = store instanceof InMemorySimulatorStore im ? im.countFrames(query)
                : (store instanceof JdbcSimulatorStore jdbc ? jdbc.countFrames(query) : records.size());
        int pn = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int ps = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        return SimulatorApiResponse.ok(SimulatorPageView.<Map<String, Object>>builder()
                .records(records.stream().map(this::frameSummary).toList())
                .total(total).pageNum(pn).pageSize(ps).build());
    }

    @GetMapping("/frames/{id}")
    public Map<String, Object> detail(@PathVariable("id") Long id) {
        SimFrameRecord frame = store.findFrame(id)
                .orElseThrow(() -> new java.util.NoSuchElementException("报文不存在: " + id));
        Map<String, Object> view = frameSummary(frame);
        view.put("rawHex", frame.getRawHex());
        view.put("rawBase64", frame.getRawBase64());
        view.put("parsedFields", SimulatorJson.mask(SimulatorJson.parse(frame.getParsedFieldsJson())));
        view.put("validationIssues", SimulatorJson.parse(frame.getIssuesJson()));
        view.put("responsePolicy", frame.getResponsePolicy());
        view.put("responseAckCode", frame.getResponseAckCode());
        view.put("responseSent", frame.getResponseSent());
        view.put("error", frame.getError());
        return SimulatorApiResponse.ok(view);
    }

    @GetMapping("/validation")
    public Map<String, Object> validation(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "validationStatus", required = false) String validationStatus,
            @RequestParam(value = "messageType", required = false) String messageType) {
        SimFrameQuery query = new SimFrameQuery();
        query.setVin(vin);
        query.setValidationStatus(validationStatus);
        query.setMessageType(messageType);
        query.setPageNum(1);
        query.setPageSize(200);
        List<Map<String, Object>> result = new ArrayList<>();
        for (SimFrameRecord frame : store.listFrames(query)) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", frame.getId());
            row.put("vin", frame.getVin());
            row.put("protocolVersion", frame.getProtocolVersion());
            row.put("messageType", frame.getMessageType());
            row.put("validationStatus", frame.getValidationStatus());
            row.put("issues", SimulatorJson.parse(frame.getIssuesJson()));
            row.put("receivedAt", frame.getReceivedAt());
            result.add(row);
        }
        return SimulatorApiResponse.ok(result);
    }

    @GetMapping("/stats")
    public Map<String, Object> stats() {
        return SimulatorApiResponse.ok(store.statistics());
    }

    @GetMapping("/export")
    public Map<String, Object> export(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "messageType", required = false) String messageType,
            @RequestParam(value = "validationStatus", required = false) String validationStatus) {
        SimFrameQuery query = new SimFrameQuery();
        query.setVin(vin);
        query.setMessageType(messageType);
        query.setValidationStatus(validationStatus);
        query.setPageNum(1);
        query.setPageSize(200);
        List<Map<String, Object>> result = new ArrayList<>();
        for (SimFrameRecord frame : store.listAllFrames()) {
            if (vin != null && !vin.isBlank() && (frame.getVin() == null || !frame.getVin().contains(vin))) continue;
            if (messageType != null && !messageType.isBlank() && !messageType.equalsIgnoreCase(frame.getMessageType())) continue;
            if (validationStatus != null && !validationStatus.isBlank() && !validationStatus.equalsIgnoreCase(frame.getValidationStatus())) continue;
            Map<String, Object> row = frameSummary(frame);
            row.put("rawHex", frame.getRawHex());
            row.put("rawBase64", frame.getRawBase64());
            row.put("parsedFields", SimulatorJson.mask(SimulatorJson.parse(frame.getParsedFieldsJson())));
            row.put("validationIssues", SimulatorJson.parse(frame.getIssuesJson()));
            result.add(row);
        }
        return SimulatorApiResponse.ok(result);
    }

    @GetMapping("/sessions")
    public Map<String, Object> sessions() {
        return SimulatorApiResponse.ok(store.listSessions().stream().map(this::sessionView).toList());
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        Map<String, Object> map = new LinkedHashMap<>(runtimeConfig.snapshot());
        map.put("host", properties.getHost());
        map.put("port", properties.getPort());
        map.put("protocolVersion", properties.getProtocolVersion());
        map.put("expectedUniqueCodes", properties.getExpectedUniqueCodes());
        map.put("expectedUsername", properties.getExpectedUsername());
        map.put("expectedPasswordConfigured", properties.getExpectedPassword() != null && !properties.getExpectedPassword().isBlank());
        map.put("persistenceEnabled", properties.isPersistenceEnabled());
        map.put("tablePrefix", properties.getTablePrefix());
        map.put("retentionDays", properties.getRetentionDays());
        return SimulatorApiResponse.ok(map);
    }

    @PutMapping("/config")
    public Map<String, Object> updateConfig(@RequestBody Map<String, Object> body) {
        String policy = body.get("policy") == null ? null : String.valueOf(body.get("policy"));
        long delayMs = body.get("delayMs") == null ? runtimeConfig.getDelayMs()
                : Long.parseLong(String.valueOf(body.get("delayMs")));
        Integer rateMax = body.get("rateLimitMaxPerWindow") == null ? null
                : Integer.parseInt(String.valueOf(body.get("rateLimitMaxPerWindow")));
        Long rateWindow = body.get("rateLimitWindowMs") == null ? null
                : Long.parseLong(String.valueOf(body.get("rateLimitWindowMs")));
        String invalidAction = body.get("invalidFrameAction") == null ? null
                : String.valueOf(body.get("invalidFrameAction"));
        runtimeConfig.update(policy == null ? null : SimulatorRuntimeConfig.parsePolicy(policy),
                delayMs, rateMax, rateWindow, invalidAction);
        return config();
    }

    private SimFrameQuery buildQuery(Integer pageNum, Integer pageSize, String vin, String messageType,
                                     String protocolVersion, String validationStatus, String sourceIp,
                                     String startTime, String endTime) {
        SimFrameQuery query = new SimFrameQuery();
        query.setPageNum(pageNum == null || pageNum < 1 ? 1 : pageNum);
        query.setPageSize(pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200));
        query.setVin(vin);
        query.setMessageType(messageType);
        query.setProtocolVersion(protocolVersion);
        query.setValidationStatus(validationStatus);
        query.setSourceIp(sourceIp);
        query.setStartTime(parseInstant(startTime));
        query.setEndTime(parseInstant(endTime));
        return query;
    }

    private Instant parseInstant(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return Instant.parse(value.trim());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("时间格式非法（ISO-8601）: " + value);
        }
    }

    private Map<String, Object> frameSummary(SimFrameRecord f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.getId());
        m.put("sessionId", f.getSessionId());
        m.put("sourceIp", f.getSourceIp());
        m.put("protocolVersion", f.getProtocolVersion());
        m.put("vin", f.getVin());
        m.put("messageType", f.getMessageType());
        m.put("commandFlag", f.getCommandFlag());
        m.put("ackFlag", f.getAckFlag());
        m.put("encryptionMethod", f.getEncryptionMethod());
        m.put("validationStatus", f.getValidationStatus());
        m.put("receivedAt", f.getReceivedAt());
        m.put("responsePolicy", f.getResponsePolicy());
        m.put("responseAckCode", f.getResponseAckCode());
        m.put("responseSent", f.getResponseSent());
        return m;
    }

    private Map<String, Object> sessionView(SimSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sessionId", s.getSessionId());
        m.put("remoteAddress", s.getRemoteAddress());
        m.put("connectedAt", s.getConnectedAt());
        m.put("lastActivityAt", s.getLastActivityAt());
        m.put("uniqueCode", s.getUniqueCode());
        m.put("username", s.getUsername() == null ? null : maskUser(s.getUsername()));
        m.put("protocolVersion", s.getProtocolVersion());
        m.put("loggedIn", s.getLoggedIn());
        m.put("frameCount", s.getFrameCount());
        m.put("logoutAt", s.getLogoutAt());
        m.put("status", s.getStatus());
        return m;
    }

    private String maskUser(String username) {
        if (username.length() <= 2) return "***";
        return username.charAt(0) + "***" + username.charAt(username.length() - 1);
    }

    @ExceptionHandler(java.util.NoSuchElementException.class)
    public ResponseEntity<Map<String, Object>> notFound(java.util.NoSuchElementException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(SimulatorApiResponse.fail("610002", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(SimulatorApiResponse.fail("610001", e.getMessage()));
    }
}
