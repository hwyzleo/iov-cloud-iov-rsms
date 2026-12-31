package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DeliveryRepository {
    Optional<TargetDelivery> findByDeliveryId(String deliveryId);

    Optional<TargetDelivery> findByDeliveryKey(String deliveryKey);

    void insert(TargetDelivery delivery);

    void update(TargetDelivery delivery);

    List<TargetDelivery> listByMessageId(String messageId);

    List<TargetDelivery> listByResendTaskId(String resendTaskId);

    List<TargetDelivery> listByMessageIds(Collection<String> messageIds);

    List<TargetDelivery> listDueRetries(Instant now, int limit);

    long countByStatusIn(Collection<String> statuses);

    long countByStatus(String status);

    long countAll();
}
