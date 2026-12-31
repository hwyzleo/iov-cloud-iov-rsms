package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReportItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ReportItemQuery;

import java.util.List;

public interface InspectionReportItemRepository {
    List<InspectionReportItem> listByReportId(String reportId);
    PageSlice<InspectionReportItem> page(ReportItemQuery query);
    void insert(InspectionReportItem item);
    int deleteByReportId(String reportId);
    long countByReportId(String reportId);
}
