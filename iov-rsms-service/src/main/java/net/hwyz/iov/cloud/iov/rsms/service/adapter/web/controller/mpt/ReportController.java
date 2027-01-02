package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ReportGenerateCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ReportAppService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ReportGenerationService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.InspectionReport;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ReportQuery;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 国标检测报告 API（/api/mpt/rsms/v1/reports）。
 */
@RestController
@RequestMapping("/api/mpt/rsms/v1/reports")
public class ReportController {

    private final ReportAppService reportAppService;
    private final ReportGenerationService reportGenerationService;

    @Autowired
    public ReportController(ReportAppService reportAppService,
                            ReportGenerationService reportGenerationService) {
        this.reportAppService = reportAppService;
        this.reportGenerationService = reportGenerationService;
    }

    /** 兼容既有装配/测试的便捷构造函数。 */
    public ReportController(ReportAppService reportAppService) {
        this(reportAppService, null);
    }

    @RequiresPermissions("iov:rsms:report:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "standardVersion", required = false) String standardVersion,
            @RequestParam(value = "testObject", required = false) String testObject,
            @RequestParam(value = "modelCode", required = false) String modelCode,
            @RequestParam(value = "reportType", required = false) String reportType,
            @RequestParam(value = "result", required = false) String result,
            @RequestParam(value = "keyword", required = false) String keyword) {
        ReportQuery query = buildQuery(pageNum, pageSize, standardVersion, testObject, modelCode,
                reportType, result, keyword);
        return ApiResponse.ok(RsmsWebSupport.pageView(reportAppService.list(query), pageNum, pageSize,
                RsmsWebAssembler::reportView));
    }

    @RequiresPermissions("iov:rsms:report:export")
    @GetMapping("/export")
    public ApiResponse<List<Map<String, Object>>> export(
            @RequestParam(value = "standardVersion", required = false) String standardVersion,
            @RequestParam(value = "testObject", required = false) String testObject,
            @RequestParam(value = "modelCode", required = false) String modelCode,
            @RequestParam(value = "reportType", required = false) String reportType,
            @RequestParam(value = "result", required = false) String result,
            @RequestParam(value = "keyword", required = false) String keyword) {
        ReportQuery query = buildQuery(null, null, standardVersion, testObject, modelCode,
                reportType, result, keyword);
        List<InspectionReport> records = reportAppService.export(query, OperatorResolver.currentOperator());
        return ApiResponse.ok(records.stream().map(RsmsWebAssembler::reportView).toList());
    }

    @RequiresPermissions("iov:rsms:report:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") String id) {
        return ApiResponse.ok(RsmsWebAssembler.reportView(reportAppService.detail(id)));
    }

    @RequiresPermissions("iov:rsms:report:add")
    @PostMapping("/generate")
    public ApiResponse<Map<String, Object>> generate(@RequestBody(required = false) ReportGenerateCommand command) {
        return ApiResponse.ok(reportGenerationService.generate(command, OperatorResolver.currentOperator()));
    }

    @RequiresPermissions("iov:rsms:report:add")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid ReportCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.reportView(reportAppService.create(
                command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:report:edit")
    @PutMapping("/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("id") String id,
                                                   @RequestBody @Valid ReportCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.reportView(reportAppService.update(
                id, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:report:delete")
    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable("id") String id) {
        reportAppService.delete(id, OperatorResolver.currentOperator());
        return ApiResponse.ok(Map.of("deleted", true, "id", id));
    }

    private ReportQuery buildQuery(Integer pageNum, Integer pageSize, String standardVersion, String testObject,
                                   String modelCode, String reportType, String result, String keyword) {
        ReportQuery query = new ReportQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setStandardVersion(standardVersion);
        query.setTestObject(testObject);
        query.setModelCode(modelCode);
        query.setReportType(reportType);
        query.setResult(result);
        query.setKeyword(keyword);
        return query;
    }
}
