package net.hwyz.iov.cloud.iov.rsms.simulator;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 独立库/独立表前缀持久化（MySQL 8 或 H2 MySQL 模式），不污染 rsms 业务表。
 * 表：<prefix>session / <prefix>frame；独立数据源由 spring.datasource.* 配置（默认本地 H2 文件/内存）。
 */
public class JdbcSimulatorStore implements SimulatorStore {
    private final JdbcTemplate jdbc;
    private final String prefix;

    public JdbcSimulatorStore(JdbcTemplate jdbc, String tablePrefix) {
        this.jdbc = jdbc;
        this.prefix = sanitizePrefix(tablePrefix);
        initSchema();
    }

    private String sanitizePrefix(String value) {
        String p = value == null || value.isBlank() ? "tb_rsms_sim_" : value.trim();
        if (!p.matches("[a-zA-Z0-9_]+")) {
            throw new IllegalArgumentException("非法表前缀: " + value);
        }
        return p;
    }

    private String sessionTable() { return prefix + "session"; }
    private String frameTable() { return prefix + "frame"; }

    private void initSchema() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS " + sessionTable() + " ("
                + "session_id VARCHAR(64) PRIMARY KEY,"
                + "remote_address VARCHAR(128),"
                + "connected_at TIMESTAMP,"
                + "last_activity_at TIMESTAMP,"
                + "unique_code VARCHAR(128),"
                + "username VARCHAR(128),"
                + "protocol_version VARCHAR(16),"
                + "logged_in TINYINT DEFAULT 0,"
                + "frame_count INT DEFAULT 0,"
                + "logout_at TIMESTAMP,"
                + "status VARCHAR(32)"
                + ")");
        jdbc.execute("CREATE TABLE IF NOT EXISTS " + frameTable() + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY,"
                + "session_id VARCHAR(64),"
                + "source_ip VARCHAR(64),"
                + "protocol_version VARCHAR(16),"
                + "vin VARCHAR(64),"
                + "message_type VARCHAR(32),"
                + "command_flag INT,"
                + "ack_flag INT,"
                + "encryption_method INT,"
                + "raw_hex LONGTEXT,"
                + "raw_base64 LONGTEXT,"
                + "parsed_fields_json LONGTEXT,"
                + "validation_status VARCHAR(16),"
                + "issues_json LONGTEXT,"
                + "received_at TIMESTAMP,"
                + "response_policy VARCHAR(32),"
                + "response_ack_code INT,"
                + "response_sent TINYINT DEFAULT 0,"
                + "error VARCHAR(512)"
                + ")");
    }

    @Override
    public void saveSession(SimSession s) {
        jdbc.update("DELETE FROM " + sessionTable() + " WHERE session_id=?", s.getSessionId());
        jdbc.update("INSERT INTO " + sessionTable() + " (session_id,remote_address,connected_at,last_activity_at,"
                        + "unique_code,username,protocol_version,logged_in,frame_count,logout_at,status)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                s.getSessionId(), s.getRemoteAddress(), ts(s.getConnectedAt()), ts(s.getLastActivityAt()),
                s.getUniqueCode(), s.getUsername(), s.getProtocolVersion(),
                Boolean.TRUE.equals(s.getLoggedIn()) ? 1 : 0, s.getFrameCount() == null ? 0 : s.getFrameCount(),
                ts(s.getLogoutAt()), s.getStatus());
    }

    @Override
    public void updateSession(SimSession session) {
        saveSession(session);
    }

    @Override
    public Optional<SimSession> findSession(String sessionId) {
        List<SimSession> list = jdbc.query("SELECT * FROM " + sessionTable() + " WHERE session_id=?",
                (rs, i) -> mapSession(rs), sessionId);
        return list.stream().findFirst();
    }

    @Override
    public List<SimSession> listSessions() {
        return jdbc.query("SELECT * FROM " + sessionTable() + " ORDER BY connected_at DESC", (rs, i) -> mapSession(rs));
    }

    @Override
    public void saveFrame(SimFrameRecord f) {
        jdbc.update("INSERT INTO " + frameTable() + " (session_id,source_ip,protocol_version,vin,message_type,"
                        + "command_flag,ack_flag,encryption_method,raw_hex,raw_base64,parsed_fields_json,"
                        + "validation_status,issues_json,received_at,response_policy,response_ack_code,response_sent,error)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                f.getSessionId(), f.getSourceIp(), f.getProtocolVersion(), f.getVin(), f.getMessageType(),
                f.getCommandFlag(), f.getAckFlag(), f.getEncryptionMethod(), f.getRawHex(), f.getRawBase64(),
                f.getParsedFieldsJson(), f.getValidationStatus(), f.getIssuesJson(), ts(f.getReceivedAt()),
                f.getResponsePolicy(), f.getResponseAckCode(), Boolean.TRUE.equals(f.getResponseSent()) ? 1 : 0,
                f.getError());
    }

    @Override
    public Optional<SimFrameRecord> findFrame(Long id) {
        return jdbc.query("SELECT * FROM " + frameTable() + " WHERE id=?", (rs, i) -> mapFrame(rs), id)
                .stream().findFirst();
    }

    @Override
    public List<SimFrameRecord> listFrames(SimFrameQuery q) {
        StringBuilder sql = new StringBuilder("SELECT * FROM " + frameTable() + " WHERE 1=1");
        List<Object> args = new ArrayList<>();
        appendFilters(sql, args, q);
        sql.append(" ORDER BY id DESC");
        int pageNum = q.getPageNum() == null || q.getPageNum() < 1 ? 1 : q.getPageNum();
        int pageSize = q.getPageSize() == null || q.getPageSize() < 1 ? 20 : Math.min(q.getPageSize(), 200);
        sql.append(" LIMIT ").append(pageSize).append(" OFFSET ").append((long) (pageNum - 1) * pageSize);
        return jdbc.query(sql.toString(), (rs, i) -> mapFrame(rs), args.toArray());
    }

    public long countFrames(SimFrameQuery q) {
        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM " + frameTable() + " WHERE 1=1");
        List<Object> args = new ArrayList<>();
        appendFilters(sql, args, q);
        Long count = jdbc.queryForObject(sql.toString(), Long.class, args.toArray());
        return count == null ? 0 : count;
    }

    private void appendFilters(StringBuilder sql, List<Object> args, SimFrameQuery q) {
        if (q.getVin() != null && !q.getVin().isBlank()) {
            sql.append(" AND vin LIKE ?");
            args.add("%" + q.getVin().trim() + "%");
        }
        if (q.getMessageType() != null && !q.getMessageType().isBlank()) {
            sql.append(" AND message_type=?");
            args.add(q.getMessageType().trim());
        }
        if (q.getProtocolVersion() != null && !q.getProtocolVersion().isBlank()) {
            sql.append(" AND protocol_version=?");
            args.add(q.getProtocolVersion().trim());
        }
        if (q.getValidationStatus() != null && !q.getValidationStatus().isBlank()) {
            sql.append(" AND validation_status=?");
            args.add(q.getValidationStatus().trim());
        }
        if (q.getSourceIp() != null && !q.getSourceIp().isBlank()) {
            sql.append(" AND source_ip=?");
            args.add(q.getSourceIp().trim());
        }
        if (q.getStartTime() != null) {
            sql.append(" AND received_at>=?");
            args.add(ts(q.getStartTime()));
        }
        if (q.getEndTime() != null) {
            sql.append(" AND received_at<=?");
            args.add(ts(q.getEndTime()));
        }
    }

    @Override
    public List<SimFrameRecord> listAllFrames() {
        return jdbc.query("SELECT * FROM " + frameTable() + " ORDER BY id", (rs, i) -> mapFrame(rs));
    }

    @Override
    public long countFrames() {
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + frameTable(), Long.class);
        return count == null ? 0 : count;
    }

    @Override
    public Map<String, Object> statistics() {
        return SimulatorStatsCalculator.statistics(listAllFrames(), listSessions());
    }

    @Override
    public Map<String, SimFrameRecord> latestStateByVin() {
        Map<String, SimFrameRecord> latest = new LinkedHashMap<>();
        for (SimFrameRecord f : listAllFrames()) {
            if (f.getVin() == null || !f.getVin().matches("^[A-HJ-NPR-Z0-9]{17}$")) continue;
            SimFrameRecord existing = latest.get(f.getVin());
            if (existing == null || (f.getReceivedAt() != null && existing.getReceivedAt() != null
                    && f.getReceivedAt().isAfter(existing.getReceivedAt()))) {
                latest.put(f.getVin(), f);
            }
        }
        return latest;
    }

    @Override
    public void purgeOlderThan(Instant cutoff) {
        if (cutoff == null) return;
        jdbc.update("DELETE FROM " + frameTable() + " WHERE received_at < ?", ts(cutoff));
    }

    private Timestamp ts(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private SimSession mapSession(ResultSet rs) throws SQLException {
        return SimSession.builder()
                .sessionId(rs.getString("session_id"))
                .remoteAddress(rs.getString("remote_address"))
                .connectedAt(instant(rs.getTimestamp("connected_at")))
                .lastActivityAt(instant(rs.getTimestamp("last_activity_at")))
                .uniqueCode(rs.getString("unique_code"))
                .username(rs.getString("username"))
                .protocolVersion(rs.getString("protocol_version"))
                .loggedIn(rs.getInt("logged_in") == 1)
                .frameCount(rs.getInt("frame_count"))
                .logoutAt(instant(rs.getTimestamp("logout_at")))
                .status(rs.getString("status"))
                .build();
    }

    private SimFrameRecord mapFrame(ResultSet rs) throws SQLException {
        return SimFrameRecord.builder()
                .id(rs.getLong("id"))
                .sessionId(rs.getString("session_id"))
                .sourceIp(rs.getString("source_ip"))
                .protocolVersion(rs.getString("protocol_version"))
                .vin(rs.getString("vin"))
                .messageType(rs.getString("message_type"))
                .commandFlag((Integer) rs.getObject("command_flag"))
                .ackFlag((Integer) rs.getObject("ack_flag"))
                .encryptionMethod((Integer) rs.getObject("encryption_method"))
                .rawHex(rs.getString("raw_hex"))
                .rawBase64(rs.getString("raw_base64"))
                .parsedFieldsJson(rs.getString("parsed_fields_json"))
                .validationStatus(rs.getString("validation_status"))
                .issuesJson(rs.getString("issues_json"))
                .receivedAt(instant(rs.getTimestamp("received_at")))
                .responsePolicy(rs.getString("response_policy"))
                .responseAckCode((Integer) rs.getObject("response_ack_code"))
                .responseSent(rs.getInt("response_sent") == 1)
                .error(rs.getString("error"))
                .build();
    }
}
