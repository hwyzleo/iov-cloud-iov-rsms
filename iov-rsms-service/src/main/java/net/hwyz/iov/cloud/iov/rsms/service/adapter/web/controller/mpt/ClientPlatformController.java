package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.vo.PageView;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.RsmsWebSupport;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformAccountCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformCmdCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.ClientPlatformAppService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.CommandQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.LoginHistoryQuery;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 客户端平台（企业侧接入客户端实例）管理 API（/api/mpt/rsms/v1/client-platforms）。
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/client-platforms")
public class ClientPlatformController {

    private final ClientPlatformAppService service;

    @RequiresPermissions("iov:rsms:clientPlatform:list")
    @GetMapping
    public ApiResponse<PageView<Map<String, Object>>> list(
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "serverPlatformCode", required = false) String serverPlatformCode,
            @RequestParam(value = "uniqueCode", required = false) String uniqueCode,
            @RequestParam(value = "enable", required = false) Boolean enable,
            @RequestParam(value = "accessStatus", required = false) String accessStatus) {
        ClientPlatformQuery query = new ClientPlatformQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setKeyword(keyword);
        query.setServerPlatformCode(serverPlatformCode);
        query.setUniqueCode(uniqueCode);
        query.setEnable(enable);
        query.setAccessStatus(accessStatus);
        return ApiResponse.ok(RsmsWebSupport.pageView(service.list(query), pageNum, pageSize,
                RsmsWebAssembler::clientPlatformView));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:query")
    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") Long id) {
        return ApiResponse.ok(RsmsWebAssembler.clientPlatformView(service.detail(id)));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:add")
    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody @Valid ClientPlatformCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.clientPlatformView(
                service.create(command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PutMapping("/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("id") Long id,
                                                   @RequestBody @Valid ClientPlatformCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.clientPlatformView(
                service.update(id, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:delete")
    @DeleteMapping("/{id}")
    public ApiResponse<Map<String, Object>> delete(@PathVariable("id") Long id) {
        service.delete(id, OperatorResolver.currentOperator());
        return ApiResponse.ok(Map.of("deleted", true, "id", RsmsWebAssembler.id(id)));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:test")
    @PostMapping("/{id}/action/test")
    public ApiResponse<ConnectivityResult> test(@PathVariable("id") Long id) {
        return ApiResponse.ok(service.testConnectivity(id, OperatorResolver.currentOperator()));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PostMapping("/{id}/action/enable")
    public ApiResponse<Map<String, Object>> enable(@PathVariable("id") Long id) {
        return ApiResponse.ok(RsmsWebAssembler.clientPlatformView(
                service.setEnabled(id, true, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PostMapping("/{id}/action/disable")
    public ApiResponse<Map<String, Object>> disable(@PathVariable("id") Long id) {
        return ApiResponse.ok(RsmsWebAssembler.clientPlatformView(
                service.setEnabled(id, false, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:query")
    @GetMapping("/{id}/accounts")
    public ApiResponse<List<Map<String, Object>>> accounts(@PathVariable("id") Long id) {
        return ApiResponse.ok(service.listAccounts(id).stream().map(RsmsWebAssembler::accountView).toList());
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PostMapping("/{id}/accounts")
    public ApiResponse<Map<String, Object>> createAccount(@PathVariable("id") Long id,
                                                          @RequestBody @Valid ClientPlatformAccountCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.accountView(
                service.createAccount(id, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PutMapping("/{id}/accounts/{accountId}")
    public ApiResponse<Map<String, Object>> updateAccount(@PathVariable("id") Long id,
                                                          @PathVariable("accountId") Long accountId,
                                                          @RequestBody @Valid ClientPlatformAccountCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.accountView(
                service.updateAccount(id, accountId, command, OperatorResolver.currentOperator())));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @DeleteMapping("/{id}/accounts/{accountId}")
    public ApiResponse<Map<String, Object>> deleteAccount(@PathVariable("id") Long id,
                                                          @PathVariable("accountId") Long accountId) {
        service.deleteAccount(id, accountId, OperatorResolver.currentOperator());
        return ApiResponse.ok(Map.of("deleted", true, "id", RsmsWebAssembler.id(accountId)));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:query")
    @GetMapping("/{id}/login-history")
    public ApiResponse<PageView<Map<String, Object>>> loginHistory(
            @PathVariable("id") Long id,
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize) {
        LoginHistoryQuery query = new LoginHistoryQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        return ApiResponse.ok(RsmsWebSupport.pageView(service.loginHistory(id, query), pageNum, pageSize,
                RsmsWebAssembler::loginHistoryView));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:query")
    @GetMapping("/{id}/session")
    public ApiResponse<Map<String, Object>> session(@PathVariable("id") Long id) {
        return ApiResponse.ok(RsmsWebAssembler.sessionView(service.session(id)));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:query")
    @GetMapping("/{id}/commands")
    public ApiResponse<PageView<Map<String, Object>>> commands(
            @PathVariable("id") Long id,
            @RequestParam(value = "pageNum", required = false) Integer pageNum,
            @RequestParam(value = "pageSize", required = false) Integer pageSize,
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "cmdType", required = false) String cmdType) {
        CommandQuery query = new CommandQuery();
        query.setPageNum(RsmsWebSupport.pageNum(pageNum));
        query.setPageSize(RsmsWebSupport.pageSize(pageSize));
        query.setStatus(status);
        query.setCmdType(cmdType);
        return ApiResponse.ok(RsmsWebSupport.pageView(service.commands(id, query), pageNum, pageSize,
                RsmsWebAssembler::commandView));
    }

    @RequiresPermissions("iov:rsms:clientPlatform:edit")
    @PostMapping("/{id}/commands")
    public ApiResponse<Map<String, Object>> createCommand(@PathVariable("id") Long id,
                                                          @RequestBody @Valid ClientPlatformCmdCommand command) {
        return ApiResponse.ok(RsmsWebAssembler.commandView(
                service.createCommand(id, command, OperatorResolver.currentOperator())));
    }
}
