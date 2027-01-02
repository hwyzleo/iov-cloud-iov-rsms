package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.MessageQuery;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MessageRepository {
    Optional<GbMessage> findByMessageId(String messageId);

    Optional<GbMessage> findByIdOrMessageId(String id);

    Optional<GbMessage> findByDedupKey(String dedupKey);

    Optional<GbMessage> findLatestByVinAndType(String vin, String messageType);

    void insertMessage(GbMessage message);

    void updateMessage(GbMessage message);

    PageSlice<GbMessage> pageMessages(MessageQuery query);

    List<GbMessage> listMessages(MessageQuery query);

    List<GbMessage> listByVinAndSamplingRange(String vin, Instant start, Instant end);

    /**
     * 按报告时间范围查询消息（只读）：采样时间落入范围，或采样时间为空时接收时间落入范围（含端点）。
     */
    List<GbMessage> listMessagesByReportTimeRange(Instant from, Instant to);

    List<GbMessage> listByVinAndTypesAndSamplingRange(String vin, Collection<String> types, Instant start, Instant end);

    List<GbMessage> listByIds(List<String> messageIds);

    void insertAnomaly(MessageAnomaly anomaly);

    List<MessageAnomaly> listAnomaliesByMessageId(String messageId);

    /**
     * 按消息 ID 批量查询异常（一次查询，用于报告聚合，不输出原始明细）。
     */
    List<MessageAnomaly> listAnomaliesByMessageIds(Collection<String> messageIds);

    long countAnomalies();

    long countMessages();
}
