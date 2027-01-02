package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler;

import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.AlarmDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.ClientPlatformSessionView;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.MessageDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.ResendTaskDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleTargetDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleSessionService;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Web 响应装配（字段名与共享契约 §3 保持一致；敏感凭据/密码/密钥只写不读，仅输出配置/脱敏标记）。
 */
public final class RsmsWebAssembler {

    private static final Comparator<TargetDelivery> DELIVERY_ORDER = Comparator
            .comparing(TargetDelivery::getCreateTime, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(TargetDelivery::getId, Comparator.nullsLast(Comparator.naturalOrder()));

    private RsmsWebAssembler() {
    }

    /**
     * 管理 API 响应中 Long 型 ID 统一字符串化（避免 JS number 精度丢失），统计/数值字段不受影响。
     */
    private static final Set<String> ID_FIELDS = Set.of(
            "id", "serverPlatformId", "clientPlatformId", "clientPlatformIds", "targetId", "targetIds",
            "vehicleId", "messageId", "messageIds", "sourceMessageId", "triggeredByMessageId",
            "lastMessageId", "resendTaskId", "taskId", "deliveryId", "relatedMessageIds",
            "alarmEventId", "reportId", "alarmId", "objectId", "commandId", "windowId");

    public static String id(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    public static String idText(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof String s ? s : String.valueOf(value);
    }

    /** 数组/集合中的 ID 逐项字符串化；null 保持 null。 */
    public static Object idListValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> out = new ArrayList<>(collection.size());
            for (Object item : collection) {
                out.add(item == null ? null : String.valueOf(item));
            }
            return out;
        }
        if (value instanceof Object[] array) {
            List<Object> out = new ArrayList<>(array.length);
            for (Object item : array) {
                out.add(item == null ? null : String.valueOf(item));
            }
            return out;
        }
        if (value instanceof Number) {
            return String.valueOf(value);
        }
        return value;
    }

    /** 递归将响应结构中 ID 字段的数值转为字符串（仅 ID 字段，统计/数值字段保持 number）。 */
    public static Object normalizeIdFields(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object fieldValue = entry.getValue();
                if (ID_FIELDS.contains(key)) {
                    if (fieldValue instanceof Number) {
                        out.put(key, String.valueOf(fieldValue));
                    } else if (fieldValue instanceof Collection<?> || fieldValue instanceof Object[]) {
                        out.put(key, idListValue(fieldValue));
                    } else {
                        out.put(key, fieldValue);
                    }
                } else {
                    out.put(key, normalizeIdFields(fieldValue));
                }
            }
            return out;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> out = new ArrayList<>(collection.size());
            for (Object item : collection) {
                out.add(normalizeIdFields(item));
            }
            return out;
        }
        if (value instanceof Object[] array) {
            List<Object> out = new ArrayList<>(array.length);
            for (Object item : array) {
                out.add(normalizeIdFields(item));
            }
            return out;
        }
        return value;
    }

    public static Map<String, Object> idMap(Map<String, Object> raw) {
        if (raw == null) {
            return null;
        }
        Object normalized = normalizeIdFields(raw);
        if (normalized instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((k, v) -> out.put(String.valueOf(k), v));
            return out;
        }
        return raw;
    }

    public static List<Map<String, Object>> idMapList(List<Map<String, Object>> raw) {
        if (raw == null) {
            return null;
        }
        List<Map<String, Object>> out = new ArrayList<>(raw.size());
        for (Map<String, Object> item : raw) {
            out.add(idMap(item));
        }
        return out;
    }

    // ---------------- server platform ----------------

    public static Map<String, Object> serverPlatformView(ServerPlatform p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(p.getId()));
        m.put("code", p.getCode());
        m.put("name", p.getName());
        m.put("type", p.getType());
        m.put("typeName", p.getTypeName());
        m.put("url", p.getUrl());
        m.put("port", p.getPort());
        m.put("protocol", p.getProtocol());
        m.put("readWriteSync", p.getReadWriteSync());
        m.put("heartbeat", p.getHeartbeat());
        m.put("description", p.getDescription());
        m.put("enabled", p.getEnabled());
        m.put("accessStatus", p.getAccessStatus());
        m.put("runState", p.getRunState());
        m.put("connectionCount", p.getConnectionCount());
        m.put("lastTestTime", p.getLastTestTime());
        m.put("lastTestSuccess", p.getLastTestSuccess());
        m.put("lastTestMessage", p.getLastTestMessage());
        m.put("lastConnectedTime", p.getLastConnectedTime());
        m.put("diagnostics", p.getDiagnostics());
        m.put("certExpireTime", p.getCertExpireTime());
        m.put("credentialRef", p.getCredentialRef());
        m.put("credentialConfigured", Boolean.TRUE.equals(p.getCredentialConfigured()));
        m.put("credentialMasked", p.getCredentialMasked());
        m.put("connectionParams", p.getConnectionParams());
        m.put("networkParams", p.getNetworkParams());
        m.put("securityParams", p.getSecurityParams());
        m.put("rowVersion", p.getRowVersion());
        m.put("createTime", p.getCreateTime());
        m.put("updateTime", p.getUpdateTime());
        return m;
    }

    public static Map<String, Object> serverPlatformOptionView(ServerPlatform p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(p.getId()));
        m.put("code", p.getCode());
        m.put("name", p.getName());
        m.put("type", p.getType());
        m.put("url", p.getUrl());
        m.put("port", p.getPort());
        m.put("protocol", p.getProtocol());
        m.put("enabled", p.getEnabled());
        return m;
    }

    // ---------------- client platform ----------------

    public static Map<String, Object> clientPlatformView(ClientPlatform c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(c.getId()));
        m.put("serverPlatformCode", c.getServerPlatformCode());
        m.put("serverPlatformName", c.getServerPlatformName());
        m.put("uniqueCode", c.getUniqueCode());
        m.put("collectFrequency", c.getCollectFrequency());
        m.put("reportFrequency", c.getReportFrequency());
        m.put("encryptType", c.getEncryptType());
        m.put("encryptTypeName", c.getEncryptTypeName());
        m.put("encryptKeyConfigured", Boolean.TRUE.equals(c.getEncryptKeyConfigured()));
        m.put("encryptKeyMasked", c.getEncryptKeyMasked());
        m.put("enable", c.getEnable());
        m.put("hostname", c.getHostname());
        m.put("description", c.getDescription());
        m.put("vehicleScope", c.getVehicleScope());
        m.put("messageMapping", c.getMessageMapping());
        m.put("accessStatus", c.getAccessStatus());
        m.put("lastTestTime", c.getLastTestTime());
        m.put("lastTestSuccess", c.getLastTestSuccess());
        m.put("lastTestMessage", c.getLastTestMessage());
        m.put("lastConnectedTime", c.getLastConnectedTime());
        m.put("certExpireTime", c.getCertExpireTime());
        m.put("sessionState", c.getSessionState());
        m.put("session", c.getSession() == null ? null : clientPlatformStateView(c.getSession()));
        m.put("accountCount", c.getAccountCount());
        m.put("rowVersion", c.getRowVersion());
        m.put("createTime", c.getCreateTime());
        m.put("updateTime", c.getUpdateTime());
        return m;
    }

    public static Map<String, Object> clientPlatformStateView(ClientPlatformState s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(s.getId()));
        m.put("clientPlatformId", id(s.getClientPlatformId()));
        m.put("state", s.getState());
        m.put("sessionId", s.getSessionId());
        m.put("remoteAddress", s.getRemoteAddress());
        m.put("connectedAt", s.getConnectedAt());
        m.put("lastHeartbeatAt", s.getLastHeartbeatAt());
        m.put("lastLoginSn", s.getLastLoginSn());
        m.put("failureCount", s.getFailureCount());
        m.put("nextRetryAt", s.getNextRetryAt());
        m.put("lastError", s.getLastError());
        return m;
    }

    public static Map<String, Object> accountView(ClientPlatformAccount a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(a.getId()));
        m.put("clientPlatformId", id(a.getClientPlatformId()));
        m.put("username", a.getUsername());
        m.put("passwordConfigured", Boolean.TRUE.equals(a.getPasswordConfigured()));
        m.put("useLimit", a.getUseLimit());
        m.put("enable", a.getEnable());
        m.put("sort", a.getSort());
        m.put("description", a.getDescription());
        m.put("rowVersion", a.getRowVersion());
        m.put("createTime", a.getCreateTime());
        m.put("updateTime", a.getUpdateTime());
        return m;
    }

    public static Map<String, Object> loginHistoryView(ClientPlatformLoginHistory h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(h.getId()));
        m.put("clientPlatformId", id(h.getClientPlatformId()));
        m.put("username", h.getUsername());
        m.put("hostname", h.getHostname());
        m.put("loginTime", h.getLoginTime());
        m.put("loginSn", h.getLoginSn());
        m.put("loginResult", h.getLoginResult());
        m.put("failureReason", h.getFailureReason());
        m.put("failureCount", h.getFailureCount());
        m.put("logoutTime", h.getLogoutTime());
        m.put("description", h.getDescription());
        return m;
    }

    public static Map<String, Object> commandView(ClientPlatformCmd c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(c.getId()));
        m.put("commandId", idText(c.getCommandId()));
        m.put("clientPlatformId", id(c.getClientPlatformId()));
        m.put("cmdType", c.getCmdType());
        m.put("payload", c.getPayload());
        m.put("status", c.getStatus());
        m.put("sentAt", c.getSentAt());
        m.put("ackAt", c.getAckAt());
        m.put("retryCount", c.getRetryCount());
        m.put("error", c.getError());
        m.put("traceId", c.getTraceId());
        m.put("createTime", c.getCreateTime());
        return m;
    }

    public static Map<String, Object> sessionView(ClientPlatformSessionView s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clientPlatformId", id(s.getClientPlatformId()));
        m.put("state", s.getState());
        m.put("sessionId", s.getSessionId());
        m.put("remoteAddress", s.getRemoteAddress());
        m.put("connectedAt", s.getConnectedAt());
        m.put("lastHeartbeatAt", s.getLastHeartbeatAt());
        m.put("lastLoginSn", s.getLastLoginSn());
        m.put("failureCount", s.getFailureCount());
        m.put("nextRetryAt", s.getNextRetryAt());
        m.put("lastError", s.getLastError());
        m.put("commands", s.getCommands().stream().map(RsmsWebAssembler::commandView).toList());
        return m;
    }

    // ---------------- vehicle ----------------

    public static Map<String, Object> vehicleView(VehicleAccess v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(v.getId()));
        m.put("vin", v.getVin());
        m.put("modelCode", v.getModelCode());
        m.put("powerType", v.getPowerType());
        m.put("terminalId", v.getTerminalId());
        m.put("enterpriseCode", v.getEnterpriseCode());
        m.put("regionCode", v.getRegionCode());
        m.put("protocolVersion", v.getProtocolVersion());
        m.put("accessStatus", v.getAccessStatus());
        m.put("effectiveFrom", v.getEffectiveFrom());
        m.put("effectiveTo", v.getEffectiveTo());
        m.put("lastReportStatus", v.getLastReportStatus());
        m.put("reportStatus", v.getLastReportStatus());
        m.put("lastSamplingTime", v.getLastSamplingTime());
        m.put("lastReceiveTime", v.getLastReceiveTime());
        m.put("lastMessageId", idText(v.getLastMessageId()));
        m.put("lastForwardTime", v.getLastForwardTime());
        m.put("lastAckTime", v.getLastAckTime());
        m.put("abnormalReason", v.getAbnormalReason());
        m.put("rowVersion", v.getRowVersion());
        m.put("createTime", v.getCreateTime());
        m.put("updateTime", v.getUpdateTime());
        m.put("createBy", v.getCreateBy());
        m.put("updateBy", v.getUpdateBy());
        return m;
    }

    public static Map<String, Object> vehicleDetailView(VehicleDetail detail) {
        Map<String, Object> m = vehicleView(detail.getVehicle());
        List<Map<String, Object>> targets = new ArrayList<>();
        for (VehicleTargetDetail target : detail.getTargets()) {
            targets.add(vehicleTargetView(target));
        }
        m.put("targets", targets);
        m.put("targetIds", targets.stream().map(t -> idText(t.get("targetId"))).toList());
        m.put("clientPlatformIds", targets.stream().map(t -> idText(t.get("clientPlatformId"))).toList());
        m.put("session", detail.getSession() == null ? null : vehicleSessionView(detail.getSession()));
        m.put("history", detail.getHistory().stream().map(RsmsWebAssembler::historyView).toList());
        return m;
    }

    public static Map<String, Object> vehicleTargetView(VehicleTargetDetail t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("clientPlatformId", id(t.getClientPlatformId()));
        m.put("clientPlatformCode", t.getClientPlatformCode());
        m.put("uniqueCode", t.getUniqueCode());
        m.put("serverPlatformCode", t.getServerPlatformCode());
        m.put("serverPlatformName", t.getServerPlatformName());
        m.put("protocolVersion", t.getProtocolVersion());
        m.put("accessStatus", t.getAccessStatus());
        m.put("active", t.getActive());
        m.put("enabled", t.getEnabled());
        m.put("effectiveFrom", t.getEffectiveFrom());
        m.put("effectiveTo", t.getEffectiveTo());
        m.put("targetId", idText(t.getTargetId()));
        return m;
    }

    public static Map<String, Object> vehicleSessionView(VehicleSessionService.VehicleSession s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("vin", s.getVin());
        m.put("sessionId", s.getSessionId());
        m.put("deviceId", s.getDeviceId());
        m.put("traceId", s.getTraceId());
        m.put("status", s.getStatus());
        m.put("connectedAt", s.getConnectedAt());
        m.put("lastHeartbeatAt", s.getLastHeartbeatAt());
        m.put("lastMessageAt", s.getLastMessageAt());
        m.put("lastLoginAt", s.getLastLoginAt());
        m.put("lastLogoutAt", s.getLastLogoutAt());
        m.put("failureCount", s.getFailureCount());
        m.put("kickedCount", s.getKickedCount());
        m.put("lastMessageType", s.getLastMessageType());
        m.put("lastMessageId", idText(s.getLastMessageId()));
        return m;
    }

    public static Map<String, Object> historyView(VehicleHistory h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(h.getId()));
        m.put("vin", h.getVin());
        m.put("historyType", h.getHistoryType());
        m.put("snapshotJson", h.getSnapshotJson());
        Object parsed = JsonUtils.parseObject(h.getSnapshotJson());
        m.put("snapshot", parsed == null ? h.getSnapshotJson() : normalizeIdFields(parsed));
        m.put("operator", h.getOperator());
        m.put("changedAt", h.getChangedAt());
        m.put("createTime", h.getCreateTime());
        return m;
    }

    // ---------------- message ----------------

    public static Map<String, Object> messageSummaryView(GbMessage msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(msg.getId()));
        m.put("messageId", idText(msg.getMessageId()));
        m.put("vin", msg.getVin());
        m.put("protocolVersion", msg.getProtocolVersion());
        m.put("commandFlag", msg.getCommandFlag());
        m.put("commandFlagHex", msg.getCommandFlag() == null ? null : String.format("0x%02x", msg.getCommandFlag()));
        m.put("messageType", msg.getMessageType());
        m.put("ackFlag", msg.getAckFlag());
        m.put("encryptionMethod", msg.getEncryptionMethod());
        m.put("samplingTime", msg.getSamplingTime());
        m.put("receiveTime", msg.getReceiveTime());
        m.put("validationStatus", msg.getValidationStatus());
        m.put("errorCode", msg.getErrorCode());
        m.put("errorMessage", msg.getErrorMessage());
        m.put("duplicate", msg.getDuplicateFlag());
        m.put("outOfOrder", msg.getOutOfOrderFlag());
        m.put("late", msg.getLateFlag());
        m.put("traceId", msg.getTraceId());
        m.put("sourceMessageId", idText(msg.getSourceMessageId()));
        m.put("externalMessageId", idText(msg.getExternalMessageId()));
        m.put("deviceId", msg.getDeviceId());
        m.put("payloadLength", msg.getPayloadLength());
        m.put("rawPayloadHex", msg.getRawHex());
        m.put("createTime", msg.getCreateTime());
        m.put("updateTime", msg.getUpdateTime());
        List<TargetDelivery> rawDeliveries = new ArrayList<>();
        if (msg.getDeliveries() != null) {
            for (TargetDelivery delivery : msg.getDeliveries()) {
                if (delivery != null) {
                    rawDeliveries.add(delivery);
                }
            }
        }
        rawDeliveries.sort(DELIVERY_ORDER);
        List<Map<String, Object>> deliveries = new ArrayList<>(rawDeliveries.size());
        for (TargetDelivery delivery : rawDeliveries) {
            deliveries.add(deliverySummaryView(delivery));
        }
        List<Map<String, Object>> targets = targetSummaryViews(rawDeliveries);
        String deliveryStatus = aggregateDeliveryStatus(rawDeliveries);
        m.put("targets", targets);
        m.put("deliveries", deliveries);
        m.put("deliveryStatus", deliveryStatus);
        if (targets.isEmpty()) {
            m.put("targetId", null);
            m.put("clientPlatformId", null);
            m.put("clientPlatformCode", null);
            m.put("uniqueCode", null);
            m.put("serverPlatformCode", null);
            m.put("serverPlatformName", null);
        } else {
            Map<String, Object> first = targets.get(0);
            putSummaryCompat(m, "targetId", first.get("targetId"));
            putSummaryCompat(m, "clientPlatformId", first.get("clientPlatformId"));
            putSummaryCompat(m, "clientPlatformCode", first.get("clientPlatformCode"));
            putSummaryCompat(m, "uniqueCode", first.get("uniqueCode"));
            putSummaryCompat(m, "serverPlatformCode", first.get("serverPlatformCode"));
            putSummaryCompat(m, "serverPlatformName", first.get("serverPlatformName"));
        }
        return m;
    }

    private static void putSummaryCompat(Map<String, Object> summary, String key, Object value) {
        if (!summary.containsKey(key)) {
            summary.put(key, value);
            return;
        }
        Object existing = summary.get(key);
        if (existing == null || (existing instanceof String text && text.isBlank())) {
            summary.put(key, value);
        }
    }

    private static List<Map<String, Object>> targetSummaryViews(List<TargetDelivery> sortedDeliveries) {
        if (sortedDeliveries.isEmpty()) {
            return new ArrayList<>();
        }
        Map<String, List<TargetDelivery>> grouped = new LinkedHashMap<>();
        for (TargetDelivery delivery : sortedDeliveries) {
            Long clientPlatformId = delivery.getClientPlatformId();
            String key = clientPlatformId != null
                    ? "client:" + clientPlatformId
                    : String.valueOf(delivery.getTargetId());
            grouped.computeIfAbsent(key, ignored -> new ArrayList<>()).add(delivery);
        }
        List<Map<String, Object>> targets = new ArrayList<>(grouped.size());
        for (List<TargetDelivery> group : grouped.values()) {
            TargetDelivery latest = group.get(group.size() - 1);
            Long clientPlatformId = null;
            for (TargetDelivery delivery : group) {
                Long candidate = resolveClientPlatformId(delivery);
                if (candidate != null) {
                    clientPlatformId = candidate;
                }
            }
            String errorMessage = null;
            for (TargetDelivery delivery : group) {
                if (delivery.getErrorMessage() != null && !delivery.getErrorMessage().isBlank()) {
                    errorMessage = delivery.getErrorMessage();
                }
            }
            Map<String, Object> target = new LinkedHashMap<>();
            target.put("targetId", idText(lastNonBlank(group, TargetDelivery::getTargetId)));
            target.put("clientPlatformId", id(clientPlatformId));
            target.put("clientPlatformCode", lastNonBlank(group, TargetDelivery::getClientPlatformCode));
            target.put("uniqueCode", lastNonBlank(group, TargetDelivery::getUniqueCode));
            target.put("serverPlatformCode", lastNonBlank(group, TargetDelivery::getServerPlatformCode));
            target.put("serverPlatformName", lastNonBlank(group, TargetDelivery::getServerPlatformName));
            target.put("targetName", lastNonBlank(group, TargetDelivery::getTargetName));
            target.put("deliveryStatus", latest.getStatus());
            target.put("status", latest.getStatus());
            target.put("acked", latest.getAcked());
            target.put("ackCode", latest.getAckCode());
            target.put("deliveryCount", group.size());
            target.put("lastSentTime", maxLastSentTime(group));
            target.put("lastAckTime", maxAckTime(group));
            target.put("errorMessage", errorMessage);
            targets.add(target);
        }
        return targets;
    }

    private static String lastNonBlank(List<TargetDelivery> group, Function<TargetDelivery, String> getter) {
        String value = null;
        for (TargetDelivery delivery : group) {
            String candidate = getter.apply(delivery);
            if (candidate != null && !candidate.isBlank()) {
                value = candidate;
            }
        }
        return value;
    }

    private static Instant maxLastSentTime(List<TargetDelivery> group) {
        Instant max = null;
        for (TargetDelivery delivery : group) {
            max = maxInstant(max, delivery.getSentTime());
            max = maxInstant(max, delivery.getLastAttemptTime());
            max = maxInstant(max, delivery.getAckTime());
        }
        return max;
    }

    private static Instant maxAckTime(List<TargetDelivery> group) {
        Instant max = null;
        for (TargetDelivery delivery : group) {
            max = maxInstant(max, delivery.getAckTime());
        }
        return max;
    }

    private static Instant maxInstant(Instant left, Instant right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.isAfter(right) ? left : right;
    }

    private static String aggregateDeliveryStatus(List<TargetDelivery> deliveries) {
        if (deliveries.isEmpty()) {
            return null;
        }
        boolean allAcked = true;
        for (TargetDelivery delivery : deliveries) {
            if (!statusIs(delivery, "ACKED")) {
                allAcked = false;
                break;
            }
        }
        if (allAcked) {
            return "ACKED";
        }
        for (String candidate : new String[]{"FAILED", "REJECTED", "SENT", "SENDING", "PENDING"}) {
            for (TargetDelivery delivery : deliveries) {
                if (statusIs(delivery, candidate)) {
                    return candidate;
                }
            }
        }
        return "UNKNOWN";
    }

    private static boolean statusIs(TargetDelivery delivery, String status) {
        return delivery.getStatus() != null && status.equalsIgnoreCase(delivery.getStatus());
    }

    public static Map<String, Object> deliverySummaryView(TargetDelivery d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("deliveryId", idText(d.getDeliveryId()));
        m.put("messageId", idText(d.getMessageId()));
        m.put("resendTaskId", idText(d.getResendTaskId()));
        m.put("targetId", idText(d.getTargetId()));
        m.put("targetName", d.getTargetName());
        m.put("clientPlatformId", id(resolveClientPlatformId(d)));
        m.put("clientPlatformCode", d.getClientPlatformCode());
        m.put("uniqueCode", d.getUniqueCode());
        m.put("serverPlatformCode", d.getServerPlatformCode());
        m.put("serverPlatformName", d.getServerPlatformName());
        m.put("deliveryKind", d.getDeliveryKind());
        m.put("status", d.getStatus());
        m.put("errorCode", d.getErrorCode());
        m.put("errorMessage", d.getErrorMessage());
        m.put("retryCount", d.getRetryCount());
        m.put("maxRetry", d.getMaxRetry());
        m.put("acked", d.getAcked());
        m.put("ackCode", d.getAckCode());
        m.put("sentTime", d.getSentTime());
        m.put("ackTime", d.getAckTime());
        m.put("lastAttemptTime", d.getLastAttemptTime());
        m.put("createTime", d.getCreateTime());
        m.put("updateTime", d.getUpdateTime());
        return m;
    }

    private static Long resolveClientPlatformId(TargetDelivery delivery) {
        if (delivery == null) {
            return null;
        }
        if (delivery.getClientPlatformId() != null) {
            return delivery.getClientPlatformId();
        }
        String targetId = delivery.getTargetId();
        if (targetId == null || targetId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(targetId.trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public static Map<String, Object> messageDetailView(MessageDetail detail) {
        GbMessage msg = detail.getMessage();
        Map<String, Object> m = messageSummaryView(msg);
        m.put("rawPayloadHex", msg.getRawHex());
        m.put("rawPayloadBase64", msg.getRawPayload() == null ? null
                : java.util.Base64.getEncoder().encodeToString(msg.getRawPayload()));
        m.put("rawPayloadLength", msg.getPayloadLength());
        Map<String, Object> parsed = null;
        Object parsedObj = JsonUtils.parseObject(msg.getParsedJson());
        if (parsedObj instanceof Map<?, ?> pm) {
            @SuppressWarnings("unchecked")
            Map<String, Object> cast = (Map<String, Object>) pm;
            parsed = cast;
        }
        m.put("parsedFields", parsed == null ? msg.getParsedJson() : parsed);
        m.put("rawFields", JsonUtils.parseObject(msg.getRawFieldsJson()));
        m.put("derivedFields", JsonUtils.parseObject(msg.getDerivedFieldsJson()));
        m.put("rawVsDerived", JsonUtils.parseObject(msg.getRawVsDerivedJson()));
        m.put("rawVsDerivedMarked", true);
        m.put("anomalies", detail.getAnomalies().stream().map(RsmsWebAssembler::anomalyView).toList());
        List<Map<String, Object>> deliveries = detail.getDeliveries().stream()
                .map(RsmsWebAssembler::deliveryView).toList();
        m.put("deliveryRecords", deliveries);
        m.put("jumps", deliveries);
        m.put("resendTasks", detail.getResendTasks().stream().map(RsmsWebAssembler::resendTaskView).toList());
        return m;
    }

    public static Map<String, Object> anomalyView(MessageAnomaly a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(a.getId()));
        m.put("anomalyId", idText(a.getAnomalyId()));
        m.put("messageId", idText(a.getMessageId()));
        m.put("vin", a.getVin());
        m.put("protocolVersion", a.getProtocolVersion());
        m.put("anomalyType", a.getAnomalyType());
        m.put("severity", a.getSeverity());
        m.put("errorCode", a.getErrorCode());
        m.put("fieldName", a.getFieldName());
        m.put("rawValue", a.getRawValue());
        m.put("detail", a.getDetail());
        m.put("rawPayloadHex", a.getRawHex());
        m.put("traceId", a.getTraceId());
        m.put("handlingStatus", a.getHandlingStatus());
        m.put("receiveTime", a.getReceiveTime());
        m.put("createTime", a.getCreateTime());
        return m;
    }

    public static Map<String, Object> deliveryView(TargetDelivery d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(d.getId()));
        m.put("deliveryId", idText(d.getDeliveryId()));
        m.put("messageId", idText(d.getMessageId()));
        m.put("resendTaskId", idText(d.getResendTaskId()));
        m.put("targetId", idText(d.getTargetId()));
        m.put("targetName", d.getTargetName());
        m.put("clientPlatformId", id(resolveClientPlatformId(d)));
        m.put("clientPlatformCode", d.getClientPlatformCode());
        m.put("uniqueCode", d.getUniqueCode());
        m.put("serverPlatformCode", d.getServerPlatformCode());
        m.put("serverPlatformName", d.getServerPlatformName());
        m.put("vin", d.getVin());
        m.put("deliveryKind", d.getDeliveryKind());
        m.put("status", d.getStatus());
        m.put("errorCode", d.getErrorCode());
        m.put("errorMessage", d.getErrorMessage());
        m.put("retryCount", d.getRetryCount());
        m.put("maxRetry", d.getMaxRetry());
        m.put("nextRetryTime", d.getNextRetryTime());
        m.put("lastAttemptTime", d.getLastAttemptTime());
        m.put("sentTime", d.getSentTime());
        m.put("ackTime", d.getAckTime());
        m.put("acked", d.getAcked());
        m.put("ackCode", d.getAckCode());
        m.put("traceId", d.getTraceId());
        m.put("createTime", d.getCreateTime());
        m.put("updateTime", d.getUpdateTime());
        return m;
    }

    // ---------------- resend ----------------

    public static Map<String, Object> resendTaskView(ResendTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(t.getId()));
        m.put("taskId", idText(t.getTaskId()));
        m.put("vin", t.getVin());
        m.put("startTime", t.getStartTime());
        m.put("endTime", t.getEndTime());
        m.put("messageIds", idListValue(JsonUtils.parseObject(t.getMessageIds())));
        m.put("targetIds", idListValue(JsonUtils.parseObject(t.getTargetIds())));
        m.put("reason", t.getReason());
        m.put("status", t.getStatus());
        m.put("totalCount", t.getTotalCount());
        m.put("successCount", t.getSuccessCount());
        m.put("failedCount", t.getFailedCount());
        m.put("sentCount", t.getSentCount());
        m.put("notResendableCount", t.getNotResendableCount());
        m.put("operator", t.getOperator());
        m.put("createdAt", t.getCreatedAt());
        m.put("startedAt", t.getStartedAt());
        m.put("finishedAt", t.getFinishedAt());
        m.put("lastError", t.getLastError());
        m.put("traceId", t.getTraceId());
        m.put("createTime", t.getCreateTime());
        m.put("updateTime", t.getUpdateTime());
        return m;
    }

    public static Map<String, Object> resendTaskDetailView(ResendTaskDetail detail) {
        Map<String, Object> m = resendTaskView(detail.getTask());
        List<Map<String, Object>> items = detail.getItems().stream().map(RsmsWebAssembler::resendItemView).toList();
        m.put("items", items);
        m.put("unresendableRanges", detail.getItems().stream()
                .filter(i -> !Boolean.TRUE.equals(i.getResendable()))
                .map(RsmsWebAssembler::resendItemView).toList());
        return m;
    }

    public static Map<String, Object> resendItemView(ResendTaskItem i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(i.getId()));
        m.put("taskId", idText(i.getTaskId()));
        m.put("messageId", idText(i.getMessageId()));
        m.put("targetId", idText(i.getTargetId()));
        m.put("deliveryId", idText(i.getDeliveryId()));
        m.put("resendable", i.getResendable());
        m.put("notResendableReason", i.getNotResendableReason());
        m.put("status", i.getStatus());
        m.put("errorMessage", i.getErrorMessage());
        m.put("attempts", i.getAttempts());
        m.put("lastAttemptTime", i.getLastAttemptTime());
        m.put("createTime", i.getCreateTime());
        m.put("updateTime", i.getUpdateTime());
        return m;
    }

    // ---------------- alarm ----------------

    public static Map<String, Object> alarmSummaryView(AlarmEvent a) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<TargetDelivery> rawDeliveries = new ArrayList<>();
        if (a.getDeliveries() != null) {
            for (TargetDelivery delivery : a.getDeliveries()) {
                if (delivery != null) {
                    rawDeliveries.add(delivery);
                }
            }
        }
        rawDeliveries.sort(DELIVERY_ORDER);
        List<Map<String, Object>> targets = targetSummaryViews(rawDeliveries);
        String deliveryStatus = hasText(a.getDeliveryStatus()) ? a.getDeliveryStatus() : null;
        if (deliveryStatus == null && !rawDeliveries.isEmpty()) {
            deliveryStatus = aggregateDeliveryStatus(rawDeliveries);
        }
        String ackStatus = hasText(a.getAckStatus()) ? a.getAckStatus() : null;
        if (ackStatus == null) {
            boolean anyAcked = false;
            for (TargetDelivery delivery : rawDeliveries) {
                if (Boolean.TRUE.equals(delivery.getAcked())) {
                    anyAcked = true;
                    break;
                }
            }
            ackStatus = anyAcked ? "ACKED" : deliveryStatus;
        }
        Instant ackTime = a.getAckTime() != null ? a.getAckTime() : maxAckTime(rawDeliveries);
        m.put("id", id(a.getId()));
        m.put("alarmId", idText(a.getAlarmId()));
        m.put("vin", a.getVin());
        m.put("alarmType", a.getAlarmType());
        m.put("level", a.getLevel());
        m.put("generalFlags", a.getGeneralFlags());
        m.put("faultyBits", JsonUtils.parseObject(a.getFaultyBits()));
        m.put("faultCodes", JsonUtils.parseObject(a.getFaultCodes()));
        m.put("status", a.getStatus());
        m.put("occurredTime", a.getOccurredTime());
        m.put("clearedTime", a.getClearedTime());
        m.put("lastSeenTime", a.getLastSeenTime());
        m.put("deliveryStatus", deliveryStatus);
        m.put("ackStatus", ackStatus);
        m.put("ackTime", ackTime);
        m.put("handled", a.getHandled());
        m.put("handledTime", a.getHandledTime());
        m.put("targets", targets);
        m.put("messageId", idText(a.getMessageId()));
        m.put("relatedMessageIds", idListValue(JsonUtils.parseObject(a.getRelatedMessageIds())));
        m.put("traceId", a.getTraceId());
        m.put("createTime", a.getCreateTime());
        m.put("updateTime", a.getUpdateTime());
        return m;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public static Map<String, Object> alarmDetailView(AlarmDetail detail) {
        AlarmEvent a = detail.getAlarm();
        Map<String, Object> m = alarmSummaryView(a);
        Object before = JsonUtils.parseObject(a.getBeforeDataJson());
        Object after = JsonUtils.parseObject(a.getAfterDataJson());
        m.put("beforeDataJson", a.getBeforeDataJson());
        m.put("afterDataJson", a.getAfterDataJson());
        m.put("beforeData", before == null ? a.getBeforeDataJson() : before);
        m.put("afterData", after == null ? a.getAfterDataJson() : after);
        m.put("rawAlarm", JsonUtils.parseObject(a.getRawAlarmJson()));
        m.put("triggeredByMessageId", idText(a.getMessageId()));
        List<Map<String, Object>> handlings = detail.getHandlings().stream()
                .map(RsmsWebAssembler::alarmHandlingView).toList();
        m.put("handlingRecords", handlings);
        m.put("handlings", handlings);
        m.put("relatedMessages", detail.getRelatedMessages().stream()
                .map(RsmsWebAssembler::messageSummaryView).toList());
        m.put("monitoringWindows", detail.getMonitoringWindows().stream()
                .map(RsmsWebAssembler::monitoringWindowView).toList());
        m.put("deliveries", detail.getDeliveries().stream().map(RsmsWebAssembler::deliveryView).toList());
        return m;
    }

    public static Map<String, Object> alarmHandlingView(AlarmHandling h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(h.getId()));
        m.put("alarmId", idText(h.getAlarmId()));
        m.put("handled", h.getHandled());
        m.put("note", h.getNote());
        m.put("operator", h.getOperator());
        m.put("handleTime", h.getHandleTime());
        m.put("createTime", h.getCreateTime());
        return m;
    }

    public static Map<String, Object> monitoringWindowView(MonitoringWindow w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(w.getId()));
        m.put("windowId", idText(w.getWindowId()));
        m.put("vin", w.getVin());
        m.put("kind", w.getKind());
        m.put("alarmEventId", idText(w.getAlarmEventId()));
        m.put("startTime", w.getStartTime());
        m.put("endTime", w.getEndTime());
        m.put("samplingIntervalMs", w.getSamplingIntervalMs());
        m.put("requiredSampleCount", w.getRequiredSampleCount());
        m.put("actualSampleCount", w.getActualSampleCount());
        m.put("firstSampleTime", w.getFirstSampleTime());
        m.put("lastSampleTime", w.getLastSampleTime());
        m.put("coverageSatisfied", w.getCoverageSatisfied());
        m.put("status", w.getStatus());
        m.put("messageIds", idListValue(JsonUtils.parseObject(w.getMessageIds())));
        m.put("triggeredByMessageId", idText(w.getTriggeredByMessageId()));
        m.put("createTime", w.getCreateTime());
        m.put("updateTime", w.getUpdateTime());
        return m;
    }

    // ---------------- report ----------------

    public static Map<String, Object> reportView(InspectionReport r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(r.getId()));
        m.put("reportId", idText(r.getReportId()));
        m.put("standardVersion", r.getStandardVersion());
        m.put("testObject", r.getTestObject());
        m.put("modelCode", r.getModelCode());
        m.put("environment", r.getEnvironment());
        m.put("cases", r.getCases());
        m.put("result", r.getResult());
        m.put("evidence", r.getEvidence());
        m.put("defects", r.getDefects());
        m.put("reportFile", r.getReportFile());
        m.put("reportType", r.getReportType());
        m.put("itemCount", r.getItemCount() == null ? (r.getItems() == null ? 0 : r.getItems().size()) : r.getItemCount());
        if (r.getItems() != null) {
            m.put("items", r.getItems().stream().map(RsmsWebAssembler::reportItemView).toList());
        }
        m.put("createTime", r.getCreateTime());
        m.put("updateTime", r.getUpdateTime());
        m.put("createBy", r.getCreateBy());
        m.put("updateBy", r.getUpdateBy());
        return m;
    }

    public static Map<String, Object> reportItemView(InspectionReportItem i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id(i.getId()));
        m.put("reportId", idText(i.getReportId()));
        m.put("itemCategory", i.getItemCategory());
        m.put("itemType", i.getItemType());
        m.put("itemCode", i.getItemCode());
        m.put("totalDataCount", i.getTotalDataCount());
        m.put("errorDataCount", i.getErrorDataCount());
        m.put("totalVehicleCount", i.getTotalVehicleCount());
        m.put("errorVehicleCount", i.getErrorVehicleCount());
        m.put("description", i.getDescription());
        m.put("createTime", i.getCreateTime());
        m.put("updateTime", i.getUpdateTime());
        return m;
    }

    public static Map<String, Object> auditView(AuditLog a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("auditId", idText(a.getAuditId()));
        m.put("operator", a.getOperator());
        m.put("action", a.getAction());
        m.put("objectType", a.getObjectType());
        m.put("objectId", idText(a.getObjectId()));
        m.put("beforeValue", JsonUtils.parseObject(a.getBeforeValue()));
        m.put("afterValue", JsonUtils.parseObject(a.getAfterValue()));
        m.put("result", a.getResult());
        m.put("errorMessage", a.getErrorMessage());
        m.put("traceId", a.getTraceId());
        m.put("operateTime", a.getOperateTime());
        return m;
    }
}
