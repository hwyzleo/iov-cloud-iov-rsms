package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ReportRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ReportQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.InspectionReportMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.InspectionReportPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class ReportRepositoryImpl implements ReportRepository {

    private final InspectionReportMapper mapper;

    @Override
    public void insert(InspectionReport report) {
        InspectionReportPo po = PoConverter.copy(report, InspectionReportPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getDeleted() == null) po.setDeleted(false);
        mapper.insert(po);
    }

    @Override
    public void update(InspectionReport report) {
        InspectionReportPo po = PoConverter.copy(report, InspectionReportPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        mapper.update(po, new UpdateWrapper<InspectionReportPo>()
                .eq("report_id", report.getReportId()).eq("deleted", 0));
    }

    @Override
    public int softDelete(String reportId, Instant now, String operator) {
        return mapper.update(null, new UpdateWrapper<InspectionReportPo>()
                .eq("report_id", reportId).eq("deleted", 0)
                .set("deleted", 1).set("update_time", now).set("update_by", operator));
    }

    @Override
    public Optional<InspectionReport> findById(String reportId) {
        return Optional.ofNullable(mapper.selectOne(new QueryWrapper<InspectionReportPo>()
                        .eq("report_id", reportId).eq("deleted", 0)))
                .map(po -> PoConverter.copy(po, InspectionReport::new));
    }

    @Override
    public Optional<InspectionReport> findById(Long id) {
        if (id == null) return Optional.empty();
        InspectionReportPo po = mapper.selectById(id);
        if (po == null || Boolean.TRUE.equals(po.getDeleted())) return Optional.empty();
        return Optional.of(PoConverter.copy(po, InspectionReport::new));
    }

    @Override
    public PageSlice<InspectionReport> page(ReportQuery query) {
        QueryWrapper<InspectionReportPo> wrapper = conditions(query);
        long total = mapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("create_time").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<InspectionReport> records = mapper.selectList(wrapper).stream()
                .map(po -> PoConverter.copy(po, InspectionReport::new)).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<InspectionReport> list(ReportQuery query) {
        return mapper.selectList(conditions(query).orderByDesc("create_time")).stream()
                .map(po -> PoConverter.copy(po, InspectionReport::new)).collect(Collectors.toList());
    }

    private QueryWrapper<InspectionReportPo> conditions(ReportQuery query) {
        QueryWrapper<InspectionReportPo> wrapper = new QueryWrapper<>();
        wrapper.eq("deleted", 0);
        if (StringUtils.hasText(query.getStandardVersion())) wrapper.eq("standard_version", query.getStandardVersion().trim());
        if (StringUtils.hasText(query.getTestObject())) wrapper.like("test_object", query.getTestObject().trim());
        if (StringUtils.hasText(query.getModelCode())) wrapper.eq("model_code", query.getModelCode().trim());
        if (StringUtils.hasText(query.getReportType())) wrapper.eq("report_type", query.getReportType().trim());
        if (StringUtils.hasText(query.getResult())) wrapper.eq("result", query.getResult().trim());
        if (StringUtils.hasText(query.getKeyword())) {
            String kw = query.getKeyword().trim();
            wrapper.and(w -> w.like("test_object", kw).or().like("model_code", kw)
                    .or().like("standard_version", kw).or().like("result", kw));
        }
        return wrapper;
    }
}
