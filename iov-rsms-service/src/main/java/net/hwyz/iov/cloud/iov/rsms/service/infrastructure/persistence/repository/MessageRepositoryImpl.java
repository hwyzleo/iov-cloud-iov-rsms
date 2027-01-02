package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MessageAnomaly;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.MessageQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.GbMessageMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.MessageAnomalyMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.GbMessagePo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.MessageAnomalyPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class MessageRepositoryImpl implements MessageRepository {

    private final GbMessageMapper messageMapper;
    private final MessageAnomalyMapper anomalyMapper;

    @Override
    public Optional<GbMessage> findByMessageId(String messageId) {
        return Optional.ofNullable(messageMapper.selectOne(new QueryWrapper<GbMessagePo>()
                        .eq("message_id", messageId)))
                .map(this::toDomain);
    }

    @Override
    public Optional<GbMessage> findByIdOrMessageId(String id) {
        QueryWrapper<GbMessagePo> wrapper = new QueryWrapper<>();
        wrapper.eq("message_id", id);
        try {
            long numeric = Long.parseLong(id);
            wrapper.or().eq("id", numeric);
        } catch (NumberFormatException ignored) {
            // 非数字仅按 message_id 查询
        }
        return Optional.ofNullable(messageMapper.selectOne(wrapper.last("LIMIT 1"))).map(this::toDomain);
    }

    @Override
    public Optional<GbMessage> findByDedupKey(String dedupKey) {
        return Optional.ofNullable(messageMapper.selectOne(new QueryWrapper<GbMessagePo>()
                        .eq("dedup_key", dedupKey)))
                .map(this::toDomain);
    }

    @Override
    public Optional<GbMessage> findLatestByVinAndType(String vin, String messageType) {
        return Optional.ofNullable(messageMapper.selectOne(new QueryWrapper<GbMessagePo>()
                        .eq("vin", vin).eq("message_type", messageType)
                        .orderByDesc("sampling_time").orderByDesc("id").last("LIMIT 1")))
                .map(this::toDomain);
    }

    @Override
    public void insertMessage(GbMessage message) {
        GbMessagePo po = PoConverter.copy(message, GbMessagePo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        messageMapper.insert(po);
    }

    @Override
    public void updateMessage(GbMessage message) {
        GbMessagePo po = PoConverter.copy(message, GbMessagePo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        messageMapper.update(po, new UpdateWrapper<GbMessagePo>()
                .eq("message_id", message.getMessageId()));
    }

    @Override
    public PageSlice<GbMessage> pageMessages(MessageQuery query) {
        QueryWrapper<GbMessagePo> wrapper = conditions(query);
        long total = messageMapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("sampling_time").orderByDesc("id")
                .last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<GbMessage> records = messageMapper.selectList(wrapper).stream()
                .map(this::toDomain).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<GbMessage> listMessages(MessageQuery query) {
        return messageMapper.selectList(conditions(query).orderByDesc("sampling_time").orderByDesc("id")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<GbMessage> listByVinAndSamplingRange(String vin, Instant start, Instant end) {
        QueryWrapper<GbMessagePo> wrapper = new QueryWrapper<>();
        wrapper.eq("vin", vin);
        if (start != null) wrapper.ge("sampling_time", start);
        if (end != null) wrapper.le("sampling_time", end);
        wrapper.orderByAsc("sampling_time").orderByAsc("id");
        return messageMapper.selectList(wrapper).stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<GbMessage> listMessagesByReportTimeRange(Instant from, Instant to) {
        QueryWrapper<GbMessagePo> wrapper = new QueryWrapper<>();
        wrapper.and(w -> {
            w.nested(n -> {
                if (from != null) n.ge("sampling_time", from);
                if (to != null) n.le("sampling_time", to);
            });
            w.or();
            w.nested(n -> {
                n.isNull("sampling_time");
                if (from != null) n.ge("receive_time", from);
                if (to != null) n.le("receive_time", to);
            });
        });
        wrapper.orderByAsc("id");
        return messageMapper.selectList(wrapper).stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<GbMessage> listByVinAndTypesAndSamplingRange(String vin, Collection<String> types, Instant start,
                                                             Instant end) {
        QueryWrapper<GbMessagePo> wrapper = new QueryWrapper<>();
        wrapper.eq("vin", vin);
        if (types != null && !types.isEmpty()) wrapper.in("message_type", types);
        if (start != null) wrapper.ge("sampling_time", start);
        if (end != null) wrapper.le("sampling_time", end);
        wrapper.isNotNull("sampling_time").orderByAsc("sampling_time").orderByAsc("receive_time").orderByAsc("id");
        return messageMapper.selectList(wrapper).stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<GbMessage> listByIds(List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return List.of();
        }
        return messageMapper.selectList(new QueryWrapper<GbMessagePo>().in("message_id", messageIds)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public void insertAnomaly(MessageAnomaly anomaly) {
        MessageAnomalyPo po = PoConverter.copy(anomaly, MessageAnomalyPo::new);
        if (po.getCreateTime() == null) po.setCreateTime(Instant.now());
        if (po.getHandlingStatus() == null) po.setHandlingStatus("OPEN");
        anomalyMapper.insert(po);
    }

    @Override
    public List<MessageAnomaly> listAnomaliesByMessageId(String messageId) {
        return anomalyMapper.selectList(new QueryWrapper<MessageAnomalyPo>()
                        .eq("message_id", messageId).orderByAsc("create_time")).stream()
                .map(po -> PoConverter.copy(po, MessageAnomaly::new)).collect(Collectors.toList());
    }

    @Override
    public List<MessageAnomaly> listAnomaliesByMessageIds(Collection<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) {
            return List.of();
        }
        return anomalyMapper.selectList(new QueryWrapper<MessageAnomalyPo>()
                        .in("message_id", messageIds)).stream()
                .map(po -> PoConverter.copy(po, MessageAnomaly::new)).collect(Collectors.toList());
    }

    @Override
    public long countAnomalies() {
        return anomalyMapper.selectCount(new QueryWrapper<>());
    }

    @Override
    public long countMessages() {
        return messageMapper.selectCount(new QueryWrapper<>());
    }

    private GbMessage toDomain(GbMessagePo po) {
        return PoConverter.copy(po, GbMessage::new);
    }

    private QueryWrapper<GbMessagePo> conditions(MessageQuery query) {
        QueryWrapper<GbMessagePo> wrapper = new QueryWrapper<>();
        if (StringUtils.hasText(query.getVin())) wrapper.like("vin", query.getVin().trim());
        if (StringUtils.hasText(query.getMessageType())) wrapper.eq("message_type", query.getMessageType().trim());
        if (StringUtils.hasText(query.getProtocolVersion())) wrapper.eq("protocol_version", query.getProtocolVersion().trim());
        if (query.getSamplingTimeStart() != null) wrapper.ge("sampling_time", query.getSamplingTimeStart());
        if (query.getSamplingTimeEnd() != null) wrapper.le("sampling_time", query.getSamplingTimeEnd());
        if (StringUtils.hasText(query.getErrorCode())) wrapper.eq("error_code", query.getErrorCode().trim());
        if (StringUtils.hasText(query.getKeyword())) {
            String kw = query.getKeyword().trim();
            wrapper.and(w -> w.like("vin", kw).or().like("raw_hex", kw)
                    .or().like("message_id", kw).or().like("error_message", kw));
        }
        if (StringUtils.hasText(query.getTargetId()) || StringUtils.hasText(query.getDeliveryStatus())) {
            StringBuilder sql = new StringBuilder("SELECT 1 FROM rsms_target_delivery d WHERE d.message_id = rsms_message.message_id");
            if (StringUtils.hasText(query.getTargetId())) sql.append(" AND d.target_id = {0}");
            if (StringUtils.hasText(query.getDeliveryStatus())) {
                sql.append(StringUtils.hasText(query.getTargetId()) ? " AND d.status = {1}" : " AND d.status = {0}");
            }
            if (StringUtils.hasText(query.getTargetId()) && StringUtils.hasText(query.getDeliveryStatus())) {
                wrapper.apply("EXISTS (" + sql + ")", query.getTargetId().trim(), query.getDeliveryStatus().trim());
            } else if (StringUtils.hasText(query.getTargetId())) {
                wrapper.apply("EXISTS (" + sql + ")", query.getTargetId().trim());
            } else {
                wrapper.apply("EXISTS (" + sql + ")", query.getDeliveryStatus().trim());
            }
        }
        return wrapper;
    }
}
