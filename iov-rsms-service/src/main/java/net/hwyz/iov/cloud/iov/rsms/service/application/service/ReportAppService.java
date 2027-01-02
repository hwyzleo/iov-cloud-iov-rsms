package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportItemCommand;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ReportType;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.IdGenerator;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReportItem;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.InspectionReportItemRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ReportRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ReportQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 国标检测报告管理（INTERNAL/PLATFORM_JOINT/THIRD_PARTY）。
 */
@Service
@RequiredArgsConstructor
public class ReportAppService {

    private final ReportRepository reportRepository;
    private final InspectionReportItemRepository reportItemRepository;
    private final AuditService auditService;
    private final OpsProperties opsProperties;

    public PageSlice<InspectionReport> list(ReportQuery query) {
        PageSlice<InspectionReport> page = reportRepository.page(query);
        for (InspectionReport report : page.getRecords()) {
            report.setItemCount((int) reportItemRepository.countByReportId(report.getReportId()));
        }
        return page;
    }

    public InspectionReport requireReport(String key) {
        String lookup = key == null ? "" : key.trim();
        Optional<InspectionReport> found = StringUtils.hasText(lookup)
                ? reportRepository.findById(lookup) : Optional.empty();
        if (found.isEmpty() && lookup.matches("\\d+")) {
            try {
                found = reportRepository.findById(Long.parseLong(lookup));
            } catch (NumberFormatException ignored) {
                // 超出 Long 范围按不存在处理
            }
        }
        return found.orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND,
                "检测报告不存在: " + key));
    }

    public InspectionReport detail(String id) {
        InspectionReport report = requireReport(id);
        List<InspectionReportItem> items = reportItemRepository.listByReportId(report.getReportId());
        report.setItems(items);
        report.setItemCount(items.size());
        return report;
    }

    public InspectionReport create(ReportCommand command, String operator) {
        validate(command);
        Instant now = Instant.now();
        InspectionReport report = InspectionReport.builder()
                .reportId(IdGenerator.next("RPT"))
                .standardVersion(command.getStandardVersion().trim())
                .testObject(command.getTestObject().trim())
                .modelCode(trimToNull(command.getModelCode()))
                .environment(command.getEnvironment())
                .cases(command.getCases())
                .result(command.getResult().trim())
                .evidence(command.getEvidence())
                .defects(command.getDefects())
                .reportFile(command.getReportFile())
                .reportType(normalizeReportType(command.getReportType()))
                .deleted(false)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .build();
        reportRepository.insert(report);
        saveItems(report.getReportId(), command.getItems(), operator);
        report.setItems(reportItemRepository.listByReportId(report.getReportId()));
        report.setItemCount(report.getItems().size());
        auditService.success(operator, "REPORT_CREATE", "REPORT", report.getReportId(), null, report);
        return report;
    }

    public InspectionReport update(String id, ReportCommand command, String operator) {
        validate(command);
        InspectionReport existing = requireReport(id);
        String reportId = existing.getReportId();
        InspectionReport before = new InspectionReport();
        BeanUtils.copyProperties(existing, before);
        existing.setStandardVersion(command.getStandardVersion().trim());
        existing.setTestObject(command.getTestObject().trim());
        if (command.getModelCode() != null) existing.setModelCode(trimToNull(command.getModelCode()));
        if (command.getEnvironment() != null) existing.setEnvironment(command.getEnvironment());
        if (command.getCases() != null) existing.setCases(command.getCases());
        existing.setResult(command.getResult().trim());
        if (command.getEvidence() != null) existing.setEvidence(command.getEvidence());
        if (command.getDefects() != null) existing.setDefects(command.getDefects());
        if (command.getReportFile() != null) existing.setReportFile(command.getReportFile());
        existing.setReportType(normalizeReportType(command.getReportType()));
        existing.setUpdateTime(Instant.now());
        existing.setUpdateBy(operator);
        reportRepository.update(existing);
        if (command.getItems() != null) {
            reportItemRepository.deleteByReportId(reportId);
            saveItems(reportId, command.getItems(), operator);
        }
        existing.setItems(reportItemRepository.listByReportId(reportId));
        existing.setItemCount(existing.getItems().size());
        auditService.success(operator, "REPORT_UPDATE", "REPORT", reportId, before, existing);
        return existing;
    }

    public void delete(String id, String operator) {
        InspectionReport existing = requireReport(id);
        String reportId = existing.getReportId();
        int updated = reportRepository.softDelete(reportId, Instant.now(), operator);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.NOT_FOUND, "检测报告不存在或已删除: " + reportId);
        }
        auditService.success(operator, "REPORT_DELETE", "REPORT", reportId, existing, null);
    }

    public List<InspectionReport> export(ReportQuery query, String operator) {
        List<InspectionReport> records = reportRepository.list(query);
        if (records.size() > opsProperties.getExportMaxRows()) {
            records = new ArrayList<>(records.subList(0, opsProperties.getExportMaxRows()));
        }
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("filter", query);
        audit.put("count", records.size());
        auditService.success(operator, "REPORT_EXPORT", "REPORT", null, null, audit);
        return records;
    }

    private void saveItems(String reportId, List<ReportItemCommand> items, String operator) {
        if (items == null) return;
        Instant now = Instant.now();
        for (ReportItemCommand item : items) {
            if (item == null) continue;
            reportItemRepository.insert(InspectionReportItem.builder()
                    .reportId(reportId)
                    .itemCategory(trimToNull(item.getItemCategory()))
                    .itemType(trimToNull(item.getItemType()))
                    .itemCode(trimToNull(item.getItemCode()))
                    .totalDataCount(item.getTotalDataCount() == null ? 0 : item.getTotalDataCount())
                    .errorDataCount(item.getErrorDataCount() == null ? 0 : item.getErrorDataCount())
                    .totalVehicleCount(item.getTotalVehicleCount() == null ? 0 : item.getTotalVehicleCount())
                    .errorVehicleCount(item.getErrorVehicleCount() == null ? 0 : item.getErrorVehicleCount())
                    .description(item.getDescription())
                    .rowVersion(1)
                    .createTime(now)
                    .updateTime(now)
                    .createBy(operator)
                    .updateBy(operator)
                    .rowValid(true)
                    .build());
        }
    }

    private void validate(ReportCommand command) {
        if (command == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        }
        if (!StringUtils.hasText(command.getStandardVersion())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "standardVersion 不能为空");
        }
        if (!StringUtils.hasText(command.getTestObject())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "testObject 不能为空");
        }
        if (!StringUtils.hasText(command.getResult())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "result 不能为空");
        }
        normalizeReportType(command.getReportType());
    }

    private String normalizeReportType(String value) {
        if (!StringUtils.hasText(value)) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "reportType 不能为空");
        }
        try {
            return ReportType.valueOf(value.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT,
                    "reportType 非法（仅支持 INTERNAL/PLATFORM_JOINT/THIRD_PARTY）");
        }
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
