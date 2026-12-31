package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.PlatformCredentialMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ServerPlatformMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.PlatformCredentialPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ServerPlatformPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ServerPlatformRepositoryImpl implements ServerPlatformRepository {

    private final ServerPlatformMapper mapper;
    private final PlatformCredentialMapper credentialMapper;

    @Override
    public PageSlice<ServerPlatform> page(ServerPlatformQuery query) {
        QueryWrapper<ServerPlatformPo> wrapper = conditions(query);
        long total = mapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("create_time").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<ServerPlatform> records = mapper.selectList(wrapper).stream().map(this::toDomain).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<ServerPlatform> list(ServerPlatformQuery query) {
        return mapper.selectList(conditions(query).orderByDesc("create_time")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<ServerPlatform> listOptions() {
        return mapper.selectList(new QueryWrapper<ServerPlatformPo>().eq("row_valid", 1)
                        .orderByAsc("id")).stream().map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<ServerPlatform> findById(Long id) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ServerPlatformPo>()
                .eq("id", id).eq("row_valid", 1))).map(this::toDomain);
    }

    @Override
    public Optional<ServerPlatform> findByCode(String code) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ServerPlatformPo>()
                .eq("code", code).eq("row_valid", 1))).map(this::toDomain);
    }

    @Override
    public void insert(ServerPlatform platform) {
        ServerPlatformPo po = PoConverter.copy(platform, ServerPlatformPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getRowValid() == null) po.setRowValid(true);
        mapper.insert(po);
        platform.setId(po.getId());
    }

    @Override
    public int update(ServerPlatform platform, int expectedRowVersion) {
        ServerPlatformPo po = PoConverter.copy(platform, ServerPlatformPo::new);
        po.setId(null);
        po.setRowVersion(expectedRowVersion + 1);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        return mapper.update(po, new UpdateWrapper<ServerPlatformPo>()
                .eq("id", platform.getId()).eq("row_version", expectedRowVersion).eq("row_valid", 1));
    }

    @Override
    public int softDelete(Long id, Instant now, String operator) {
        return mapper.update(null, new UpdateWrapper<ServerPlatformPo>()
                .eq("id", id).eq("row_valid", 1)
                .set("row_valid", 0).set("update_time", now).set("update_by", operator));
    }

    @Override
    public Optional<PlatformCredential> findCredentialByRef(String credentialRef) {
        return Optional.ofNullable(credentialMapper.selectOne(new QueryWrapper<PlatformCredentialPo>()
                .eq("credential_ref", credentialRef))).map(po -> PoConverter.copy(po, PlatformCredential::new));
    }

    @Override
    public void saveCredential(PlatformCredential credential) {
        PlatformCredentialPo existing = credentialMapper.selectOne(new QueryWrapper<PlatformCredentialPo>()
                .eq("credential_ref", credential.getCredentialRef()));
        PlatformCredentialPo po = PoConverter.copy(credential, PlatformCredentialPo::new);
        Instant now = Instant.now();
        if (existing == null) {
            if (po.getCreateTime() == null) po.setCreateTime(now);
            if (po.getUpdateTime() == null) po.setUpdateTime(now);
            po.setId(null);
            credentialMapper.insert(po);
        } else {
            po.setId(existing.getId());
            po.setCreateTime(existing.getCreateTime());
            po.setUpdateTime(now);
            credentialMapper.updateById(po);
        }
    }

    private ServerPlatform toDomain(ServerPlatformPo po) {
        return PoConverter.copy(po, ServerPlatform::new);
    }

    private QueryWrapper<ServerPlatformPo> conditions(ServerPlatformQuery query) {
        QueryWrapper<ServerPlatformPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1);
        if (query.getType() != null) wrapper.eq("type", query.getType());
        if (query.getEnabled() != null) wrapper.eq("enabled", query.getEnabled() ? 1 : 0);
        if (StringUtils.hasText(query.getAccessStatus())) wrapper.eq("access_status", query.getAccessStatus().trim());
        if (StringUtils.hasText(query.getKeyword())) {
            String kw = query.getKeyword().trim();
            wrapper.and(w -> w.like("name", kw).or().like("code", kw).or().like("url", kw));
        }
        return wrapper;
    }
}
