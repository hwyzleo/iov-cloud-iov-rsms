package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ServerPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ServerPlatformAppService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 服务端平台（监管平台配置）管理 API（/api/mpt/rsms/v1/server-platforms）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/server-platforms")
public class ServerPlatformController {

    private final ServerPlatformAppService service;

    @RequiresPermissions("iov:rsms:serverPlatform:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "type", required = false) String type,
            @RequestParam(value = "enabled", required = false) Boolean enabled,
            @RequestParam(value = "accessStatus", required = false) String accessStatus) {
        ServerPlatformQuery query = new ServerPlatformQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setKeyword(keyword);
        query.setType(parseType(type));
        query.setEnabled(enabled);
        query.setAccessStatus(accessStatus);
        return ApiResponse.ok(RsmsWebSupport.pageView(service.list(query), pageNum, pageSize,
                RsmsWebAssembler::serverPlatformView));
    }

    @RequiresPermissions("iov:rsms:serverPlatform:list")
    @GetMapping("/options")
    public ApiResponse<List<Map<String, Object>>> options() {
        return ApiResponse.ok(service.options().stream().map(RsmsWebAssembler::serverPlatformOptionView).toList());
    }

    @RequiresPermissions("iov:rsms:serverPlatform:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") Long id) {
        return ApiResponse.ok(RsmsWebAssembler.serverPlatformView(service.detail(id)));
    }

    @RequiresPermissions("iov:rsms:serverPlatform:add")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid ServerPlatformCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.serverPlatformView(
                service.create(command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:serverPlatform:edit")
    @PutMapping("/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("id") Long id,
                                                   @RequestBody @Valid ServerPlatformCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.serverPlatformView(
                service.update(id, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:serverPlatform:delete")
    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable("id") Long id) {
        service.delete(id, OperatorResolver.currentOperator());
        return ApiResponse.ok(Map.of("deleted", true, "id", RsmsWebAssembler.id(id)));
    }

    @RequiresPermissions("iov:rsms:serverPlatform:test")
    @PostMapping("/{id}/action/test")
    public ApiResponse<ConnectivityResult> test(@PathVariable("id") Long id) {
        return ApiResponse.ok(service.testConnectivity(id, OperatorResolver.currentOperator()));
    }

    @RequiresPermissions("iov:rsms:serverPlatform:query")
    @GetMapping("/{id}/status")
    public ApiResponse<Map<String, Object>> status(@PathVariable("id") Long id) {
        return ApiResponse.ok(RsmsWebAssembler.idMap(service.status(id)));
    }

    private Integer parseType(String type) {
        if (type == null || type.isBlank()) return null;
        if (type.trim().matches("\\d+")) return Integer.parseInt(type.trim());
        Integer code = net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformType.codeOf(type);
        if (code == null) {
            throw new net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException(
                    net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode.INVALID_ARGUMENT, "type 非法");
        }
        return code;
    }
}
