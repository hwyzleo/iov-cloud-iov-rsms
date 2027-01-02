package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformLoginHistoryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.LoginHistoryQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ClientPlatformLoginHistoryMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ClientPlatformLoginHistoryPo;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ClientPlatformLoginHistoryRepositoryImpl implements ClientPlatformLoginHistoryRepository {

    private final ClientPlatformLoginHistoryMapper mapper;

    @Override
    public void insert(ClientPlatformLoginHistory history) {
        ClientPlatformLoginHistoryPo po = PoConverter.copy(history, ClientPlatformLoginHistoryPo::new);
        Instant now = Instant.now();
        if (po.getLoginTime() == null) po.setLoginTime(now);
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getRowValid() == null) po.setRowValid(true);
        mapper.insert(po);
        history.setId(po.getId());
    }

    @Override
    public PageSlice<ClientPlatformLoginHistory> page(LoginHistoryQuery query) {
        QueryWrapper<ClientPlatformLoginHistoryPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1);
        if (query.getClientPlatformId() != null) wrapper.eq("client_platform_id", query.getClientPlatformId());
        long total = mapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("login_time").orderByDesc("id")
                .last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<ClientPlatformLoginHistory> records = mapper.selectList(wrapper).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformLoginHistory::new)).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<ClientPlatformLoginHistory> listByClientPlatformId(Long clientPlatformId) {
        return mapper.selectList(new QueryWrapper<ClientPlatformLoginHistoryPo>()
                        .eq("client_platform_id", clientPlatformId).eq("row_valid", 1)
                        .orderByDesc("login_time")).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformLoginHistory::new)).collect(Collectors.toList());
    }

    @Override
    public List<ClientPlatformLoginHistory> listByLoginTimeRange(Instant from, Instant to) {
        QueryWrapper<ClientPlatformLoginHistoryPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1);
        if (from != null) wrapper.ge("login_time", from);
        if (to != null) wrapper.le("login_time", to);
        wrapper.orderByAsc("login_time").orderByAsc("id");
        return mapper.selectList(wrapper).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformLoginHistory::new)).collect(Collectors.toList());
    }

    @Override
    public Optional<ClientPlatformLoginHistory> findLatestByClientPlatformId(Long clientPlatformId) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformLoginHistoryPo>()
                        .eq("client_platform_id", clientPlatformId).eq("row_valid", 1)
                        .orderByDesc("login_time").orderByDesc("id").last("LIMIT 1")))
                .map(po -> PoConverter.copy(po, ClientPlatformLoginHistory::new));
    }

    @Override
    public void update(ClientPlatformLoginHistory history) {
        ClientPlatformLoginHistoryPo po = PoConverter.copy(history, ClientPlatformLoginHistoryPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        mapper.update(po, new UpdateWrapper<ClientPlatformLoginHistoryPo>().eq("id", history.getId()));
    }
}
