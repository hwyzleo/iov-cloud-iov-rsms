package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ReportQuery;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ReportRepository {
    void insert(InspectionReport report);

    void update(InspectionReport report);

    int softDelete(String reportId, Instant now, String operator);

    Optional<InspectionReport> findById(String reportId);

    Optional<InspectionReport> findById(Long id);

    PageSlice<InspectionReport> page(ReportQuery query);

    List<InspectionReport> list(ReportQuery query);
}
