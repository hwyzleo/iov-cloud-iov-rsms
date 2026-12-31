package net.hwyz.iov.cloud.iov.rsms.simulator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

public class InMemorySimulatorStore implements SimulatorStore {
    private final Map<String, SimSession> sessions = new LinkedHashMap<>();
    private final List<SimFrameRecord> frames = new ArrayList<>();
    private final AtomicLong seq = new AtomicLong(1);

    @Override
    public synchronized void saveSession(SimSession session) {
        sessions.put(session.getSessionId(), session);
    }

    @Override
    public synchronized void updateSession(SimSession session) {
        sessions.put(session.getSessionId(), session);
    }

    @Override
    public synchronized Optional<SimSession> findSession(String sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    @Override
    public synchronized List<SimSession> listSessions() {
        return new ArrayList<>(sessions.values());
    }

    @Override
    public synchronized void saveFrame(SimFrameRecord frame) {
        if (frame.getId() == null) frame.setId(seq.getAndIncrement());
        frames.add(frame);
    }

    @Override
    public synchronized Optional<SimFrameRecord> findFrame(Long id) {
        return frames.stream().filter(f -> id.equals(f.getId())).findFirst();
    }

    @Override
    public synchronized List<SimFrameRecord> listFrames(SimFrameQuery query) {
        List<SimFrameRecord> filtered = frames.stream().filter(f -> matches(f, query))
                .sorted(Comparator.comparing(SimFrameRecord::getId, Comparator.reverseOrder()))
                .collect(Collectors.toList());
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        int from = Math.min((pageNum - 1) * pageSize, filtered.size());
        int to = Math.min(from + pageSize, filtered.size());
        return new ArrayList<>(filtered.subList(from, to));
    }

    public synchronized long countFrames(SimFrameQuery query) {
        return frames.stream().filter(f -> matches(f, query)).count();
    }

    private boolean matches(SimFrameRecord f, SimFrameQuery q) {
        if (q.getVin() != null && !q.getVin().isBlank() && (f.getVin() == null || !f.getVin().contains(q.getVin()))) return false;
        if (q.getMessageType() != null && !q.getMessageType().isBlank() && !q.getMessageType().equalsIgnoreCase(f.getMessageType())) return false;
        if (q.getProtocolVersion() != null && !q.getProtocolVersion().isBlank() && !q.getProtocolVersion().equals(f.getProtocolVersion())) return false;
        if (q.getValidationStatus() != null && !q.getValidationStatus().isBlank() && !q.getValidationStatus().equalsIgnoreCase(f.getValidationStatus())) return false;
        if (q.getSourceIp() != null && !q.getSourceIp().isBlank() && !q.getSourceIp().equals(f.getSourceIp())) return false;
        if (q.getStartTime() != null && (f.getReceivedAt() == null || f.getReceivedAt().isBefore(q.getStartTime()))) return false;
        if (q.getEndTime() != null && (f.getReceivedAt() == null || f.getReceivedAt().isAfter(q.getEndTime()))) return false;
        return true;
    }

    @Override
    public synchronized List<SimFrameRecord> listAllFrames() {
        return new ArrayList<>(frames);
    }

    @Override
    public synchronized long countFrames() {
        return frames.size();
    }

    @Override
    public synchronized Map<String, Object> statistics() {
        return SimulatorStatsCalculator.statistics(new ArrayList<>(frames), new ArrayList<>(sessions.values()));
    }

    @Override
    public synchronized Map<String, SimFrameRecord> latestStateByVin() {
        Map<String, SimFrameRecord> latest = new LinkedHashMap<>();
        for (SimFrameRecord frame : frames) {
            if (frame.getVin() == null || !frame.getVin().matches("^[A-HJ-NPR-Z0-9]{17}$")) continue;
            SimFrameRecord existing = latest.get(frame.getVin());
            if (existing == null || (frame.getReceivedAt() != null && existing.getReceivedAt() != null
                    && frame.getReceivedAt().isAfter(existing.getReceivedAt()))) {
                latest.put(frame.getVin(), frame);
            }
        }
        return latest;
    }

    @Override
    public synchronized void purgeOlderThan(Instant cutoff) {
        if (cutoff == null) return;
        frames.removeIf(f -> f.getReceivedAt() != null && f.getReceivedAt().isBefore(cutoff));
    }
}
