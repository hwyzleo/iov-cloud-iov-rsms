package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformAccount;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformAccountRepository;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ClientPlatformAccountMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ClientPlatformAccountPo;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ClientPlatformAccountRepositoryImpl implements ClientPlatformAccountRepository {

    private final ClientPlatformAccountMapper mapper;

    @Override
    public List<ClientPlatformAccount> listByClientPlatformId(Long clientPlatformId) {
        return mapper.selectList(new QueryWrapper<ClientPlatformAccountPo>()
                        .eq("client_platform_id", clientPlatformId).eq("row_valid", 1)
                        .orderByAsc("sort").orderByAsc("id")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<ClientPlatformAccount> listEnabledByClientPlatformId(Long clientPlatformId) {
        return mapper.selectList(new QueryWrapper<ClientPlatformAccountPo>()
                        .eq("client_platform_id", clientPlatformId).eq("row_valid", 1).eq("enable", 1)
                        .orderByAsc("sort").orderByAsc("id")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<ClientPlatformAccount> findById(Long id) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformAccountPo>()
                .eq("id", id).eq("row_valid", 1))).map(this::toDomain);
    }

    @Override
    public Optional<ClientPlatformAccount> findByUsername(Long clientPlatformId, String username) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformAccountPo>()
                .eq("client_platform_id", clientPlatformId).eq("username", username).eq("row_valid", 1)))
                .map(this::toDomain);
    }

    @Override
    public long countByClientPlatformId(Long clientPlatformId) {
        return mapper.selectCount(new QueryWrapper<ClientPlatformAccountPo>()
                .eq("client_platform_id", clientPlatformId).eq("row_valid", 1));
    }

    @Override
    public void insert(ClientPlatformAccount account) {
        ClientPlatformAccountPo po = PoConverter.copy(account, ClientPlatformAccountPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getRowValid() == null) po.setRowValid(true);
        if (po.getUseLimit() == null) po.setUseLimit(0);
        if (po.getEnable() == null) po.setEnable(true);
        if (po.getSort() == null) po.setSort(99);
        mapper.insert(po);
        account.setId(po.getId());
    }

    @Override
    public int update(ClientPlatformAccount account, int expectedRowVersion) {
        ClientPlatformAccountPo po = PoConverter.copy(account, ClientPlatformAccountPo::new);
        po.setId(null);
        po.setRowVersion(expectedRowVersion + 1);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        return mapper.update(po, new UpdateWrapper<ClientPlatformAccountPo>()
                .eq("id", account.getId()).eq("row_version", expectedRowVersion).eq("row_valid", 1));
    }

    @Override
    public int softDelete(Long id, Instant now, String operator) {
        return mapper.update(null, new UpdateWrapper<ClientPlatformAccountPo>()
                .eq("id", id).eq("row_valid", 1)
                .set("row_valid", 0).set("update_time", now).set("update_by", operator));
    }

    private ClientPlatformAccount toDomain(ClientPlatformAccountPo po) {
        return PoConverter.copy(po, ClientPlatformAccount::new);
    }
}
