package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ClientPlatformMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ClientPlatformPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ClientPlatformRepositoryImpl implements ClientPlatformRepository {

    private final ClientPlatformMapper mapper;

    @Override
    public PageSlice<ClientPlatform> page(ClientPlatformQuery query) {
        QueryWrapper<ClientPlatformPo> wrapper = conditions(query);
        long total = mapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("create_time").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<ClientPlatform> records = mapper.selectList(wrapper).stream().map(this::toDomain).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<ClientPlatform> list(ClientPlatformQuery query) {
        return mapper.selectList(conditions(query).orderByDesc("create_time")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<ClientPlatform> listAll() {
        return mapper.selectList(new QueryWrapper<ClientPlatformPo>().eq("row_valid", 1)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<ClientPlatform> listByIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return List.of();
        return mapper.selectList(new QueryWrapper<ClientPlatformPo>().in("id", ids).eq("row_valid", 1)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<ClientPlatform> findById(Long id) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformPo>()
                .eq("id", id).eq("row_valid", 1))).map(this::toDomain);
    }

    @Override
    public Optional<ClientPlatform> findByServerAndUniqueCode(String serverPlatformCode, String uniqueCode) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformPo>()
                .eq("server_platform_code", serverPlatformCode).eq("unique_code", uniqueCode)
                .eq("row_valid", 1))).map(this::toDomain);
    }

    @Override
    public List<ClientPlatform> listByServerPlatformCode(String serverPlatformCode) {
        return mapper.selectList(new QueryWrapper<ClientPlatformPo>()
                        .eq("server_platform_code", serverPlatformCode).eq("row_valid", 1)).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public void insert(ClientPlatform platform) {
        ClientPlatformPo po = PoConverter.copy(platform, ClientPlatformPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getRowValid() == null) po.setRowValid(true);
        mapper.insert(po);
        platform.setId(po.getId());
    }

    @Override
    public int update(ClientPlatform platform, int expectedRowVersion) {
        ClientPlatformPo po = PoConverter.copy(platform, ClientPlatformPo::new);
        po.setId(null);
        po.setRowVersion(expectedRowVersion + 1);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        return mapper.update(po, new UpdateWrapper<ClientPlatformPo>()
                .eq("id", platform.getId()).eq("row_version", expectedRowVersion).eq("row_valid", 1));
    }

    @Override
    public int softDelete(Long id, Instant now, String operator) {
        return mapper.update(null, new UpdateWrapper<ClientPlatformPo>()
                .eq("id", id).eq("row_valid", 1)
                .set("row_valid", 0).set("update_time", now).set("update_by", operator));
    }

    private ClientPlatform toDomain(ClientPlatformPo po) {
        return PoConverter.copy(po, ClientPlatform::new);
    }

    private QueryWrapper<ClientPlatformPo> conditions(ClientPlatformQuery query) {
        QueryWrapper<ClientPlatformPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1);
        if (StringUtils.hasText(query.getServerPlatformCode())) wrapper.eq("server_platform_code", query.getServerPlatformCode().trim());
        if (StringUtils.hasText(query.getUniqueCode())) wrapper.like("unique_code", query.getUniqueCode().trim());
        if (query.getEnable() != null) wrapper.eq("enable", query.getEnable() ? 1 : 0);
        if (StringUtils.hasText(query.getAccessStatus())) wrapper.eq("access_status", query.getAccessStatus().trim());
        if (StringUtils.hasText(query.getKeyword())) {
            String kw = query.getKeyword().trim();
            wrapper.and(w -> w.like("unique_code", kw).or().like("hostname", kw)
                    .or().like("server_platform_code", kw).or().like("description", kw));
        }
        return wrapper;
    }
}
