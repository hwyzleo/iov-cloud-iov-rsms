package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.VehicleAppService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 上报车辆准入管理 API（/api/mpt/rsms/v1/vehicles）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/vehicles")
public class VehicleController {

    private final VehicleAppService vehicleAppService;

    @RequiresPermissions("iov:rsms:vehicle:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "modelCode", required = false) String modelCode,
            @RequestParam(value = "terminalId", required = false) String terminalId,
            @RequestParam(value = "regionCode", required = false) String regionCode,
            @RequestParam(value = "accessStatus", required = false) String accessStatus,
            @RequestParam(value = "reportStatus", required = false) String reportStatus) {
        VehicleQuery query = new VehicleQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setVin(vin);
        query.setModelCode(modelCode);
        query.setTerminalId(terminalId);
        query.setRegionCode(regionCode);
        query.setAccessStatus(accessStatus);
        query.setReportStatus(reportStatus);
        return ApiResponse.ok(RsmsWebSupport.pageView(vehicleAppService.list(query), pageNum, pageSize,
                RsmsWebAssembler::vehicleView));
    }

    @RequiresPermissions("iov:rsms:vehicle:export")
    @GetMapping("/export")
    public ApiResponse<List<Map<String, Object>>> export(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "modelCode", required = false) String modelCode,
            @RequestParam(value = "terminalId", required = false) String terminalId,
            @RequestParam(value = "regionCode", required = false) String regionCode,
            @RequestParam(value = "accessStatus", required = false) String accessStatus,
            @RequestParam(value = "reportStatus", required = false) String reportStatus) {
        VehicleQuery query = new VehicleQuery();
        query.setVin(vin);
        query.setModelCode(modelCode);
        query.setTerminalId(terminalId);
        query.setRegionCode(regionCode);
        query.setAccessStatus(accessStatus);
        query.setReportStatus(reportStatus);
        return ApiResponse.ok(vehicleAppService.export(query, OperatorResolver.currentOperator()).stream()
                .map(RsmsWebAssembler::vehicleView).toList());
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("vin") String vin) {
        return ApiResponse.ok(RsmsWebAssembler.vehicleDetailView(vehicleAppService.detail(vin)));
    }

    @RequiresPermissions("iov:rsms:vehicle:add")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid VehicleCommand command) {
        VehicleDetail detail = vehicleAppService.create(command, OperatorResolver.currentOperator());
        return ApiResponse.ok(RsmsWebAssembler.vehicleDetailView(detail));
    }

    @RequiresPermissions("iov:rsms:vehicle:edit")
    @PutMapping("/{vin}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("vin") String vin,
                                                   @RequestBody VehicleCommand command) {
        VehicleDetail detail = vehicleAppService.update(vin, command, OperatorResolver.currentOperator());
        return ApiResponse.ok(RsmsWebAssembler.vehicleDetailView(detail));
    }

    @RequiresPermissions("iov:rsms:vehicle:query")
    @GetMapping("/{vin}/history")
    public ApiResponse<List<Map<String, Object>>> history(@PathVariable("vin") String vin) {
        List<VehicleHistory> history = vehicleAppService.history(vin);
        return ApiResponse.ok(history.stream().map(RsmsWebAssembler::historyView).toList());
    }
}
