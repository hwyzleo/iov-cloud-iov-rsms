package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.DeliveryStatus;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.TargetDeliveryMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.TargetDeliveryPo;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class DeliveryRepositoryImpl implements DeliveryRepository {

    private final TargetDeliveryMapper mapper;

    @Override
    public Optional<TargetDelivery> findByDeliveryId(String deliveryId) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<TargetDeliveryPo>()
                        .eq("delivery_id", deliveryId)))
                .map(this::toDomain);
    }

    @Override
    public Optional<TargetDelivery> findByDeliveryKey(String deliveryKey) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<TargetDeliveryPo>()
                        .eq("delivery_key", deliveryKey)))
                .map(this::toDomain);
    }

    @Override
    public void insert(TargetDelivery delivery) {
        TargetDeliveryPo po = PoConverter.copy(delivery, TargetDeliveryPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRetryCount() == null) po.setRetryCount(0);
        if (po.getMaxRetry() == null) po.setMaxRetry(3);
        if (po.getAcked() == null) po.setAcked(false);
        if (po.getDeliveryKind() == null) po.setDeliveryKind("INITIAL");
        mapper.insert(po);
    }

    @Override
    public void update(TargetDelivery delivery) {
        TargetDeliveryPo po = PoConverter.copy(delivery, TargetDeliveryPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        mapper.update(po, new UpdateWrapper<TargetDeliveryPo>().eq("delivery_id", delivery.getDeliveryId()));
    }

    @Override
    public List<TargetDelivery> listByMessageId(String messageId) {
        return mapper.selectList(new QueryWrapper<TargetDeliveryPo>()
                        .eq("message_id", messageId).orderByAsc("create_time").orderByAsc("id")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<TargetDelivery> listByResendTaskId(String resendTaskId) {
        return mapper.selectList(new QueryWrapper<TargetDeliveryPo>()
                        .eq("resend_task_id", resendTaskId).orderByAsc("create_time")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<TargetDelivery> listByMessageIds(Collection<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return List.of();
        return mapper.selectList(new QueryWrapper<TargetDeliveryPo>().in("message_id", messageIds)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<TargetDelivery> listDueRetries(Instant now, int limit) {
        return mapper.selectList(new QueryWrapper<TargetDeliveryPo>()
                        .in("status", List.of(DeliveryStatus.PENDING.name(), DeliveryStatus.FAILED.name(),
                                DeliveryStatus.UNKNOWN.name()))
                        .and(w -> w.isNull("next_retry_time").or().le("next_retry_time", now))
                        .orderByAsc("next_retry_time").orderByAsc("id")
                        .last("LIMIT " + Math.max(1, limit))).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public long countByStatusIn(Collection<String> statuses) {
        if (statuses == null || statuses.isEmpty()) return 0;
        return mapper.selectCount(new QueryWrapper<TargetDeliveryPo>().in("status", statuses));
    }

    @Override
    public long countByStatus(String status) {
        return mapper.selectCount(new QueryWrapper<TargetDeliveryPo>().eq("status", status));
    }

    @Override
    public long countAll() {
        return mapper.selectCount(new QueryWrapper<>());
    }

    private TargetDelivery toDomain(TargetDeliveryPo po) {
        return PoConverter.copy(po, TargetDelivery::new);
    }
}
