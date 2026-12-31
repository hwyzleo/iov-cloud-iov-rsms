package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.AuditRepository;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.AuditLogMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.AuditLogPo;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class AuditRepositoryImpl implements AuditRepository {

    private final AuditLogMapper mapper;

    @Override
    public void insert(AuditLog log) {
        AuditLogPo po = PoConverter.copy(log, AuditLogPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getOperateTime() == null) po.setOperateTime(now);
        mapper.insert(po);
    }

    @Override
    public List<AuditLog> listRecent(int limit) {
        return mapper.selectList(new QueryWrapper<AuditLogPo>().orderByDesc("operate_time").orderByDesc("id")
                        .last("LIMIT " + Math.max(1, limit))).stream()
                .map(po -> PoConverter.copy(po, AuditLog::new)).collect(Collectors.toList());
    }

    @Override
    public List<AuditLog> listByObject(String objectType, String objectId) {
        return mapper.selectList(new QueryWrapper<AuditLogPo>()
                        .eq("object_type", objectType).eq("object_id", objectId).orderByDesc("operate_time")).stream()
                .map(po -> PoConverter.copy(po, AuditLog::new)).collect(Collectors.toList());
    }
}
