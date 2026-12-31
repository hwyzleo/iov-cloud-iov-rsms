package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RequestParseSupport;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.AlarmHandleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AlarmAppService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.AlarmQuery;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 国标报警历史 API（/api/mpt/rsms/v1/alarms）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/alarms")
public class AlarmController {

    private final AlarmAppService alarmAppService;

    @RequiresPermissions("iov:rsms:alarm:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "level", required = false) Integer level,
            @RequestParam(value = "alarmType", required = false) String alarmType,
            @RequestParam(value = "occurStart", required = false) String occurStart,
            @RequestParam(value = "occurEnd", required = false) String occurEnd,
            @RequestParam(value = "clearStart", required = false) String clearStart,
            @RequestParam(value = "clearEnd", required = false) String clearEnd,
            @RequestParam(value = "deliveryStatus", required = false) String deliveryStatus,
            @RequestParam(value = "handled", required = false) Boolean handled) {
        AlarmQuery query = buildQuery(pageNum, pageSize, vin, level, alarmType, occurStart, occurEnd,
                clearStart, clearEnd, deliveryStatus, handled);
        return ApiResponse.ok(RsmsWebSupport.pageView(alarmAppService.list(query), pageNum, pageSize,
                RsmsWebAssembler::alarmSummaryView));
    }

    @RequiresPermissions("iov:rsms:alarm:export")
    @GetMapping("/export")
    public ApiResponse<List<Map<String, Object>>> export(
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "level", required = false) Integer level,
            @RequestParam(value = "alarmType", required = false) String alarmType,
            @RequestParam(value = "occurStart", required = false) String occurStart,
            @RequestParam(value = "occurEnd", required = false) String occurEnd,
            @RequestParam(value = "clearStart", required = false) String clearStart,
            @RequestParam(value = "clearEnd", required = false) String clearEnd,
            @RequestParam(value = "deliveryStatus", required = false) String deliveryStatus,
            @RequestParam(value = "handled", required = false) Boolean handled) {
        AlarmQuery query = buildQuery(null, null, vin, level, alarmType, occurStart, occurEnd,
                clearStart, clearEnd, deliveryStatus, handled);
        List<AlarmEvent> records = alarmAppService.export(query, OperatorResolver.currentOperator());
        return ApiResponse.ok(records.stream().map(RsmsWebAssembler::alarmSummaryView).toList());
    }

    @RequiresPermissions("iov:rsms:alarm:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") String id) {
        return ApiResponse.ok(RsmsWebAssembler.alarmDetailView(alarmAppService.detail(id)));
    }

    @RequiresPermissions("iov:rsms:alarm:handle")
    @PostMapping("/{id}/action/handle")
    public ApiResponse<Map<String, Object>> handle(@PathVariable("id") String id,
                                                   @RequestBody @Valid AlarmHandleCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.alarmDetailView(
                alarmAppService.handle(id, command, OperatorResolver.currentOperator())));
    }

    private AlarmQuery buildQuery(Integer pageNum, Integer pageSize, String vin, Integer level, String alarmType,
                                  String occurStart, String occurEnd, String clearStart, String clearEnd,
                                  String deliveryStatus, Boolean handled) {
        AlarmQuery query = new AlarmQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setVin(vin);
        query.setLevel(level);
        query.setAlarmType(alarmType);
        query.setOccurStart(RequestParseSupport.parseInstant(occurStart, "occurStart"));
        query.setOccurEnd(RequestParseSupport.parseInstant(occurEnd, "occurEnd"));
        query.setClearStart(RequestParseSupport.parseInstant(clearStart, "clearStart"));
        query.setClearEnd(RequestParseSupport.parseInstant(clearEnd, "clearEnd"));
        query.setDeliveryStatus(deliveryStatus);
        query.setHandled(handled);
        return query;
    }
}
