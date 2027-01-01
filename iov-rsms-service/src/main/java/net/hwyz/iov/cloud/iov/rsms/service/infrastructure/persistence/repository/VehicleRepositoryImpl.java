package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.VehicleHistoryMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.VehicleAccessMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.VehicleTargetMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.VehicleHistoryPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.VehicleAccessPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.VehicleTargetPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class VehicleRepositoryImpl implements VehicleRepository {

    private final VehicleAccessMapper accessMapper;
    private final VehicleTargetMapper targetMapper;
    private final VehicleHistoryMapper historyMapper;

    @Override
    public PageSlice<VehicleAccess> pageVehicles(VehicleQuery query) {
        QueryWrapper<VehicleAccessPo> wrapper = conditions(query);
        long total = accessMapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("update_time").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<VehicleAccess> records = accessMapper.selectList(wrapper).stream()
                .map(this::toDomain).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<VehicleAccess> listVehicles(VehicleQuery query) {
        return accessMapper.selectList(conditions(query).orderByDesc("update_time")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public Optional<VehicleAccess> findByVin(String vin) {
        return Optional.ofNullable(accessMapper.selectOne(new QueryWrapper<VehicleAccessPo>()
                        .eq("vin", vin).eq("deleted", 0)))
                .map(this::toDomain);
    }

    @Override
    public void insertVehicle(VehicleAccess vehicle) {
        VehicleAccessPo po = PoConverter.copy(vehicle, VehicleAccessPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getDeleted() == null) po.setDeleted(false);
        accessMapper.insert(po);
    }

    @Override
    public int updateVehicle(VehicleAccess vehicle, int expectedRowVersion) {
        Instant updateTime = vehicle.getUpdateTime() == null ? Instant.now() : vehicle.getUpdateTime();
        UpdateWrapper<VehicleAccessPo> wrapper = new UpdateWrapper<VehicleAccessPo>()
                .eq("vin", vehicle.getVin())
                .eq("row_version", expectedRowVersion)
                .eq("deleted", 0)
                .set("row_version", expectedRowVersion + 1)
                .set("update_time", updateTime);
        // 仅更新配置列，绝不覆盖并发写入的运行状态列（last_* / abnormal_reason）
        if (vehicle.getModelCode() != null) wrapper.set("model_code", vehicle.getModelCode());
        if (vehicle.getPowerType() != null) wrapper.set("power_type", vehicle.getPowerType());
        if (vehicle.getTerminalId() != null) wrapper.set("terminal_id", vehicle.getTerminalId());
        if (vehicle.getEnterpriseCode() != null) wrapper.set("enterprise_code", vehicle.getEnterpriseCode());
        if (vehicle.getRegionCode() != null) wrapper.set("region_code", vehicle.getRegionCode());
        if (vehicle.getProtocolVersion() != null) wrapper.set("protocol_version", vehicle.getProtocolVersion());
        if (vehicle.getAccessStatus() != null) wrapper.set("access_status", vehicle.getAccessStatus());
        if (vehicle.getEffectiveFrom() != null) wrapper.set("effective_from", vehicle.getEffectiveFrom());
        if (vehicle.getEffectiveTo() != null) wrapper.set("effective_to", vehicle.getEffectiveTo());
        if (vehicle.getUpdateBy() != null) wrapper.set("update_by", vehicle.getUpdateBy());
        return accessMapper.update(null, wrapper);
    }

    @Override
    public int updateRuntimeStatus(VehicleAccess vehicle) {
        Instant updateTime = vehicle.getUpdateTime() == null ? Instant.now() : vehicle.getUpdateTime();
        return accessMapper.update(null, new UpdateWrapper<VehicleAccessPo>()
                .eq("vin", vehicle.getVin())
                .eq("deleted", 0)
                .set("last_report_status", vehicle.getLastReportStatus())
                .set("last_sampling_time", vehicle.getLastSamplingTime())
                .set("last_receive_time", vehicle.getLastReceiveTime())
                .set("last_message_id", vehicle.getLastMessageId())
                .set("last_forward_time", vehicle.getLastForwardTime())
                .set("last_ack_time", vehicle.getLastAckTime())
                .set("abnormal_reason", vehicle.getAbnormalReason())
                .set("update_time", updateTime));
    }

    @Override
    public int updateVehicleSessionStatus(String vin, String reportStatus, String abnormalReason,
                                          Instant lastReceiveTime, Instant updateTime) {
        Instant at = updateTime == null ? Instant.now() : updateTime;
        UpdateWrapper<VehicleAccessPo> wrapper = new UpdateWrapper<VehicleAccessPo>()
                .eq("vin", vin)
                .eq("deleted", 0)
                .set("last_report_status", reportStatus)
                .set("abnormal_reason", abnormalReason)
                .set("update_time", at);
        if (lastReceiveTime != null) {
            wrapper.set("last_receive_time", lastReceiveTime);
        }
        return accessMapper.update(null, wrapper);
    }

    @Override
    public List<VehicleTarget> listTargetsByVin(String vin) {
        return targetMapper.selectList(new QueryWrapper<VehicleTargetPo>()
                        .eq("vin", vin).eq("active", 1).orderByAsc("target_id")).stream()
                .map(po -> PoConverter.copy(po, VehicleTarget::new)).collect(Collectors.toList());
    }

    @Override
    public List<VehicleTarget> listAllActiveVehicleTargets() {
        return targetMapper.selectList(new QueryWrapper<VehicleTargetPo>().eq("active", 1)).stream()
                .map(po -> PoConverter.copy(po, VehicleTarget::new)).collect(Collectors.toList());
    }

    @Override
    public void upsertTarget(VehicleTarget target) {
        VehicleTargetPo existing = targetMapper.selectOne(new QueryWrapper<VehicleTargetPo>()
                .eq("vin", target.getVin()).eq("target_id", target.getTargetId()));
        VehicleTargetPo po = PoConverter.copy(target, VehicleTargetPo::new);
        Instant now = Instant.now();
        if (existing == null) {
            if (po.getActive() == null) po.setActive(true);
            if (po.getCreateTime() == null) po.setCreateTime(now);
            if (po.getUpdateTime() == null) po.setUpdateTime(now);
            po.setId(null);
            targetMapper.insert(po);
        } else {
            po.setId(existing.getId());
            po.setCreateTime(existing.getCreateTime());
            po.setUpdateTime(now);
            targetMapper.updateById(po);
        }
    }

    @Override
    public void deactivateTargetsNotIn(String vin, List<String> keepTargetIds, Instant now) {
        UpdateWrapper<VehicleTargetPo> wrapper = new UpdateWrapper<VehicleTargetPo>()
                .eq("vin", vin).eq("active", 1).set("active", 0).set("update_time", now);
        if (keepTargetIds != null && !keepTargetIds.isEmpty()) {
            wrapper.notIn("target_id", keepTargetIds);
        }
        targetMapper.update(null, wrapper);
    }

    @Override
    public void insertHistory(VehicleHistory history) {
        VehicleHistoryPo po = PoConverter.copy(history, VehicleHistoryPo::new);
        if (po.getCreateTime() == null) po.setCreateTime(Instant.now());
        historyMapper.insert(po);
    }

    @Override
    public List<VehicleHistory> listHistory(String vin) {
        return historyMapper.selectList(new QueryWrapper<VehicleHistoryPo>()
                        .eq("vin", vin).orderByDesc("changed_at").orderByDesc("id")).stream()
                .map(po -> PoConverter.copy(po, VehicleHistory::new)).collect(Collectors.toList());
    }

    private VehicleAccess toDomain(VehicleAccessPo po) {
        return PoConverter.copy(po, VehicleAccess::new);
    }

    private QueryWrapper<VehicleAccessPo> conditions(VehicleQuery query) {
        QueryWrapper<VehicleAccessPo> wrapper = new QueryWrapper<>();
        wrapper.eq("deleted", 0);
        if (StringUtils.hasText(query.getVin())) wrapper.like("vin", query.getVin().trim());
        if (StringUtils.hasText(query.getModelCode())) wrapper.eq("model_code", query.getModelCode().trim());
        if (StringUtils.hasText(query.getTerminalId())) wrapper.eq("terminal_id", query.getTerminalId().trim());
        if (StringUtils.hasText(query.getRegionCode())) wrapper.eq("region_code", query.getRegionCode().trim());
        if (StringUtils.hasText(query.getAccessStatus())) wrapper.eq("access_status", query.getAccessStatus().trim());
        if (StringUtils.hasText(query.getReportStatus())) wrapper.eq("last_report_status", query.getReportStatus().trim());
        return wrapper;
    }
}
