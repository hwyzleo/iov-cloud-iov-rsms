package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RequestParseSupport;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.SimulatorGateway;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportGenerateCommand;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ReportType;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReportItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.AlarmRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformLoginHistoryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.InspectionReportItemRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ReportRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ResendRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.AlarmQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 国标检测报告「从已有数据生成」（IOV-RSMS CR-006）：
 * 只读聚合数据质量、平台联调/转发、监管事件覆盖、一致性测试项与可选模拟器自验证，
 * 写入 rsms_inspection_report + rsms_inspection_report_item 并记录 REPORT_GENERATE 审计。
 * 证据不足不得标通过（INSUFFICIENT/PENDING），不伪造、不修改原始业务数据。
 */
@Service
@RequiredArgsConstructor
public class ReportGenerationService {

    private static final String DEFAULT_STANDARD_VERSION = ReportGenerateCommand.DEFAULT_STANDARD_VERSION;
    private static final String SIMULATOR_UNAVAILABLE_MESSAGE = "模拟器数据未获取";
    private static final String SIMULATOR_DISABLED_MESSAGE = "未启用模拟平台自验证";
    private static final String SIMULATOR_AVAILABLE_MESSAGE = "模拟器数据已获取";
    private static final int TOP_N = 20;

    private static final String CATEGORY_DATA_QUALITY = "DATA_QUALITY";
    private static final String CATEGORY_PLATFORM_JOINT = "PLATFORM_JOINT";
    private static final String CATEGORY_ALARM_MONITOR = "ALARM_MONITOR";
    private static final String CATEGORY_SIMULATOR = "SIMULATOR";
    private static final String CATEGORY_CONSISTENCY = "CONSISTENCY";

    private final ReportRepository reportRepository;
    private final InspectionReportItemRepository reportItemRepository;
    private final AuditService auditService;
    private final OpsProperties opsProperties;
    private final MessageRepository messageRepository;
    private final DeliveryRepository deliveryRepository;
    private final ClientPlatformLoginHistoryRepository loginHistoryRepository;
    private final ClientPlatformStateRepository stateRepository;
    private final ResendRepository resendRepository;
    private final AlarmRepository alarmRepository;
    private final VehicleRepository vehicleRepository;
    private final SimulatorGateway simulatorGateway;

    public Map<String, Object> generate(ReportGenerateCommand command, String operator) {
        ReportGenerateCommand cmd = command == null ? new ReportGenerateCommand() : command;
        String vin = trimToNull(cmd.getVin());
        String modelCode = trimToNull(cmd.getModelCode());
        String protocolVersion = trimToNull(cmd.getProtocolVersion());
        String standardVersion = trimToNull(cmd.getStandardVersion());
        if (standardVersion == null) {
            standardVersion = DEFAULT_STANDARD_VERSION;
        }
        boolean includeSimulator = cmd.getIncludeSimulator() == null || cmd.getIncludeSimulator();

        Instant now = Instant.now();
        Instant from;
        Instant to;
        ReportGenerateCommand.TimeRange range = cmd.getTimeRange();
        if (range == null) {
            to = now;
            from = to.minus(7, ChronoUnit.DAYS);
        } else {
            Instant parsedFrom = RequestParseSupport.parseInstant(range.getFrom(), "timeRange.from");
            Instant parsedTo = RequestParseSupport.parseInstant(range.getTo(), "timeRange.to");
            if (parsedFrom == null && parsedTo == null) {
                to = now;
                from = to.minus(7, ChronoUnit.DAYS);
            } else if (parsedFrom == null) {
                to = parsedTo;
                from = to.minus(7, ChronoUnit.DAYS);
            } else if (parsedTo == null) {
                from = parsedFrom;
                to = now;
            } else {
                from = parsedFrom;
                to = parsedTo;
            }
            if (from.isAfter(to)) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "timeRange.from 不能晚于 timeRange.to");
            }
        }

        String reportId = IdGenerator.next("RPT");
        Instant generatedAtInstant = Instant.now();
        String generatedAt = generatedAtInstant.toString();

        // ---- scope：VIN/modelCode 解析（vin 比较忽略大小写，scope 保存原样 trim 值） ----
        Set<String> allowedVins = resolveAllowedVins(vin, modelCode);
        String reportModelCode = modelCode;
        if (reportModelCode == null && vin != null) {
            reportModelCode = resolveVehicleModelCode(vin);
        }
        String testObject;
        if (vin != null) {
            testObject = vin;
        } else if (modelCode != null) {
            testObject = "车型 " + modelCode;
        } else {
            testObject = "全部车辆";
        }

        // ---- 消息（按采样/接收时间落入范围，再按 scope/protocolVersion 精确过滤） ----
        List<GbMessage> messages = messageRepository.listMessagesByReportTimeRange(from, to).stream()
                .filter(m -> inAllowedVins(m.getVin(), allowedVins))
                .filter(m -> protocolVersion == null || (m.getProtocolVersion() != null
                        && m.getProtocolVersion().trim().equalsIgnoreCase(protocolVersion)))
                .collect(Collectors.toList());
        Map<String, GbMessage> messageById = new HashMap<>();
        for (GbMessage message : messages) {
            if (StringUtils.hasText(message.getMessageId())) {
                messageById.put(message.getMessageId(), message);
            }
        }
        List<String> messageIds = messages.stream()
                .map(GbMessage::getMessageId)
                .filter(StringUtils::hasText)
                .distinct()
                .collect(Collectors.toList());
        Set<String> messageIdSet = new HashSet<>(messageIds);

        long messageCount = messages.size();
        Map<String, Long> byMessageType = new HashMap<>();
        Map<String, Long> byProtocol = new HashMap<>();
        Map<String, Long> byValidation = new HashMap<>();
        long validCount = 0;
        long warningCount = 0;
        long invalidCount = 0;
        long unknownValidationCount = 0;
        long outOfOrderCount = 0;
        long lateCount = 0;
        long duplicateCount = 0;
        Set<String> messageVins = new HashSet<>();
        Set<String> invalidMessageVins = new HashSet<>();
        Set<String> orderingIssueVins = new HashSet<>();
        for (GbMessage message : messages) {
            String typeKey = normalizeKey(message.getMessageType());
            byMessageType.merge(typeKey, 1L, Long::sum);
            String protocolKey = StringUtils.hasText(message.getProtocolVersion())
                    ? message.getProtocolVersion().trim() : "UNKNOWN";
            byProtocol.merge(protocolKey, 1L, Long::sum);
            String validation = StringUtils.hasText(message.getValidationStatus())
                    ? message.getValidationStatus().trim().toUpperCase(Locale.ROOT) : "UNKNOWN";
            byValidation.merge(validation, 1L, Long::sum);
            String normalizedVin = normalizeVin(message.getVin());
            if (normalizedVin != null) {
                messageVins.add(normalizedVin);
            }
            switch (validation) {
                case "VALID" -> validCount++;
                case "WARNING" -> warningCount++;
                case "INVALID" -> {
                    invalidCount++;
                    if (normalizedVin != null) invalidMessageVins.add(normalizedVin);
                }
                default -> unknownValidationCount++;
            }
            boolean orderingIssue = false;
            if (Boolean.TRUE.equals(message.getOutOfOrderFlag())) {
                outOfOrderCount++;
                orderingIssue = true;
            }
            if (Boolean.TRUE.equals(message.getLateFlag())) {
                lateCount++;
                orderingIssue = true;
            }
            if (Boolean.TRUE.equals(message.getDuplicateFlag())) {
                duplicateCount++;
                orderingIssue = true;
            }
            if (orderingIssue && normalizedVin != null) {
                orderingIssueVins.add(normalizedVin);
            }
        }
        long orderingIssueCount = outOfOrderCount + lateCount + duplicateCount;
        long messageVehicleCount = messageVins.size();
        long totalForRatio = messageCount;

        // ---- 异常（按消息 ID 一次批量查询，只做聚合，不输出原始明细） ----
        List<MessageAnomaly> anomalies = messageIds.isEmpty()
                ? List.of()
                : messageRepository.listAnomaliesByMessageIds(messageIds).stream()
                        .filter(a -> a.getMessageId() != null && messageIdSet.contains(a.getMessageId()))
                        .collect(Collectors.toList());
        long anomalyCount = anomalies.size();
        Set<String> anomalyMessageIds = new HashSet<>();
        Map<String, Long> anomalyTypeCounts = new HashMap<>();
        Map<String, Long> fieldNameCounts = new HashMap<>();
        Set<String> anomalyVins = new HashSet<>();
        long emptyAnomalyCount = 0;
        long invalidAnomalyCount = 0;
        for (MessageAnomaly anomaly : anomalies) {
            if (StringUtils.hasText(anomaly.getMessageId())) {
                anomalyMessageIds.add(anomaly.getMessageId());
            }
            String type = normalizeKey(anomaly.getAnomalyType());
            anomalyTypeCounts.merge(type, 1L, Long::sum);
            String field = StringUtils.hasText(anomaly.getFieldName())
                    ? anomaly.getFieldName().trim() : "UNKNOWN";
            fieldNameCounts.merge(field, 1L, Long::sum);
            if (type.contains("MISSING") || type.contains("EMPTY") || type.contains("NULL")) {
                emptyAnomalyCount++;
            }
            if (type.contains("INVALID") || type.contains("OUT_OF_RANGE") || type.contains("ABNORMAL_VALUE")
                    || type.contains("TRUNCATED") || type.contains("UNSUPPORTED")) {
                invalidAnomalyCount++;
            }
            String anomalyVin = anomaly.getVin();
            if (!StringUtils.hasText(anomalyVin) && anomaly.getMessageId() != null) {
                GbMessage related = messageById.get(anomaly.getMessageId());
                if (related != null) anomalyVin = related.getVin();
            }
            String normalizedAnomalyVin = normalizeVin(anomalyVin);
            if (normalizedAnomalyVin != null && inAllowedVins(anomalyVin, allowedVins)) {
                anomalyVins.add(normalizedAnomalyVin);
            }
        }
        long anomalyFrameCount = anomalyMessageIds.size();
        long anomalyVehicleCount = anomalyVins.size();
        Set<String> invalidOrAnomalyVins = new HashSet<>(invalidMessageVins);
        invalidOrAnomalyVins.addAll(anomalyVins);
        double validRatio = ratio(validCount, totalForRatio);
        double warningRatio = ratio(warningCount, totalForRatio);
        double invalidRatio = ratio(invalidCount, totalForRatio);
        double emptyValueRate = ratio(emptyAnomalyCount, anomalyCount);
        double invalidValueRate = ratio(invalidAnomalyCount, anomalyCount);

        // ---- 投递（范围内消息为空不查） ----
        List<TargetDelivery> deliveries = messageIds.isEmpty()
                ? List.of()
                : deliveryRepository.listByMessageIds(messageIds).stream()
                        .filter(d -> d.getMessageId() != null && messageIdSet.contains(d.getMessageId()))
                        .collect(Collectors.toList());
        long deliveryCount = deliveries.size();
        Map<String, Long> deliveryByStatus = new LinkedHashMap<>();
        for (String status : List.of("PENDING", "SENDING", "SENT", "ACKED", "REJECTED", "FAILED", "UNKNOWN")) {
            deliveryByStatus.put(status, 0L);
        }
        long ackedDeliveryCount = 0;
        long failedDeliveryCount = 0;
        long rejectedDeliveryCount = 0;
        Set<String> deliveryErrorVins = new HashSet<>();
        for (TargetDelivery delivery : deliveries) {
            String status = normalizeKey(delivery.getStatus());
            deliveryByStatus.merge(status, 1L, Long::sum);
            if ("ACKED".equals(status)) {
                ackedDeliveryCount++;
            } else if ("FAILED".equals(status)) {
                failedDeliveryCount++;
            } else if ("REJECTED".equals(status)) {
                rejectedDeliveryCount++;
            }
            if ("FAILED".equals(status) || "REJECTED".equals(status)) {
                String dVin = delivery.getVin();
                if (!StringUtils.hasText(dVin) && delivery.getMessageId() != null) {
                    GbMessage related = messageById.get(delivery.getMessageId());
                    if (related != null) dVin = related.getVin();
                }
                String normalized = normalizeVin(dVin);
                if (normalized != null) deliveryErrorVins.add(normalized);
            }
        }
        long failedOrRejectedDeliveryCount = failedDeliveryCount + rejectedDeliveryCount;
        double ackRate = ratio(ackedDeliveryCount, deliveryCount);

        // ---- 平台登录/连接状态 ----
        List<ClientPlatformLoginHistory> loginHistories = loginHistoryRepository.listByLoginTimeRange(from, to);
        long loginTotal = loginHistories.size();
        long loginSuccessCount = 0;
        long loginFailureCount = 0;
        long loginUnknownCount = 0;
        for (ClientPlatformLoginHistory history : loginHistories) {
            Integer result = history.getLoginResult();
            if (result != null && result == 1) {
                loginSuccessCount++;
            } else if (result != null && result == 0) {
                loginFailureCount++;
            } else {
                loginUnknownCount++;
            }
        }
        List<ClientPlatformState> platformStates = stateRepository.listAll();
        Map<String, Long> stateByValue = new HashMap<>();
        long onlineStateCount = 0;
        for (ClientPlatformState state : platformStates) {
            String key = normalizeKey(state.getState());
            stateByValue.merge(key, 1L, Long::sum);
            if ("LOGGED_IN".equals(key)) {
                onlineStateCount++;
            }
        }
        Map<String, Long> stateDistribution = new LinkedHashMap<>(stateByValue);

        // ---- 补报任务（时间任一落入范围，全空则纳入；按 scope VIN 过滤） ----
        List<ResendTask> resendTasks = resendRepository.listAllTasks().stream()
                .filter(t -> taskInTimeRange(t, from, to))
                .filter(t -> inAllowedVins(t.getVin(), allowedVins))
                .collect(Collectors.toList());
        long resendTaskCount = resendTasks.size();
        long resendTotalCount = 0;
        long resendSuccessCount = 0;
        long resendFailedCount = 0;
        long resendSentCount = 0;
        long resendNotResendableCount = 0;
        long resendFailedTaskCount = 0;
        long resendUnfinishedTaskCount = 0;
        Set<String> resendTaskVins = new HashSet<>();
        Set<String> resendTaskErrorVins = new HashSet<>();
        for (ResendTask task : resendTasks) {
            resendTotalCount += nvl(task.getTotalCount());
            resendSuccessCount += nvl(task.getSuccessCount());
            resendFailedCount += nvl(task.getFailedCount());
            resendSentCount += nvl(task.getSentCount());
            resendNotResendableCount += nvl(task.getNotResendableCount());
            String status = normalizeKey(task.getStatus());
            boolean failed = "FAILED".equals(status) || "PARTIAL_SUCCESS".equals(status)
                    || nvl(task.getFailedCount()) > 0;
            boolean unfinished = "PENDING".equals(status) || "RUNNING".equals(status);
            if (failed) resendFailedTaskCount++;
            if (unfinished) resendUnfinishedTaskCount++;
            String normalizedVin = normalizeVin(task.getVin());
            if (normalizedVin != null) {
                resendTaskVins.add(normalizedVin);
                if (failed || unfinished || nvl(task.getNotResendableCount()) > 0) {
                    resendTaskErrorVins.add(normalizedVin);
                }
            }
        }
        long resendAbnormalTaskCount = resendFailedTaskCount + resendUnfinishedTaskCount;
        double resendSuccessRate = ratio(resendSuccessCount, resendTotalCount);

        // ---- 报警事件（occurredTime 范围 + scope VIN） ----
        AlarmQuery alarmQuery = new AlarmQuery();
        alarmQuery.setOccurStart(from);
        alarmQuery.setOccurEnd(to);
        if (allowedVins != null && allowedVins.size() == 1) {
            alarmQuery.setVin(vin != null ? vin : allowedVins.iterator().next());
        }
        List<AlarmEvent> alarms = alarmRepository.listAlarms(alarmQuery).stream()
                .filter(a -> a.getOccurredTime() != null
                        && !a.getOccurredTime().isBefore(from) && !a.getOccurredTime().isAfter(to))
                .filter(a -> inAllowedVins(a.getVin(), allowedVins))
                .collect(Collectors.toList());
        long alarmCount = alarms.size();
        long level34AlarmCount = 0;
        long ackedAlarmCount = 0;
        long unackedAlarmCount = 0;
        long beforeAfterCoveredCount = 0;
        long level34BeforeAfterCoveredCount = 0;
        long missingBeforeAfterCount = 0;
        long alarmErrorCount = 0;
        Map<String, Long> alarmByLevel = new HashMap<>();
        Set<String> alarmVins = new HashSet<>();
        Set<String> alarmErrorVins = new HashSet<>();
        for (AlarmEvent alarm : alarms) {
            String levelKey = alarm.getLevel() == null ? "UNKNOWN" : String.valueOf(alarm.getLevel());
            alarmByLevel.merge(levelKey, 1L, Long::sum);
            boolean level34 = alarm.getLevel() != null && alarm.getLevel() >= 3;
            if (level34) level34AlarmCount++;
            boolean acked = "ACKED".equalsIgnoreCase(trimToEmpty(alarm.getAckStatus()))
                    || "ACKED".equalsIgnoreCase(trimToEmpty(alarm.getDeliveryStatus()));
            if (acked) {
                ackedAlarmCount++;
            } else {
                unackedAlarmCount++;
            }
            boolean covered = StringUtils.hasText(alarm.getBeforeDataJson())
                    && StringUtils.hasText(alarm.getAfterDataJson());
            if (covered) {
                beforeAfterCoveredCount++;
                if (level34) level34BeforeAfterCoveredCount++;
            } else {
                missingBeforeAfterCount++;
            }
            boolean error = !acked || !covered;
            if (error) alarmErrorCount++;
            String normalizedVin = normalizeVin(alarm.getVin());
            if (normalizedVin != null) {
                alarmVins.add(normalizedVin);
                if (error) alarmErrorVins.add(normalizedVin);
            }
        }

        // ---- 监测窗口（与 [from,to] 有交集 + scope VIN） ----
        List<MonitoringWindow> windows = alarmRepository.listAllWindows().stream()
                .filter(w -> w.getStartTime() != null
                        && !w.getStartTime().isAfter(to)
                        && (w.getEndTime() == null || !w.getEndTime().isBefore(from)))
                .filter(w -> inAllowedVins(w.getVin(), allowedVins))
                .collect(Collectors.toList());
        long windowCount = windows.size();
        Map<String, Long> windowByKind = new HashMap<>();
        long requiredSampleTotal = 0;
        long actualSampleTotal = 0;
        long coverageSatisfiedCount = 0;
        long effectiveSatisfiedCount = 0;
        Set<String> windowVins = new HashSet<>();
        Set<String> windowErrorVins = new HashSet<>();
        for (MonitoringWindow window : windows) {
            windowByKind.merge(normalizeKey(window.getKind()), 1L, Long::sum);
            long required = nvl(window.getRequiredSampleCount());
            long actual = nvl(window.getActualSampleCount());
            requiredSampleTotal += required;
            actualSampleTotal += actual;
            boolean satisfied = Boolean.TRUE.equals(window.getCoverageSatisfied());
            boolean effective = satisfied && (window.getRequiredSampleCount() == null
                    || window.getActualSampleCount() == null || actual >= required);
            if (satisfied) coverageSatisfiedCount++;
            if (effective) effectiveSatisfiedCount++;
            String normalizedVin = normalizeVin(window.getVin());
            if (normalizedVin != null) {
                windowVins.add(normalizedVin);
                if (!effective) windowErrorVins.add(normalizedVin);
            }
        }
        long unsatisfiedWindowCount = windowCount - effectiveSatisfiedCount;
        double monitoringCoverageRate = ratio(coverageSatisfiedCount, windowCount);
        double monitoringEffectiveCoverageRate = ratio(effectiveSatisfiedCount, windowCount);

        // ---- 模拟器自验证（可选；任何异常/离线均不阻塞） ----
        Map<String, Object> simulatorEvidence = new LinkedHashMap<>();
        boolean simulatorAvailable = false;
        String simulatorMessage;
        long simulatorTotalReceived = 0;
        long simulatorValidCount = 0;
        long simulatorWarningCount = 0;
        long simulatorInvalidCount = 0;
        long simulatorFramesTotal = 0;
        long simulatorFramesRecordCount = 0;
        Map<String, Object> simulatorStatsSummary = null;
        Map<String, Object> simulatorFramesSummary = null;
        if (!includeSimulator) {
            simulatorMessage = SIMULATOR_DISABLED_MESSAGE;
            simulatorEvidence.put("included", false);
            simulatorEvidence.put("available", false);
            simulatorEvidence.put("message", SIMULATOR_DISABLED_MESSAGE);
        } else {
            SimulatorGateway.Result statsResult;
            SimulatorGateway.Result framesResult;
            try {
                statsResult = simulatorGateway.get("/stats");
            } catch (RuntimeException e) {
                statsResult = SimulatorGateway.Result.offline();
            }
            Map<String, String> framesQuery = new LinkedHashMap<>();
            framesQuery.put("pageSize", "5");
            String simulatorVin = vin;
            if (simulatorVin == null && allowedVins != null && allowedVins.size() == 1) {
                simulatorVin = allowedVins.iterator().next();
            }
            if (StringUtils.hasText(simulatorVin)) {
                framesQuery.put("vin", simulatorVin);
            }
            framesQuery.put("startTime", from.toString());
            framesQuery.put("endTime", to.toString());
            try {
                framesResult = simulatorGateway.get("/frames", framesQuery);
            } catch (RuntimeException e) {
                framesResult = SimulatorGateway.Result.offline();
            }
            boolean online = statsResult != null && statsResult.isOnline()
                    && framesResult != null && framesResult.isOnline();
            if (!online) {
                simulatorAvailable = false;
                simulatorMessage = SIMULATOR_UNAVAILABLE_MESSAGE;
                simulatorEvidence.put("included", true);
                simulatorEvidence.put("available", false);
                simulatorEvidence.put("message", SIMULATOR_UNAVAILABLE_MESSAGE);
            } else {
                Map<String, Object> statsMap = asStringKeyMap(statsResult.getData());
                Map<String, Object> framesMap = asStringKeyMap(framesResult.getData());
                simulatorTotalReceived = longValue(statsMap.get("totalReceived"), 0L);
                simulatorInvalidCount = longValue(statsMap.get("invalidCount"), 0L);
                simulatorWarningCount = longValue(statsMap.get("warningCount"), 0L);
                simulatorValidCount = longValue(statsMap.get("validCount"),
                        Math.max(0L, simulatorTotalReceived - simulatorInvalidCount - simulatorWarningCount));
                simulatorFramesTotal = longValue(framesMap.get("total"), 0L);
                simulatorFramesRecordCount = framesRecordCount(framesResult.getData(), framesMap);
                if (simulatorFramesTotal <= 0 && simulatorFramesRecordCount > 0) {
                    simulatorFramesTotal = simulatorFramesRecordCount;
                }
                simulatorStatsSummary = simulatorStatsSummary(statsMap);
                simulatorFramesSummary = new LinkedHashMap<>();
                simulatorFramesSummary.put("total", simulatorFramesTotal);
                simulatorFramesSummary.put("recordCount", simulatorFramesRecordCount);
                simulatorFramesSummary.put("records", simulatorFramesRecordCount);
                boolean hasData = simulatorTotalReceived > 0 || simulatorFramesTotal > 0
                        || simulatorFramesRecordCount > 0;
                simulatorEvidence.put("included", true);
                if (!hasData) {
                    simulatorAvailable = false;
                    simulatorMessage = SIMULATOR_UNAVAILABLE_MESSAGE;
                    simulatorEvidence.put("available", false);
                    simulatorEvidence.put("message", SIMULATOR_UNAVAILABLE_MESSAGE);
                } else {
                    simulatorAvailable = true;
                    simulatorMessage = SIMULATOR_AVAILABLE_MESSAGE;
                    simulatorEvidence.put("available", true);
                    simulatorEvidence.put("message", SIMULATOR_AVAILABLE_MESSAGE);
                }
                simulatorEvidence.put("stats", simulatorStatsSummary);
                simulatorEvidence.put("frames", simulatorFramesSummary);
            }
        }

        // ---- 一致性测试项 ----
        long loginCount = countByType(messages, "LOGIN");
        long logoutCount = countByType(messages, "LOGOUT");
        long realtimeCount = countByType(messages, "REALTIME");
        long resendMessageCount = countByType(messages, "RESEND");
        long realtimeInvalidCount = countByTypeAndValidation(messages, "REALTIME", "INVALID");
        long resendInvalidCount = countByTypeAndValidation(messages, "RESEND", "INVALID");
        long realtimeAnomalyFrames = anomalyMessageIds.stream()
                .map(messageById::get)
                .filter(m -> m != null && "REALTIME".equalsIgnoreCase(trimToEmpty(m.getMessageType())))
                .count();

        List<CaseResult> cases = new ArrayList<>();
        cases.add(buildVehicleLoginLogoutCase(loginCount, logoutCount));
        cases.add(buildRealtimeCase(realtimeCount, realtimeInvalidCount, realtimeAnomalyFrames));
        cases.add(buildDataResendCase(resendMessageCount, resendInvalidCount, resendTaskCount,
                resendAbnormalTaskCount));
        cases.add(buildFaultAlarmCase(level34AlarmCount, level34BeforeAfterCoveredCount));
        cases.add(buildAlarmResendCase(alarmCount, ackedAlarmCount));
        cases.add(buildMonitoringCase(windowCount, effectiveSatisfiedCount, coverageSatisfiedCount));
        cases.add(buildPlatformLoginCase(loginSuccessCount, loginFailureCount));
        cases.add(buildPlatformForwardCase(deliveryCount, ackedDeliveryCount, ackRate));
        if (includeSimulator) {
            cases.add(buildSimulatorCase(simulatorAvailable, simulatorMessage, simulatorTotalReceived,
                    simulatorValidCount, simulatorWarningCount, simulatorInvalidCount, simulatorFramesTotal));
        }

        long passCount = cases.stream().filter(c -> "PASS".equals(c.status)).count();
        long partialCount = cases.stream().filter(c -> "PARTIAL".equals(c.status)).count();
        long insufficientCount = cases.stream().filter(c -> "INSUFFICIENT".equals(c.status)).count();

        // ---- 报告 result 判定 ----
        boolean anyInsufficient = insufficientCount > 0;
        boolean anyPartial = partialCount > 0;
        boolean hasInvalidMessage = invalidCount > 0;
        boolean hasWarningMessage = warningCount > 0;
        boolean hasAnomaly = anomalyCount > 0 || anomalyFrameCount > 0;
        boolean hasOrderingIssue = orderingIssueCount > 0;
        boolean hasFailedDelivery = failedOrRejectedDeliveryCount > 0;
        boolean hasFailedLogin = loginFailureCount > 0;
        boolean hasFailedResendTask = resendAbnormalTaskCount > 0;
        boolean simulatorAbnormal = includeSimulator && simulatorAvailable
                && (simulatorWarningCount > 0 || simulatorInvalidCount > 0);
        String result;
        if (anyInsufficient) {
            result = "PENDING";
        } else if (anyPartial || hasInvalidMessage || hasWarningMessage || hasAnomaly || hasOrderingIssue
                || hasFailedDelivery || hasFailedLogin || hasFailedResendTask || simulatorAbnormal) {
            result = "PARTIAL";
        } else {
            result = "PASS";
        }

        // ---- defects（JSON 数组：每项异常/失败/不足/模拟器未获取可解释原因） ----
        List<Map<String, Object>> defects = new ArrayList<>();
        if (invalidCount > 0) {
            addDefect(defects, "INVALID_MESSAGE", "存在 INVALID 消息 " + invalidCount + " 条", null);
        }
        if (warningCount > 0) {
            addDefect(defects, "WARNING_MESSAGE", "存在 WARNING 消息 " + warningCount + " 条", null);
        }
        if (anomalyCount > 0 || anomalyFrameCount > 0) {
            addDefect(defects, "FIELD_ANOMALY", "存在字段异常 " + anomalyCount
                    + " 项，异常值帧 " + anomalyFrameCount + " 帧", null);
        }
        if (orderingIssueCount > 0) {
            addDefect(defects, "ORDERING_ISSUE", "存在乱序/迟到/重复消息 " + orderingIssueCount
                    + " 条（乱序=" + outOfOrderCount + ", 迟到=" + lateCount + ", 重复=" + duplicateCount + "）", null);
        }
        if (failedOrRejectedDeliveryCount > 0) {
            addDefect(defects, "DELIVERY_FAILED", "投递失败/拒绝 " + failedOrRejectedDeliveryCount
                    + " 条（FAILED=" + failedDeliveryCount + ", REJECTED=" + rejectedDeliveryCount + "）", null);
        }
        if (loginFailureCount > 0) {
            addDefect(defects, "PLATFORM_LOGIN_FAILED", "平台登录失败 " + loginFailureCount + " 次", null);
        }
        if (resendAbnormalTaskCount > 0) {
            addDefect(defects, "RESEND_TASK_FAILED", "补报任务失败/未完成 " + resendAbnormalTaskCount
                    + " 个（失败=" + resendFailedTaskCount + ", 未完成=" + resendUnfinishedTaskCount + "）", null);
        }
        if (resendNotResendableCount > 0) {
            addDefect(defects, "RESEND_NOT_RESENDABLE", "超期不可补 " + resendNotResendableCount + " 条", null);
        }
        if (unackedAlarmCount > 0) {
            addDefect(defects, "ALARM_UNACKED", "报警未确认 " + unackedAlarmCount + " 条", null);
        }
        if (missingBeforeAfterCount > 0) {
            addDefect(defects, "ALARM_MISSING_DATA", "报警缺少前后数据 " + missingBeforeAfterCount + " 条", null);
        }
        if (unsatisfiedWindowCount > 0) {
            addDefect(defects, "MONITORING_COVERAGE_UNSATISFIED", "监测窗口采样覆盖不满足 "
                    + unsatisfiedWindowCount + " 个", null);
        }
        if (includeSimulator) {
            if (!simulatorAvailable) {
                addDefect(defects, "SIMULATOR_UNAVAILABLE", SIMULATOR_UNAVAILABLE_MESSAGE,
                        "SIMULATOR_SELF_CHECK");
            } else if (simulatorInvalidCount > 0 || simulatorWarningCount > 0) {
                addDefect(defects, "SIMULATOR_ABNORMAL", "模拟器自验证存在异常（invalid="
                        + simulatorInvalidCount + ", warning=" + simulatorWarningCount + "）",
                        "SIMULATOR_SELF_CHECK");
            }
        }
        for (CaseResult c : cases) {
            if (!"PASS".equals(c.status)) {
                addDefect(defects, c.code + "_" + c.status,
                        c.name + ": " + c.status + " - " + c.description, c.code);
            }
        }

        // ---- scope / evidence / cases / environment JSON ----
        long scopeVehicleCount = observedVehicleCount(messageVins, alarmVins, windowVins, resendTaskVins);
        Map<String, Object> timeRangeMap = new LinkedHashMap<>();
        timeRangeMap.put("from", from.toString());
        timeRangeMap.put("to", to.toString());
        Map<String, Object> scopeMap = new LinkedHashMap<>();
        scopeMap.put("vin", vin);
        scopeMap.put("modelCode", reportModelCode);
        scopeMap.put("protocolVersion", protocolVersion);
        scopeMap.put("includeSimulator", includeSimulator);
        scopeMap.put("timeRange", timeRangeMap);
        scopeMap.put("vehicleCount", scopeVehicleCount);

        Map<String, Object> dataQuality = new LinkedHashMap<>();
        dataQuality.put("messageCount", messageCount);
        dataQuality.put("byMessageType", new LinkedHashMap<>(byMessageType));
        dataQuality.put("byProtocol", new LinkedHashMap<>(byProtocol));
        dataQuality.put("byValidation", new LinkedHashMap<>(byValidation));
        dataQuality.put("validCount", validCount);
        dataQuality.put("warningCount", warningCount);
        dataQuality.put("invalidCount", invalidCount);
        dataQuality.put("unknownValidationCount", unknownValidationCount);
        dataQuality.put("validRatio", validRatio);
        dataQuality.put("warningRatio", warningRatio);
        dataQuality.put("invalidRatio", invalidRatio);
        dataQuality.put("outOfOrderCount", outOfOrderCount);
        dataQuality.put("lateCount", lateCount);
        dataQuality.put("duplicateCount", duplicateCount);
        dataQuality.put("orderingIssueCount", orderingIssueCount);
        dataQuality.put("anomalyCount", anomalyCount);
        dataQuality.put("anomalyFrameCount", anomalyFrameCount);
        dataQuality.put("anomalyVehicleCount", anomalyVehicleCount);
        dataQuality.put("byAnomalyType", topN(anomalyTypeCounts, TOP_N));
        dataQuality.put("byFieldName", topN(fieldNameCounts, TOP_N));
        dataQuality.put("emptyValueRate", emptyValueRate);
        dataQuality.put("invalidValueRate", invalidValueRate);
        dataQuality.put("rateBasis", "ANOMALY_TYPE");
        dataQuality.put("vehicleCount", messageVehicleCount);
        dataQuality.put("errorVehicleCount", invalidOrAnomalyVins.size());

        Map<String, Object> loginMap = new LinkedHashMap<>();
        loginMap.put("total", loginTotal);
        loginMap.put("successCount", loginSuccessCount);
        loginMap.put("failureCount", loginFailureCount);
        loginMap.put("unknownCount", loginUnknownCount);
        Map<String, Object> stateMap = new LinkedHashMap<>();
        stateMap.put("totalStates", platformStates.size());
        stateMap.put("onlineCount", onlineStateCount);
        stateMap.put("byState", stateDistribution);
        Map<String, Object> deliveryMap = new LinkedHashMap<>();
        deliveryMap.put("total", deliveryCount);
        deliveryMap.put("byStatus", deliveryByStatus);
        deliveryMap.put("ackedCount", ackedDeliveryCount);
        deliveryMap.put("ackRate", ackRate);
        deliveryMap.put("failedCount", failedDeliveryCount);
        deliveryMap.put("rejectedCount", rejectedDeliveryCount);
        deliveryMap.put("failedOrRejectedCount", failedOrRejectedDeliveryCount);
        Map<String, Object> resendMap = new LinkedHashMap<>();
        resendMap.put("taskCount", resendTaskCount);
        resendMap.put("totalCount", resendTotalCount);
        resendMap.put("successCount", resendSuccessCount);
        resendMap.put("failedCount", resendFailedCount);
        resendMap.put("sentCount", resendSentCount);
        resendMap.put("notResendableCount", resendNotResendableCount);
        resendMap.put("successRate", resendSuccessRate);
        resendMap.put("failedTaskCount", resendFailedTaskCount);
        resendMap.put("unfinishedTaskCount", resendUnfinishedTaskCount);
        resendMap.put("abnormalTaskCount", resendAbnormalTaskCount);
        Map<String, Object> platformJoint = new LinkedHashMap<>();
        platformJoint.put("login", loginMap);
        platformJoint.put("state", stateMap);
        platformJoint.put("delivery", deliveryMap);
        platformJoint.put("resend", resendMap);

        Map<String, Object> alarmMap = new LinkedHashMap<>();
        alarmMap.put("total", alarmCount);
        alarmMap.put("level34Count", level34AlarmCount);
        alarmMap.put("ackedCount", ackedAlarmCount);
        alarmMap.put("unackedCount", unackedAlarmCount);
        alarmMap.put("beforeAfterCoveredCount", beforeAfterCoveredCount);
        alarmMap.put("level34BeforeAfterCoveredCount", level34BeforeAfterCoveredCount);
        alarmMap.put("missingBeforeAfterCount", missingBeforeAfterCount);
        alarmMap.put("errorCount", alarmErrorCount);
        alarmMap.put("byLevel", new LinkedHashMap<>(alarmByLevel));
        Map<String, Object> monitoringMap = new LinkedHashMap<>();
        monitoringMap.put("windowCount", windowCount);
        monitoringMap.put("byKind", new LinkedHashMap<>(windowByKind));
        monitoringMap.put("requiredSampleTotal", requiredSampleTotal);
        monitoringMap.put("actualSampleTotal", actualSampleTotal);
        monitoringMap.put("coverageSatisfiedCount", coverageSatisfiedCount);
        monitoringMap.put("coverageRate", monitoringCoverageRate);
        monitoringMap.put("effectiveSatisfiedCount", effectiveSatisfiedCount);
        monitoringMap.put("effectiveCoverageRate", monitoringEffectiveCoverageRate);
        monitoringMap.put("unsatisfiedCount", unsatisfiedWindowCount);
        Map<String, Object> regulatoryEvents = new LinkedHashMap<>();
        regulatoryEvents.put("alarm", alarmMap);
        regulatoryEvents.put("monitoring", monitoringMap);
        regulatoryEvents.put("resendMessageCount", resendMessageCount);

        Map<String, Object> consistencyEvidence = new LinkedHashMap<>();
        consistencyEvidence.put("result", result);
        Map<String, Object> caseCounts = new LinkedHashMap<>();
        caseCounts.put("PASS", passCount);
        caseCounts.put("PARTIAL", partialCount);
        caseCounts.put("INSUFFICIENT", insufficientCount);
        consistencyEvidence.put("counts", caseCounts);
        List<Map<String, Object>> caseSummaries = new ArrayList<>();
        for (CaseResult c : cases) {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("code", c.code);
            summary.put("name", c.name);
            summary.put("status", c.status);
            summary.put("description", c.description);
            caseSummaries.add(summary);
        }
        consistencyEvidence.put("cases", caseSummaries);

        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("scope", scopeMap);
        evidence.put("generatedAt", generatedAt);
        evidence.put("dataQuality", dataQuality);
        evidence.put("platformJoint", platformJoint);
        evidence.put("regulatoryEvents", regulatoryEvents);
        evidence.put("simulator", simulatorEvidence);
        evidence.put("consistency", consistencyEvidence);

        Map<String, Object> casesPayload = new LinkedHashMap<>();
        casesPayload.put("generatedAt", generatedAt);
        List<Map<String, Object>> caseMaps = new ArrayList<>();
        for (CaseResult c : cases) {
            Map<String, Object> caseMap = new LinkedHashMap<>();
            caseMap.put("code", c.code);
            caseMap.put("name", c.name);
            caseMap.put("status", c.status);
            caseMap.put("description", c.description);
            caseMap.put("evidence", c.evidence);
            caseMaps.add(caseMap);
        }
        casesPayload.put("cases", caseMaps);

        Map<String, Object> environment = new LinkedHashMap<>();
        environment.put("generatedAt", generatedAt);
        environment.put("source", "EXISTING_DATA");
        environment.put("standardVersion", standardVersion);
        environment.put("scope", scopeMap);

        // ---- items ----
        List<InspectionReportItem> items = new ArrayList<>();
        String messageTotalDesc = "消息总数=" + messageCount + "，VALID=" + validCount
                + "，WARNING=" + warningCount + "，INVALID=" + invalidCount
                + "（VALID=" + percent(validRatio) + ", WARNING=" + percent(warningRatio)
                + ", INVALID=" + percent(invalidRatio) + "）"
                + (messageCount == 0 ? "，证据不足" : "");
        items.add(item(reportId, CATEGORY_DATA_QUALITY, "MESSAGE_TOTAL", null,
                messageCount, invalidCount, messageVehicleCount, invalidOrAnomalyVins.size(),
                messageTotalDesc, operator, generatedAtInstant));
        String anomalyDesc = anomalyCount == 0
                ? "未发现字段异常" + (messageCount == 0 ? "（范围内无消息，证据不足）" : "")
                : "异常记录=" + anomalyCount + "，异常值帧=" + anomalyFrameCount
                + "，异常车辆=" + anomalyVehicleCount + "，Top类型=" + topN(anomalyTypeCounts, 5);
        items.add(item(reportId, CATEGORY_DATA_QUALITY, "FIELD_ANOMALY", null,
                anomalyCount, anomalyFrameCount, messageVehicleCount, anomalyVehicleCount,
                anomalyDesc, operator, generatedAtInstant));
        String orderingDesc = "乱序=" + outOfOrderCount + "，迟到=" + lateCount + "，重复=" + duplicateCount
                + (messageCount == 0 ? "（范围内无消息，证据不足）" : "");
        items.add(item(reportId, CATEGORY_DATA_QUALITY, "ORDERING", null,
                messageCount, orderingIssueCount, messageVehicleCount, orderingIssueVins.size(),
                orderingDesc, operator, generatedAtInstant));

        String deliveryDesc = deliveryCount == 0
                ? "范围内无投递记录，证据不足"
                : "投递=" + deliveryCount + "，状态分布=" + deliveryByStatus
                + "，ACK率=" + ackRate;
        items.add(item(reportId, CATEGORY_PLATFORM_JOINT, "FORWARD_DELIVERY", null,
                deliveryCount, failedOrRejectedDeliveryCount, messageVehicleCount, deliveryErrorVins.size(),
                deliveryDesc, operator, generatedAtInstant));
        String loginDesc = loginTotal == 0
                ? "范围内无平台登录历史，证据不足"
                : "登录成功=" + loginSuccessCount + "，失败=" + loginFailureCount
                + "，当前在线=" + onlineStateCount;
        items.add(item(reportId, CATEGORY_PLATFORM_JOINT, "PLATFORM_LOGIN", null,
                loginTotal, loginFailureCount, 0, 0, loginDesc, operator, generatedAtInstant));
        long resendItemTotal = resendTotalCount > 0 ? resendTotalCount : resendTaskCount;
        long resendItemError = Math.max(resendFailedCount, resendFailedTaskCount) + resendNotResendableCount;
        String resendDesc = resendTaskCount == 0
                ? "范围内无补报任务，证据不足"
                : "任务数=" + resendTaskCount + "，总条数=" + resendTotalCount
                + "，成功=" + resendSuccessCount + "，失败=" + resendFailedCount
                + "，已发送=" + resendSentCount + "，不可补=" + resendNotResendableCount
                + "，成功率=" + resendSuccessRate;
        items.add(item(reportId, CATEGORY_PLATFORM_JOINT, "RESEND_TASK", null,
                resendItemTotal, resendItemError, resendTaskVins.size(), resendTaskErrorVins.size(),
                resendDesc, operator, generatedAtInstant));

        String alarmDesc = alarmCount == 0
                ? "范围内无报警事件，证据不足"
                : "报警=" + alarmCount + "，3/4级=" + level34AlarmCount
                + "，已确认=" + ackedAlarmCount + "，前后数据覆盖=" + beforeAfterCoveredCount
                + "，未确认=" + unackedAlarmCount + "，缺前后数据=" + missingBeforeAfterCount;
        items.add(item(reportId, CATEGORY_ALARM_MONITOR, "ALARM_EVENT", null,
                alarmCount, alarmErrorCount, alarmVins.size(), alarmErrorVins.size(),
                alarmDesc, operator, generatedAtInstant));
        String monitoringDesc = windowCount == 0
                ? "范围内无监测窗口，证据不足"
                : "窗口=" + windowCount + "，覆盖满足=" + coverageSatisfiedCount
                + "，覆盖率=" + monitoringCoverageRate + "，required=" + requiredSampleTotal
                + "，actual=" + actualSampleTotal + "，0x03补发=" + resendMessageCount;
        items.add(item(reportId, CATEGORY_ALARM_MONITOR, "MONITORING", null,
                windowCount, unsatisfiedWindowCount, windowVins.size(), windowErrorVins.size(),
                monitoringDesc, operator, generatedAtInstant));

        if (includeSimulator) {
            long simulatorItemTotal = Math.max(simulatorTotalReceived, simulatorFramesTotal);
            String simulatorItemDesc = !simulatorAvailable
                    ? SIMULATOR_UNAVAILABLE_MESSAGE
                    : "模拟器在线，接收=" + simulatorTotalReceived + "，VALID=" + simulatorValidCount
                    + "，WARNING=" + simulatorWarningCount + "，INVALID=" + simulatorInvalidCount
                    + "，帧=" + simulatorFramesTotal;
            items.add(item(reportId, CATEGORY_SIMULATOR, "SELF_CHECK", null,
                    simulatorItemTotal, simulatorInvalidCount, 0, 0,
                    simulatorItemDesc, operator, generatedAtInstant));
        }

        for (CaseResult c : cases) {
            boolean pass = "PASS".equals(c.status);
            items.add(item(reportId, CATEGORY_CONSISTENCY, "CASE", c.code,
                    1L, pass ? 0L : 1L, scopeVehicleCount, pass ? 0L : scopeVehicleCount,
                    c.name + ": " + c.status + " - " + c.description, operator, generatedAtInstant));
        }

        // ---- 落库报告 + items + 审计 ----
        InspectionReport report = InspectionReport.builder()
                .reportId(reportId)
                .standardVersion(standardVersion)
                .testObject(testObject)
                .modelCode(reportModelCode)
                .environment(JsonUtils.toJson(environment))
                .cases(JsonUtils.toJson(casesPayload))
                .result(result)
                .evidence(JsonUtils.toJson(evidence))
                .defects(JsonUtils.toJson(defects))
                .reportFile(null)
                .reportType(ReportType.INTERNAL.name())
                .deleted(false)
                .createTime(generatedAtInstant)
                .updateTime(generatedAtInstant)
                .createBy(operator)
                .updateBy(operator)
                .build();
        reportRepository.insert(report);
        for (InspectionReportItem item : items) {
            reportItemRepository.insert(item);
        }

        Map<String, Object> auditParams = new LinkedHashMap<>();
        auditParams.put("vin", vin);
        auditParams.put("modelCode", modelCode);
        auditParams.put("protocolVersion", protocolVersion);
        auditParams.put("includeSimulator", includeSimulator);
        auditParams.put("timeRange", timeRangeMap);
        Map<String, Object> auditPayload = new LinkedHashMap<>();
        auditPayload.put("reportId", reportId);
        auditPayload.put("result", result);
        auditPayload.put("scope", scopeMap);
        auditPayload.put("params", auditParams);
        auditPayload.put("messageCount", messageCount);
        auditPayload.put("anomalyCount", anomalyCount);
        auditPayload.put("itemCount", items.size());
        auditService.success(operator, "REPORT_GENERATE", "REPORT", reportId, null, auditPayload);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("reportId", reportId);
        summary.put("result", result);
        summary.put("standardVersion", standardVersion);
        summary.put("testObject", testObject);
        summary.put("messageCount", messageCount);
        summary.put("anomalyCount", anomalyCount);
        summary.put("alarmCount", alarmCount);
        summary.put("deliveryCount", deliveryCount);
        summary.put("caseStatus", caseCounts);
        summary.put("simulatorAvailable", simulatorAvailable);
        summary.put("simulatorMessage", simulatorMessage);
        summary.put("generatedAt", generatedAt);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("reportId", reportId);
        response.put("result", result);
        response.put("summary", summary);
        return response;
    }

    // ======================= 判定与装配辅助 =======================

    private CaseResult buildVehicleLoginLogoutCase(long loginCount, long logoutCount) {
        String status;
        String description;
        if (loginCount > 0 && logoutCount > 0) {
            status = "PASS";
            description = "范围内 LOGIN=" + loginCount + "，LOGOUT=" + logoutCount;
        } else if (loginCount > 0 || logoutCount > 0) {
            status = "PARTIAL";
            description = "仅存在 " + (loginCount > 0 ? "LOGIN=" + loginCount : "LOGOUT=" + logoutCount)
                    + "，缺少" + (loginCount > 0 ? " LOGOUT" : " LOGIN");
        } else {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无 LOGIN/LOGOUT 消息";
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("loginCount", loginCount);
        evidence.put("logoutCount", logoutCount);
        return new CaseResult("VEHICLE_LOGIN_LOGOUT", "车辆登入/登出", status, description, evidence);
    }

    private CaseResult buildRealtimeCase(long realtimeCount, long invalidCount, long anomalyFrames) {
        String status;
        String description;
        if (realtimeCount <= 0) {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无 REALTIME 消息";
        } else if (invalidCount == 0 && anomalyFrames == 0) {
            status = "PASS";
            description = "REALTIME=" + realtimeCount + "，无 INVALID/异常帧";
        } else {
            status = "PARTIAL";
            description = "REALTIME=" + realtimeCount + "，INVALID=" + invalidCount
                    + "，异常帧=" + anomalyFrames;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("realtimeCount", realtimeCount);
        evidence.put("invalidCount", invalidCount);
        evidence.put("anomalyFrameCount", anomalyFrames);
        return new CaseResult("REALTIME_REPORT", "实时信息上报", status, description, evidence);
    }

    private CaseResult buildDataResendCase(long resendMessageCount, long resendInvalidCount,
                                           long resendTaskCount, long abnormalTaskCount) {
        String status;
        String description;
        if (resendMessageCount > 0 && resendInvalidCount == 0 && abnormalTaskCount == 0) {
            status = "PASS";
            description = "RESEND=" + resendMessageCount + "，无 INVALID 且无失败/未完成补报任务";
        } else if (resendMessageCount > 0 || resendTaskCount > 0) {
            status = "PARTIAL";
            description = "RESEND=" + resendMessageCount + "，RESEND INVALID=" + resendInvalidCount
                    + "，补报任务=" + resendTaskCount + "，失败/未完成任务=" + abnormalTaskCount;
        } else {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无 RESEND 消息及补报任务";
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("resendMessageCount", resendMessageCount);
        evidence.put("resendInvalidCount", resendInvalidCount);
        evidence.put("resendTaskCount", resendTaskCount);
        evidence.put("failedOrUnfinishedTaskCount", abnormalTaskCount);
        return new CaseResult("DATA_RESEND", "数据补发", status, description, evidence);
    }

    private CaseResult buildFaultAlarmCase(long level34Count, long level34Covered) {
        String status;
        String description;
        if (level34Count <= 0) {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无 3/4 级报警";
        } else if (level34Covered == level34Count) {
            status = "PASS";
            description = "3/4 级报警=" + level34Count + "，前后数据覆盖=" + level34Covered;
        } else {
            status = "PARTIAL";
            description = "3/4 级报警=" + level34Count + "，前后数据覆盖=" + level34Covered;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("level34AlarmCount", level34Count);
        evidence.put("level34BeforeAfterCoveredCount", level34Covered);
        return new CaseResult("FAULT_ALARM", "故障报警", status, description, evidence);
    }

    private CaseResult buildAlarmResendCase(long alarmCount, long ackedCount) {
        String status;
        String description;
        if (alarmCount <= 0) {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无报警事件";
        } else if (ackedCount == alarmCount) {
            status = "PASS";
            description = "报警=" + alarmCount + "，已确认=" + ackedCount;
        } else {
            status = "PARTIAL";
            description = "报警=" + alarmCount + "，已确认=" + ackedCount;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("alarmCount", alarmCount);
        evidence.put("ackedCount", ackedCount);
        return new CaseResult("ALARM_RESEND", "报警转发/补发确认", status, description, evidence);
    }

    private CaseResult buildMonitoringCase(long windowCount, long effectiveSatisfied, long coverageSatisfied) {
        String status;
        String description;
        if (windowCount <= 0) {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无监测窗口";
        } else if (effectiveSatisfied == windowCount) {
            status = "PASS";
            description = "监测窗口=" + windowCount + "，覆盖满足=" + effectiveSatisfied;
        } else {
            status = "PARTIAL";
            description = "监测窗口=" + windowCount + "，覆盖满足=" + coverageSatisfied
                    + "，有效满足=" + effectiveSatisfied;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("windowCount", windowCount);
        evidence.put("coverageSatisfiedCount", coverageSatisfied);
        evidence.put("effectiveSatisfiedCount", effectiveSatisfied);
        return new CaseResult("POWER_DOWN_MONITORING", "下电/报警监测", status, description, evidence);
    }

    private CaseResult buildPlatformLoginCase(long successCount, long failureCount) {
        String status;
        String description;
        if (successCount > 0 && failureCount == 0) {
            status = "PASS";
            description = "平台登录成功=" + successCount + "，失败=0";
        } else if (successCount > 0) {
            status = "PARTIAL";
            description = "平台登录成功=" + successCount + "，失败=" + failureCount;
        } else {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无成功平台登录（失败=" + failureCount + "）";
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("loginSuccessCount", successCount);
        evidence.put("loginFailureCount", failureCount);
        return new CaseResult("PLATFORM_LOGIN_LOGOUT", "平台登入/登出", status, description, evidence);
    }

    private CaseResult buildPlatformForwardCase(long deliveryCount, long ackedCount, double ackRate) {
        String status;
        String description;
        if (deliveryCount <= 0) {
            status = "INSUFFICIENT";
            description = "证据不足：范围内无投递记录";
        } else if (ackedCount == deliveryCount) {
            status = "PASS";
            description = "投递=" + deliveryCount + "，全部 ACKED，ACK率=" + ackRate;
        } else {
            status = "PARTIAL";
            description = "投递=" + deliveryCount + "，ACKED=" + ackedCount + "，ACK率=" + ackRate;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("deliveryCount", deliveryCount);
        evidence.put("ackedCount", ackedCount);
        evidence.put("ackRate", ackRate);
        return new CaseResult("PLATFORM_FORWARD", "平台联调转发", status, description, evidence);
    }

    private CaseResult buildSimulatorCase(boolean available, String message, long totalReceived,
                                          long validCount, long warningCount, long invalidCount,
                                          long framesTotal) {
        String status;
        String description;
        if (!available) {
            status = "INSUFFICIENT";
            description = "证据不足：" + SIMULATOR_UNAVAILABLE_MESSAGE;
        } else if (invalidCount == 0 && warningCount == 0) {
            status = "PASS";
            description = "模拟器在线，接收=" + totalReceived + "，VALID=" + validCount
                    + "，invalid=0，warning=0，帧=" + framesTotal;
        } else {
            status = "PARTIAL";
            description = "模拟器在线，invalid=" + invalidCount + "，warning=" + warningCount;
        }
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("available", available);
        evidence.put("message", message);
        evidence.put("totalReceived", totalReceived);
        evidence.put("validCount", validCount);
        evidence.put("warningCount", warningCount);
        evidence.put("invalidCount", invalidCount);
        evidence.put("framesTotal", framesTotal);
        return new CaseResult("SIMULATOR_SELF_CHECK", "模拟平台自验证", status, description, evidence);
    }

    private void addDefect(List<Map<String, Object>> defects, String code, String message, String caseCode) {
        Map<String, Object> defect = new LinkedHashMap<>();
        defect.put("code", code);
        defect.put("message", message);
        if (caseCode != null) {
            defect.put("caseCode", caseCode);
        }
        defects.add(defect);
    }

    private InspectionReportItem item(String reportId, String category, String itemType, String itemCode,
                                      long totalDataCount, long errorDataCount,
                                      long totalVehicleCount, long errorVehicleCount,
                                      String description, String operator, Instant now) {
        return InspectionReportItem.builder()
                .reportId(reportId)
                .itemCategory(category)
                .itemType(itemType)
                .itemCode(itemCode)
                .totalDataCount(intCount(totalDataCount))
                .errorDataCount(intCount(errorDataCount))
                .totalVehicleCount(intCount(totalVehicleCount))
                .errorVehicleCount(intCount(errorVehicleCount))
                .description(description)
                .rowVersion(1)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .rowValid(true)
                .build();
    }

    private Set<String> resolveAllowedVins(String vin, String modelCode) {
        Set<String> allowed = null;
        if (vin != null) {
            allowed = new HashSet<>();
            allowed.add(normalizeVin(vin));
        }
        if (modelCode != null) {
            VehicleQuery query = new VehicleQuery();
            query.setModelCode(modelCode);
            Set<String> modelVins = vehicleRepository.listVehicles(query).stream()
                    .map(VehicleAccess::getVin)
                    .map(this::normalizeVin)
                    .filter(v -> v != null)
                    .collect(Collectors.toSet());
            if (allowed == null) {
                allowed = modelVins;
            } else {
                allowed.retainAll(modelVins);
            }
        }
        return allowed;
    }

    private String resolveVehicleModelCode(String vin) {
        VehicleAccess exact = vehicleRepository.findByVin(vin).orElse(null);
        if (exact != null && StringUtils.hasText(exact.getModelCode())) {
            return exact.getModelCode().trim();
        }
        VehicleQuery query = new VehicleQuery();
        query.setVin(vin);
        for (VehicleAccess vehicle : vehicleRepository.listVehicles(query)) {
            if (vehicle.getVin() != null && vehicle.getVin().equalsIgnoreCase(vin)
                    && StringUtils.hasText(vehicle.getModelCode())) {
                return vehicle.getModelCode().trim();
            }
        }
        return null;
    }

    private boolean inAllowedVins(String candidate, Set<String> allowedVins) {
        if (allowedVins == null) {
            return true;
        }
        String normalized = normalizeVin(candidate);
        return normalized != null && allowedVins.contains(normalized);
    }

    private boolean taskInTimeRange(ResendTask task, Instant from, Instant to) {
        Instant createdAt = task.getCreatedAt();
        Instant startTime = task.getStartTime();
        Instant createTime = task.getCreateTime();
        if (createdAt == null && startTime == null && createTime == null) {
            return true;
        }
        return inRange(createdAt, from, to) || inRange(startTime, from, to) || inRange(createTime, from, to);
    }

    private boolean inRange(Instant value, Instant from, Instant to) {
        if (value == null) {
            return false;
        }
        if (from != null && value.isBefore(from)) {
            return false;
        }
        return to == null || !value.isAfter(to);
    }

    private long countByType(List<GbMessage> messages, String type) {
        return messages.stream()
                .filter(m -> m.getMessageType() != null && m.getMessageType().trim().equalsIgnoreCase(type))
                .count();
    }

    private long countByTypeAndValidation(List<GbMessage> messages, String type, String validation) {
        return messages.stream()
                .filter(m -> m.getMessageType() != null && m.getMessageType().trim().equalsIgnoreCase(type))
                .filter(m -> m.getValidationStatus() != null
                        && m.getValidationStatus().trim().equalsIgnoreCase(validation))
                .count();
    }

    private long observedVehicleCount(Set<String> messageVins, Set<String> alarmVins,
                                      Set<String> windowVins, Set<String> taskVins) {
        Set<String> all = new HashSet<>();
        all.addAll(messageVins);
        all.addAll(alarmVins);
        all.addAll(windowVins);
        all.addAll(taskVins);
        return all.size();
    }

    private Map<String, Object> simulatorStatsSummary(Map<String, Object> statsMap) {
        long totalReceived = longValue(statsMap.get("totalReceived"), 0L);
        long invalid = longValue(statsMap.get("invalidCount"), 0L);
        long warning = longValue(statsMap.get("warningCount"), 0L);
        long valid = longValue(statsMap.get("validCount"),
                Math.max(0L, totalReceived - invalid - warning));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalReceived", totalReceived);
        summary.put("validCount", valid);
        summary.put("warningCount", warning);
        summary.put("invalidCount", invalid);
        summary.put("abnormalRate", doubleValue(statsMap.get("abnormalRate")));
        summary.put("emptyRate", doubleValue(statsMap.get("emptyRate")));
        summary.put("emptyVinCount", longValue(statsMap.get("emptyVinCount"), 0L));
        summary.put("abnormalValueFrames", longValue(statsMap.get("abnormalValueFrames"), 0L));
        summary.put("samplePeriodOrDuplicateIssues",
                longValue(statsMap.get("samplePeriodOrDuplicateIssues"), 0L));
        summary.put("sessionCount", longValue(statsMap.get("sessionCount"), 0L));
        summary.put("loggedInSessionCount", longValue(statsMap.get("loggedInSessionCount"), 0L));
        summary.put("logoutSessionCount", longValue(statsMap.get("logoutSessionCount"), 0L));
        return summary;
    }

    private long framesRecordCount(Object data, Map<String, Object> framesMap) {
        if (data instanceof List<?> list) {
            return list.size();
        }
        Object records = framesMap.get("records");
        if (records instanceof Collection<?> collection) {
            return collection.size();
        }
        if (records instanceof Number number) {
            return number.longValue();
        }
        return 0L;
    }

    private Map<String, Object> asStringKeyMap(Object data) {
        if (!(data instanceof Map<?, ?> map)) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private long longValue(Object value, long fallback) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value).trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private double doubleValue(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value != null) {
            try {
                return Double.parseDouble(String.valueOf(value).trim());
            } catch (NumberFormatException ignored) {
                return 0.0;
            }
        }
        return 0.0;
    }

    private Map<String, Long> topN(Map<String, Long> counts, int limit) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .limit(limit)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                        (a, b) -> a, LinkedHashMap::new));
    }

    private String normalizeKey(String value) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : "UNKNOWN";
    }

    private String normalizeVin(String value) {
        return StringUtils.hasText(value) ? value.trim().toUpperCase(Locale.ROOT) : null;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }

    private long nvl(Integer value) {
        return value == null ? 0L : value.longValue();
    }

    private double ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return Math.round((double) numerator / denominator * 10000.0) / 10000.0;
    }

    private String percent(double ratio) {
        return String.format(Locale.ROOT, "%.2f%%", ratio * 100.0);
    }

    private int intCount(long value) {
        if (value > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        if (value < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        return (int) value;
    }

    private static final class CaseResult {
        private final String code;
        private final String name;
        private final String status;
        private final String description;
        private final Map<String, Object> evidence;

        private CaseResult(String code, String name, String status, String description,
                           Map<String, Object> evidence) {
            this.code = code;
            this.name = name;
            this.status = status;
            this.description = description;
            this.evidence = evidence;
        }
    }
}
