package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler;

import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.AlarmDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.MessageDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.ResendTaskDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmHandling;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTaskItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Web 响应装配（字段名与共享契约保持一致；敏感凭据仅输出 credentialConfigured/credentialMasked）。
 */
public final class RsmsWebAssembler {

    private RsmsWebAssembler() {
    }

    public static Map<String, Object> platformView(PlatformTarget t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getTargetId());
        m.put("targetId", t.getTargetId());
        m.put("name", t.getName());
        m.put("code", t.getCode());
        m.put("platformRole", t.getPlatformRole());
        m.put("platformType", t.getPlatformType());
        m.put("regionCode", t.getRegionCode());
        m.put("protocolVersion", t.getProtocolVersion());
        m.put("endpointUrl", t.getEndpointUrl());
        m.put("username", t.getUsername());
        m.put("credentialConfigured", Boolean.TRUE.equals(t.getCredentialConfigured()));
        m.put("credentialMasked", t.getCredentialMasked());
        m.put("connectionParams", t.getConnectionParams());
        m.put("networkParams", t.getNetworkParams());
        m.put("securityParams", t.getSecurityParams());
        m.put("vehicleScope", t.getVehicleScope());
        m.put("messageMapping", t.getMessageMapping());
        m.put("accessStatus", t.getAccessStatus());
        m.put("enabled", t.getEnabled());
        m.put("lastTestTime", t.getLastTestTime());
        m.put("lastTestSuccess", t.getLastTestSuccess());
        m.put("lastTestMessage", t.getLastTestMessage());
        m.put("lastConnectedTime", t.getLastConnectedTime());
        m.put("certExpireTime", t.getCertExpireTime());
        m.put("rowVersion", t.getRowVersion());
        m.put("createTime", t.getCreateTime());
        m.put("updateTime", t.getUpdateTime());
        m.put("createBy", t.getCreateBy());
        m.put("updateBy", t.getUpdateBy());
        return m;
    }

    public static Map<String, Object> vehicleView(VehicleAccess v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", v.getId());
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
        m.put("lastMessageId", v.getLastMessageId());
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
        for (PlatformTarget target : detail.getTargets()) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("targetId", target.getTargetId());
            tm.put("name", target.getName());
            tm.put("code", target.getCode());
            tm.put("platformRole", target.getPlatformRole());
            tm.put("platformType", target.getPlatformType());
            tm.put("protocolVersion", target.getProtocolVersion());
            tm.put("accessStatus", target.getAccessStatus());
            tm.put("enabled", target.getEnabled());
            tm.put("credentialConfigured", Boolean.TRUE.equals(target.getCredentialConfigured()));
            tm.put("credentialMasked", target.getCredentialMasked());
            targets.add(tm);
        }
        m.put("targets", targets);
        m.put("targetIds", targets.stream().map(t -> t.get("targetId")).toList());
        m.put("history", detail.getHistory().stream().map(RsmsWebAssembler::historyView).toList());
        return m;
    }

    public static Map<String, Object> historyView(VehicleHistory h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.getId());
        m.put("vin", h.getVin());
        m.put("historyType", h.getHistoryType());
        m.put("snapshotJson", h.getSnapshotJson());
        Object parsed = JsonUtils.parseObject(h.getSnapshotJson());
        m.put("snapshot", parsed == null ? h.getSnapshotJson() : parsed);
        m.put("operator", h.getOperator());
        m.put("changedAt", h.getChangedAt());
        m.put("createTime", h.getCreateTime());
        return m;
    }

    public static Map<String, Object> messageSummaryView(GbMessage msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", msg.getId());
        m.put("messageId", msg.getMessageId());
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
        m.put("sourceMessageId", msg.getSourceMessageId());
        m.put("externalMessageId", msg.getExternalMessageId());
        m.put("deviceId", msg.getDeviceId());
        m.put("payloadLength", msg.getPayloadLength());
        m.put("rawPayloadHex", msg.getRawHex());
        m.put("createTime", msg.getCreateTime());
        m.put("updateTime", msg.getUpdateTime());
        return m;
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
        m.put("id", a.getId());
        m.put("anomalyId", a.getAnomalyId());
        m.put("messageId", a.getMessageId());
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
        m.put("id", d.getId());
        m.put("deliveryId", d.getDeliveryId());
        m.put("messageId", d.getMessageId());
        m.put("resendTaskId", d.getResendTaskId());
        m.put("targetId", d.getTargetId());
        m.put("targetName", d.getTargetName());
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

    public static Map<String, Object> resendTaskView(ResendTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("taskId", t.getTaskId());
        m.put("vin", t.getVin());
        m.put("startTime", t.getStartTime());
        m.put("endTime", t.getEndTime());
        m.put("messageIds", JsonUtils.parseObject(t.getMessageIds()));
        m.put("targetIds", JsonUtils.parseObject(t.getTargetIds()));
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
        m.put("id", i.getId());
        m.put("taskId", i.getTaskId());
        m.put("messageId", i.getMessageId());
        m.put("targetId", i.getTargetId());
        m.put("deliveryId", i.getDeliveryId());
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

    public static Map<String, Object> alarmSummaryView(AlarmEvent a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("alarmId", a.getAlarmId());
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
        m.put("deliveryStatus", a.getDeliveryStatus());
        m.put("ackStatus", a.getAckStatus());
        m.put("ackTime", a.getAckTime());
        m.put("handled", a.getHandled());
        m.put("handledTime", a.getHandledTime());
        m.put("messageId", a.getMessageId());
        m.put("relatedMessageIds", JsonUtils.parseObject(a.getRelatedMessageIds()));
        m.put("traceId", a.getTraceId());
        m.put("createTime", a.getCreateTime());
        m.put("updateTime", a.getUpdateTime());
        return m;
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
        m.put("triggeredByMessageId", a.getMessageId());
        List<Map<String, Object>> handlings = detail.getHandlings().stream()
                .map(RsmsWebAssembler::alarmHandlingView).toList();
        m.put("handlingRecords", handlings);
        m.put("handlings", handlings);
        m.put("relatedMessages", detail.getRelatedMessages().stream()
                .map(RsmsWebAssembler::messageSummaryView).toList());
        m.put("monitoringWindows", detail.getMonitoringWindows().stream()
                .map(RsmsWebAssembler::monitoringWindowView).toList());
        return m;
    }

    public static Map<String, Object> alarmHandlingView(AlarmHandling h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.getId());
        m.put("alarmId", h.getAlarmId());
        m.put("handled", h.getHandled());
        m.put("note", h.getNote());
        m.put("operator", h.getOperator());
        m.put("handleTime", h.getHandleTime());
        m.put("createTime", h.getCreateTime());
        return m;
    }

    public static Map<String, Object> monitoringWindowView(MonitoringWindow w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", w.getId());
        m.put("windowId", w.getWindowId());
        m.put("vin", w.getVin());
        m.put("kind", w.getKind());
        m.put("alarmEventId", w.getAlarmEventId());
        m.put("startTime", w.getStartTime());
        m.put("endTime", w.getEndTime());
        m.put("samplingIntervalMs", w.getSamplingIntervalMs());
        m.put("requiredSampleCount", w.getRequiredSampleCount());
        m.put("actualSampleCount", w.getActualSampleCount());
        m.put("firstSampleTime", w.getFirstSampleTime());
        m.put("lastSampleTime", w.getLastSampleTime());
        m.put("coverageSatisfied", w.getCoverageSatisfied());
        m.put("status", w.getStatus());
        m.put("messageIds", JsonUtils.parseObject(w.getMessageIds()));
        m.put("triggeredByMessageId", w.getTriggeredByMessageId());
        m.put("createTime", w.getCreateTime());
        m.put("updateTime", w.getUpdateTime());
        return m;
    }

    public static Map<String, Object> reportView(InspectionReport r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("reportId", r.getReportId());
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
        m.put("createTime", r.getCreateTime());
        m.put("updateTime", r.getUpdateTime());
        m.put("createBy", r.getCreateBy());
        m.put("updateBy", r.getUpdateBy());
        return m;
    }

    public static Map<String, Object> auditView(AuditLog a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("auditId", a.getAuditId());
        m.put("operator", a.getOperator());
        m.put("action", a.getAction());
        m.put("objectType", a.getObjectType());
        m.put("objectId", a.getObjectId());
        m.put("beforeValue", JsonUtils.parseObject(a.getBeforeValue()));
        m.put("afterValue", JsonUtils.parseObject(a.getAfterValue()));
        m.put("result", a.getResult());
        m.put("errorMessage", a.getErrorMessage());
        m.put("traceId", a.getTraceId());
        m.put("operateTime", a.getOperateTime());
        return m;
    }
}
