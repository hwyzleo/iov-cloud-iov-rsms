package net.hwyz.iov.cloud.iov.rsms.simulator;

import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface SimulatorStore {
    void saveSession(SimSession session);
    void updateSession(SimSession session);
    Optional<SimSession> findSession(String sessionId);
    List<SimSession> listSessions();

    void saveFrame(SimFrameRecord frame);

    Optional<SimFrameRecord> findFrame(Long id);

    List<SimFrameRecord> listFrames(SimFrameQuery query);

    List<SimFrameRecord> listAllFrames();

    long countFrames();

    Map<String, Object> statistics();

    Map<String, SimFrameRecord> latestStateByVin();

    void purgeOlderThan(java.time.Instant cutoff);
}
