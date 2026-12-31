package net.hwyz.iov.cloud.iov.rsms.simulator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SimulatorStatsCalculator {

    private SimulatorStatsCalculator() {
    }

    public static Map<String, Object> statistics(List<SimFrameRecord> frames, List<SimSession> sessions) {
        Map<String, Object> stats = new LinkedHashMap<>();
        int total = frames.size();
        int invalid = 0;
        int warning = 0;
        int emptyVins = 0;
        int abnormalValues = 0;
        Map<String, Integer> byType = new LinkedHashMap<>();
        Map<String, Integer> byVersion = new LinkedHashMap<>();
        Map<String, Integer> byValidation = new LinkedHashMap<>();
        Map<String, SimFrameRecord> latest = new LinkedHashMap<>();
        for (SimFrameRecord frame : frames) {
            String type = frame.getMessageType() == null ? "UNKNOWN" : frame.getMessageType();
            byType.merge(type, 1, Integer::sum);
            String version = frame.getProtocolVersion() == null ? "UNKNOWN" : frame.getProtocolVersion();
            byVersion.merge(version, 1, Integer::sum);
            String validation = frame.getValidationStatus() == null ? "UNKNOWN" : frame.getValidationStatus();
            byValidation.merge(validation, 1, Integer::sum);
            if ("INVALID".equalsIgnoreCase(validation)) invalid++;
            if ("WARNING".equalsIgnoreCase(validation)) warning++;
            if (frame.getVin() == null || frame.getVin().isBlank()) emptyVins++;
            if (frame.getIssuesJson() != null && (frame.getIssuesJson().contains("ABNORMAL_VALUE")
                    || frame.getIssuesJson().contains("INVALID_VALUE"))) abnormalValues++;
            if (frame.getVin() != null && frame.getVin().matches("^[A-HJ-NPR-Z0-9]{17}$")) {
                SimFrameRecord existing = latest.get(frame.getVin());
                if (existing == null || (frame.getReceivedAt() != null && existing.getReceivedAt() != null
                        && frame.getReceivedAt().isAfter(existing.getReceivedAt()))) {
                    latest.put(frame.getVin(), frame);
                }
            }
        }
        int duplicateOrGap = 0;
        for (SimFrameRecord frame : frames) {
            if (frame.getIssuesJson() != null && (frame.getIssuesJson().contains("SAMPLE_PERIOD_EXCEEDED")
                    || frame.getIssuesJson().contains("DUPLICATE_SAMPLING_TIME"))) {
                duplicateOrGap++;
            }
        }
        int loginCount = 0;
        int logoutCount = 0;
        int reloginCount = 0;
        for (SimSession session : sessions) {
            if (Boolean.TRUE.equals(session.getLoggedIn())) loginCount++;
            if (session.getLogoutAt() != null) logoutCount++;
            if (session.getUniqueCode() != null) reloginCount++;
        }
        stats.put("totalReceived", total);
        stats.put("byType", byType);
        stats.put("byVersion", byVersion);
        stats.put("byValidation", byValidation);
        stats.put("invalidCount", invalid);
        stats.put("warningCount", warning);
        stats.put("validCount", total - invalid - warning);
        stats.put("abnormalRate", total == 0 ? 0.0 : Math.round((double) (invalid + warning) / total * 10000.0) / 10000.0);
        stats.put("emptyVinCount", emptyVins);
        stats.put("emptyRate", total == 0 ? 0.0 : Math.round((double) emptyVins / total * 10000.0) / 10000.0);
        stats.put("abnormalValueFrames", abnormalValues);
        stats.put("samplePeriodOrDuplicateIssues", duplicateOrGap);
        stats.put("sessionCount", sessions.size());
        stats.put("loggedInSessionCount", loginCount);
        stats.put("logoutSessionCount", logoutCount);
        stats.put("reloginCount", Math.max(0, reloginCount - (sessions.isEmpty() ? 0 : 0)));
        stats.put("packetLossEstimate", duplicateOrGap);
        List<Map<String, Object>> latestStates = new ArrayList<>();
        for (Map.Entry<String, SimFrameRecord> e : latest.entrySet()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("vin", e.getKey());
            row.put("lastReceivedAt", e.getValue().getReceivedAt());
            row.put("messageType", e.getValue().getMessageType());
            row.put("protocolVersion", e.getValue().getProtocolVersion());
            row.put("parsedFields", SimulatorJson.parse(e.getValue().getParsedFieldsJson()));
            row.put("validationStatus", e.getValue().getValidationStatus());
            latestStates.add(row);
        }
        stats.put("latestByVin", latestStates);
        return stats;
    }
}
