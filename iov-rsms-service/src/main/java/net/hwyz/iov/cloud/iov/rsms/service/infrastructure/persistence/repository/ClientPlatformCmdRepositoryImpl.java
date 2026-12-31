package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformCmd;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformCmdRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.CommandQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.ClientPlatformCmdMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.ClientPlatformCmdPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ClientPlatformCmdRepositoryImpl implements ClientPlatformCmdRepository {

    private final ClientPlatformCmdMapper mapper;

    @Override
    public void insert(ClientPlatformCmd cmd) {
        ClientPlatformCmdPo po = PoConverter.copy(cmd, ClientPlatformCmdPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getStatus() == null) po.setStatus("PENDING");
        if (po.getRetryCount() == null) po.setRetryCount(0);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getRowValid() == null) po.setRowValid(true);
        mapper.insert(po);
        cmd.setId(po.getId());
    }

    @Override
    public void update(ClientPlatformCmd cmd) {
        ClientPlatformCmdPo po = PoConverter.copy(cmd, ClientPlatformCmdPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        mapper.update(po, new UpdateWrapper<ClientPlatformCmdPo>()
                .eq("command_id", cmd.getCommandId()).eq("row_valid", 1));
    }

    @Override
    public Optional<ClientPlatformCmd> findById(Long id) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformCmdPo>()
                .eq("id", id).eq("row_valid", 1))).map(po -> PoConverter.copy(po, ClientPlatformCmd::new));
    }

    @Override
    public Optional<ClientPlatformCmd> findByCommandId(String commandId) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<ClientPlatformCmdPo>()
                .eq("command_id", commandId).eq("row_valid", 1)))
                .map(po -> PoConverter.copy(po, ClientPlatformCmd::new));
    }

    @Override
    public PageSlice<ClientPlatformCmd> page(CommandQuery query) {
        QueryWrapper<ClientPlatformCmdPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1);
        if (query.getClientPlatformId() != null) wrapper.eq("client_platform_id", query.getClientPlatformId());
        if (StringUtils.hasText(query.getStatus())) wrapper.eq("status", query.getStatus().trim());
        if (StringUtils.hasText(query.getCmdType())) wrapper.eq("cmd_type", query.getCmdType().trim());
        long total = mapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("create_time").orderByDesc("id")
                .last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<ClientPlatformCmd> records = mapper.selectList(wrapper).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformCmd::new)).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<ClientPlatformCmd> listRecentByClientPlatformId(Long clientPlatformId, int limit) {
        return mapper.selectList(new QueryWrapper<ClientPlatformCmdPo>()
                        .eq("client_platform_id", clientPlatformId).eq("row_valid", 1)
                        .orderByDesc("create_time").orderByDesc("id").last("LIMIT " + Math.max(1, limit))).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformCmd::new)).collect(Collectors.toList());
    }

    @Override
    public List<ClientPlatformCmd> listByStatusAndTypes(String status, List<String> cmdTypes) {
        QueryWrapper<ClientPlatformCmdPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1).eq("status", status);
        if (cmdTypes != null && !cmdTypes.isEmpty()) wrapper.in("cmd_type", cmdTypes);
        return mapper.selectList(wrapper.orderByAsc("create_time")).stream()
                .map(po -> PoConverter.copy(po, ClientPlatformCmd::new)).collect(Collectors.toList());
    }

    @Override
    public long countByClientPlatformId(Long clientPlatformId) {
        return mapper.selectCount(new QueryWrapper<ClientPlatformCmdPo>()
                .eq("client_platform_id", clientPlatformId).eq("row_valid", 1));
    }
}
