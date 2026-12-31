package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformStateRepository;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ClientPlatformStateMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ClientPlatformStatePo;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ClientPlatformStateRepositoryImpl implements ClientPlatformStateRepository {

    private final ClientPlatformStateMapper mapper;

    @Override
    public Optional<ClientPlatformState> findByClientPlatformId(Long clientPlatformId) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformStatePo>()
                        .eq("client_platform_id", clientPlatformId).eq("row_valid", 1)))
                .map(po -> PoConverter.copy(po, ClientPlatformState::new));
    }

    @Override
    public List<ClientPlatformState> listAll() {
        return mapper.selectList(new QueryWrapper<ClientPlatformStatePo>().eq("row_valid", 1)).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformState::new)).collect(Collectors.toList());
    }

    @Override
    public void save(ClientPlatformState state) {
        ClientPlatformStatePo existing = mapper.selectOne(new QueryWrapper<ClientPlatformStatePo>()
                .eq("client_platform_id", state.getClientPlatformId()));
        ClientPlatformStatePo po = PoConverter.copy(state, ClientPlatformStatePo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowValid() == null) po.setRowValid(true);
        if (po.getFailureCount() == null) po.setFailureCount(0);
        if (existing == null) {
            if (po.getRowVersion() == null) po.setRowVersion(1);
            po.setId(null);
            mapper.insert(po);
        } else {
            po.setId(existing.getId());
            po.setCreateTime(existing.getCreateTime());
            po.setRowVersion(existing.getRowVersion() == null ? 2 : existing.getRowVersion() + 1);
            mapper.updateById(po);
        }
        state.setId(po.getId());
        state.setRowVersion(po.getRowVersion());
    }
}
