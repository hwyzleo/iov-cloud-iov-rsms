package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReportItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.InspectionReportItemRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ReportItemQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.InspectionReportItemMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.InspectionReportItemPo;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class InspectionReportItemRepositoryImpl implements InspectionReportItemRepository {

    private final InspectionReportItemMapper mapper;

    @Override
    public List<InspectionReportItem> listByReportId(String reportId) {
        return mapper.selectList(new QueryWrapper<InspectionReportItemPo>()
                        .eq("report_id", reportId).eq("row_valid", 1).orderByAsc("id")).stream()
                .map(po -> PoConverter.copy(po, InspectionReportItem::new)).collect(Collectors.toList());
    }

    @Override
    public PageSlice<InspectionReportItem> page(ReportItemQuery query) {
        QueryWrapper<InspectionReportItemPo> wrapper = new QueryWrapper<>();
        wrapper.eq("row_valid", 1);
        if (query.getReportId() != null) wrapper.eq("report_id", query.getReportId());
        long total = mapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByAsc("id").last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<InspectionReportItem> records = mapper.selectList(wrapper).stream()
                .map(po -> PoConverter.copy(po, InspectionReportItem::new)).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public void insert(InspectionReportItem item) {
        InspectionReportItemPo po = PoConverter.copy(item, InspectionReportItemPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getRowVersion() == null) po.setRowVersion(1);
        if (po.getRowValid() == null) po.setRowValid(true);
        mapper.insert(po);
        item.setId(po.getId());
    }

    @Override
    public int deleteByReportId(String reportId) {
        return mapper.update(null, new UpdateWrapper<InspectionReportItemPo>()
                .eq("report_id", reportId).eq("row_valid", 1)
                .set("row_valid", 0).set("update_time", Instant.now()));
    }

    @Override
    public long countByReportId(String reportId) {
        return mapper.selectCount(new QueryWrapper<InspectionReportItemPo>()
                .eq("report_id", reportId).eq("row_valid", 1));
    }
}
