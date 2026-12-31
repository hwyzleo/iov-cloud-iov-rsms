package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.PlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.PlatformCredentialMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.PlatformTargetMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.PlatformCredentialPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.PlatformTargetPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class PlatformRepositoryImpl implements PlatformRepository {

    private final PlatformTargetMapper targetMapper;
    private final PlatformCredentialMapper credentialMapper;

    @Override
    public PageSlice<PlatformTarget> pagePlatforms(PlatformQuery query) {
        QueryWrapper<PlatformTargetPo> wrapper = conditions(query);
        long total = targetMapper.selectCount(wrapper);
        int pageNum = normalizePage(query.getPageNum());
        int pageSize = normalizeSize(query.getPageSize());
        wrapper.orderByDesc("create_time").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<PlatformTarget> records = targetMapper.selectList(wrapper).stream()
                .map(this::toDomain).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<PlatformTarget> listPlatforms(PlatformQuery query) {
        return targetMapper.selectList(conditions(query).orderByDesc("create_time")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<PlatformTarget> findPlatformById(String targetId) {
        return Optional.ofNullable(targetMapper.selectOne(new QueryWrapper<PlatformTargetPo>()
                        .eq("target_id", targetId).eq("deleted", 0)))
                .map(this::toDomain);
    }

    @Override
    public Optional<PlatformTarget> findPlatformByCode(String role, String code) {
        return Optional.ofNullable(targetMapper.selectOne(new QueryWrapper<PlatformTargetPo>()
                        .eq("platform_role", role).eq("code", code).eq("deleted", 0)))
                .map(this::toDomain);
    }

    @Override
    public List<PlatformTarget> findPlatformsByIds(Collection<String> targetIds) {
        if (targetIds == null || targetIds.isEmpty()) {
            return List.of();
        }
        return targetMapper.selectList(new QueryWrapper<PlatformTargetPo>()
                        .in("target_id", targetIds).eq("deleted", 0)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<PlatformTarget> listAllPlatforms() {
        return targetMapper.selectList(new QueryWrapper<PlatformTargetPo>().eq("deleted", 0)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public void insertPlatform(PlatformTarget target) {
        PlatformTargetPo po = PoConverter.copy(target, PlatformTargetPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getDeleted() == null) po.setDeleted(false);
        if (po.getEnabled() == null) po.setEnabled(true);
        targetMapper.insert(po);
    }

    @Override
    public int updatePlatform(PlatformTarget target, int expectedRowVersion) {
        PlatformTargetPo po = PoConverter.copy(target, PlatformTargetPo::new);
        po.setId(null);
        po.setRowVersion(expectedRowVersion + 1);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        return targetMapper.update(po, new UpdateWrapper<PlatformTargetPo>()
                .eq("target_id", target.getTargetId()).eq("row_version", expectedRowVersion).eq("deleted", 0));
    }

    @Override
    public int softDeletePlatform(String targetId, Instant now, String operator) {
        return targetMapper.update(null, new UpdateWrapper<PlatformTargetPo>()
                .eq("target_id", targetId).eq("deleted", 0)
                .set("deleted", 1).set("update_time", now).set("update_by", operator));
    }

    @Override
    public Optional<PlatformCredential> findCredentialByRef(String credentialRef) {
        return Optional.ofNullable(credentialMapper.selectOne(new QueryWrapper<PlatformCredentialPo>()
                        .eq("credential_ref", credentialRef)))
                .map(po -> PoConverter.copy(po, PlatformCredential::new));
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

    private PlatformTarget toDomain(PlatformTargetPo po) {
        return PoConverter.copy(po, PlatformTarget::new);
    }

    private QueryWrapper<PlatformTargetPo> conditions(PlatformQuery query) {
        QueryWrapper<PlatformTargetPo> wrapper = new QueryWrapper<>();
        wrapper.eq("deleted", 0);
        if (StringUtils.hasText(query.getRole())) {
            wrapper.eq("platform_role", query.getRole());
        }
        if (StringUtils.hasText(query.getPlatformType())) {
            wrapper.eq("platform_type", query.getPlatformType());
        }
        if (StringUtils.hasText(query.getRegionCode())) {
            wrapper.eq("region_code", query.getRegionCode());
        }
        if (query.getEnabled() != null) {
            wrapper.eq("enabled", query.getEnabled() ? 1 : 0);
        }
        if (StringUtils.hasText(query.getAccessStatus())) {
            wrapper.eq("access_status", query.getAccessStatus());
        }
        if (StringUtils.hasText(query.getKeyword())) {
            String kw = query.getKeyword().trim();
            wrapper.and(w -> w.like("name", kw).or().like("code", kw).or().like("endpoint_url", kw));
        }
        return wrapper;
    }

    private int normalizePage(Integer pageNum) {
        return pageNum == null || pageNum < 1 ? 1 : pageNum;
    }

    private int normalizeSize(Integer pageSize) {
        if (pageSize == null || pageSize < 1) return 20;
        return Math.min(pageSize, 200);
    }
}
