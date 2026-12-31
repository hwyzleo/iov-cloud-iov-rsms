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

    List<GbMessage> listByVinAndTypesAndSamplingRange(String vin, Collection<String> types, Instant start, Instant end);

    List<GbMessage> listByIds(List<String> messageIds);

    void insertAnomaly(MessageAnomaly anomaly);

    List<MessageAnomaly> listAnomaliesByMessageId(String messageId);

    long countAnomalies();

    long countMessages();
}
