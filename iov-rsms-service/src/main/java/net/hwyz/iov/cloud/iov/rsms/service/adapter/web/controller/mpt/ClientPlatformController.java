package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.PlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.PlatformAppService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformRole;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.PlatformQuery;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 客户端平台管理 API（/api/mpt/rsms/v1/client-platforms，platformType=NATIONAL/LOCAL）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/client-platforms")
public class ClientPlatformController {

    private final PlatformAppService platformAppService;

    @RequiresPermissions("iov:rsms:clientPlatform:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "regionCode", required = false) String regionCode,
            @RequestParam(value = "enabled", required = false) Boolean enabled,
            @RequestParam(value = "accessStatus", required = false) String accessStatus,
            @RequestParam(value = "platformType", required = false) String platformType) {
        PlatformQuery query = new PlatformQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setKeyword(keyword);
        query.setRegionCode(regionCode);
        query.setEnabled(enabled);
        query.setAccessStatus(accessStatus);
        query.setPlatformType(platformType);
        return ApiResponse.ok(RsmsWebSupport.pageView(
                platformAppService.list(PlatformRole.CLIENT, query), pageNum, pageSize,
                RsmsWebAssembler::platformView));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") String id) {
        return ApiResponse.ok(RsmsWebAssembler.platformView(platformAppService.detail(PlatformRole.CLIENT, id)));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:add")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid PlatformCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.platformView(platformAppService.create(
                PlatformRole.CLIENT, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PutMapping("/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("id") String id,
                                                   @RequestBody @Valid PlatformCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.platformView(platformAppService.update(
                PlatformRole.CLIENT, id, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:delete")
    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable("id") String id) {
        platformAppService.delete(PlatformRole.CLIENT, id, OperatorResolver.currentOperator());
        return ApiResponse.ok(Map.of("deleted", true, "id", id));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:test")
    @PostMapping("/{id}/action/test")
    public ApiResponse<ConnectivityResult> test(@PathVariable("id") String id) {
        return ApiResponse.ok(platformAppService.testConnectivity(PlatformRole.CLIENT, id,
                OperatorResolver.currentOperator()));
    }
}
