package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ResendTaskCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ResendService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ResendTask;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ResendTaskQuery;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 补报任务 API（/api/mpt/rsms/v1/resend-tasks）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/resend-tasks")
public class ResendTaskController {

    private final ResendService resendService;

    @RequiresPermissions("iov:rsms:message:resend")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid ResendTaskCommand command) {
        ResendTask task = resendService.createTask(command, OperatorResolver.currentOperator());
        return ApiResponse.ok(RsmsWebAssembler.resendTaskDetailView(resendService.detail(task.getTaskId())));
    }

    @RequiresPermissions("iov:rsms:message:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "vin", required = false) String vin,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "targetId", required = false) String targetId) {
        ResendTaskQuery query = new ResendTaskQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setVin(vin);
        query.setStatus(status);
        query.setTargetId(targetId);
        return ApiResponse.ok(RsmsWebSupport.pageView(resendService.list(query), pageNum, pageSize,
                RsmsWebAssembler::resendTaskView));
    }

    @RequiresPermissions("iov:rsms:message:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") String id) {
        return ApiResponse.ok(RsmsWebAssembler.resendTaskDetailView(resendService.detail(id)));
    }
}
