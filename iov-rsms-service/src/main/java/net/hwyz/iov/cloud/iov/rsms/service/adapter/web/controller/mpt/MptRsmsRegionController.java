package net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.framework.common.bean.ApiResponse;
import net.hwyz.iov.cloud.framework.security.annotation.Logical;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.RegionOption;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.RegionCatalogService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 行政区划选项 API（/api/mpt/rsms/v1/regions，IOV-RSMS CR-005）。
 * 复用现有 RSMS 列表权限任一（OR），不新增权限点。
 *
 * @author hwyz_leo
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/mpt/rsms/v1/regions")
public class MptRsmsRegionController {

    private final RegionCatalogService regionCatalogService;

    @RequiresPermissions(value = {
            "iov:rsms:vehicle:list",
            "iov:rsms:serverPlatform:list",
            "iov:rsms:clientPlatform:list"
    }, logical = Logical.OR)
    @GetMapping("/options")
    public ApiResponse<List<RegionOption>> options(
            @RequestParam(value = "level", required = false) String level,
            @RequestParam(value = "parentCode", required = false) String parentCode,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "limit", required = false) Integer limit) {
        try {
            return ApiResponse.ok(regionCatalogService.listOptions(level, parentCode, keyword, limit));
        } catch (RsmsException e) {
            if (RsmsErrorCode.DEPENDENCY_UNAVAILABLE.equals(e.getErrorCode())) {
                // 契约特例：本接口依赖不可用返回业务错误信封 610004 且 HTTP 200（不改变其他接口 503 行为）
                return ApiResponse.fail(RsmsErrorCode.DEPENDENCY_UNAVAILABLE,
                        RegionCatalogService.DEPENDENCY_UNAVAILABLE_MESSAGE);
            }
            throw e;
        }
    }
}
