package net.hwyz.iov.cloud.iov.rsms.service.adapter.web;

import net.hwyz.iov.cloud.framework.security.annotation.Logical;
import net.hwyz.iov.cloud.framework.security.annotation.RequiresPermissions;
import net.hwyz.iov.cloud.framework.security.aspect.PreAuthorizeAspect;
import net.hwyz.iov.cloud.framework.security.auth.AuthLogic;
import net.hwyz.iov.cloud.framework.security.auth.AuthUtil;
import net.hwyz.iov.cloud.framework.web.context.SecurityContextHolder;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.controller.mpt.MptRsmsRegionController;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.handler.RsmsExceptionHandler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.RegionOption;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.RegionCatalogService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("行政区划选项 API：权限注解(OR)/403 610006/降级 610004 HTTP200")
class MptRsmsRegionControllerTest {

    private RegionCatalogService service;
    private MockMvc mockMvc;
    private AuthLogic originalAuthLogic;

    @BeforeEach
    void setUp() {
        originalAuthLogic = AuthUtil.authLogic;
        service = mock(RegionCatalogService.class);
        when(service.listOptions(any(), any(), any(), any())).thenReturn(List.of(
                RegionOption.builder()
                        .code("110000").name("北京市").fullName("北京市").level("PROVINCE")
                        .provinceCode("110000").provinceName("北京市")
                        .build()));
        MptRsmsRegionController controller = new MptRsmsRegionController(service);
        AspectJProxyFactory proxyFactory = new AspectJProxyFactory(controller);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAspect(new PreAuthorizeAspect());
        Object proxy = proxyFactory.getProxy();
        mockMvc = MockMvcBuilders.standaloneSetup(proxy)
                .setControllerAdvice(new RsmsExceptionHandler())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(JsonUtils.mapper()))
                .build();
    }

    @AfterEach
    void tearDown() {
        AuthUtil.authLogic = originalAuthLogic;
        SecurityContextHolder.setLocalMap(new ConcurrentHashMap<>());
    }

    @Test
    @DisplayName("控制器注解：复用 3 个现有列表权限任一（RequiresPermissions logical=OR），不新增权限点")
    void permissionAnnotationUsesExistingListPermissionsWithLogicalOr() throws Exception {
        RequestMapping classMapping = MptRsmsRegionController.class.getAnnotation(RequestMapping.class);
        assertThat(classMapping).isNotNull();
        assertThat(classMapping.value()).containsExactly("/api/mpt/rsms/v1/regions");

        Method method = MptRsmsRegionController.class.getMethod("options",
                String.class, String.class, String.class, Integer.class);
        GetMapping getMapping = method.getAnnotation(GetMapping.class);
        assertThat(getMapping).isNotNull();
        assertThat(getMapping.value()).containsExactly("/options");

        RequiresPermissions permission = method.getAnnotation(RequiresPermissions.class);
        assertThat(permission).isNotNull();
        assertThat(permission.logical()).isEqualTo(Logical.OR);
        assertThat(permission.value()).containsExactlyInAnyOrder(
                "iov:rsms:vehicle:list",
                "iov:rsms:serverPlatform:list",
                "iov:rsms:clientPlatform:list");
    }

    @Test
    @DisplayName("未登录访问返回 HTTP 403 + 610006，且不进入业务服务")
    void unauthenticatedReturns403And610006() throws Exception {
        AuthUtil.authLogic = new AuthLogic();
        mockMvc.perform(get("/api/mpt/rsms/v1/regions/options").param("level", "PROVINCE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("610006"))
                .andExpect(jsonPath("$.data").doesNotExist());
        // 即使缺少参数，未登录也先由鉴权切面返回 403
        mockMvc.perform(get("/api/mpt/rsms/v1/regions/options"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("610006"));
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("已登录但无任一所需权限返回 HTTP 403 + 610006")
    void authenticatedWithoutRequiredPermissionReturns403And610006() throws Exception {
        AuthUtil.authLogic = new FixedPermissionsAuthLogic(Set.of("iov:rsms:alarm:list"));
        mockMvc.perform(get("/api/mpt/rsms/v1/regions/options")
                        .header("Authorization", "Bearer dummy-token")
                        .param("level", "PROVINCE"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("610006"));
        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("三个现有列表权限任一即可访问（OR 语义，等价 hasAnyAuthority）")
    void anyOfThreeListPermissionsAllowsAccess() throws Exception {
        List<String> allowed = List.of(
                "iov:rsms:vehicle:list",
                "iov:rsms:serverPlatform:list",
                "iov:rsms:clientPlatform:list");
        for (String permission : allowed) {
            AuthUtil.authLogic = new FixedPermissionsAuthLogic(Set.of(permission));
            mockMvc.perform(get("/api/mpt/rsms/v1/regions/options")
                            .header("Authorization", "Bearer dummy-token")
                            .param("level", "PROVINCE"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("000000"))
                    .andExpect(jsonPath("$.data[0].code").value("110000"))
                    .andExpect(jsonPath("$.data[0].fullName").value("北京市"));
        }
        verify(service, org.mockito.Mockito.times(3)).listOptions(eq("PROVINCE"), isNull(), isNull(), isNull());
    }

    @Test
    @DisplayName("依赖不可用：返回 HTTP 200 业务错误信封 610004（非 503/500）")
    void dependencyUnavailableReturnsHttp200With610004() throws Exception {
        AuthUtil.authLogic = new FixedPermissionsAuthLogic(Set.of("iov:rsms:vehicle:list"));
        when(service.listOptions(eq("CITY"), eq("440000"), isNull(), isNull()))
                .thenThrow(new RsmsException(RsmsErrorCode.DEPENDENCY_UNAVAILABLE, "行政区划字典服务暂不可用"));
        mockMvc.perform(get("/api/mpt/rsms/v1/regions/options")
                        .header("Authorization", "Bearer dummy-token")
                        .param("level", "CITY")
                        .param("parentCode", "440000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("610004"))
                .andExpect(jsonPath("$.message").value("行政区划字典服务暂不可用"));
    }

    @Test
    @DisplayName("参数错误：非法 level 返回 400 + 610001（不误转为 610004）")
    void invalidArgumentPropagatesAs400And610001() throws Exception {
        AuthUtil.authLogic = new FixedPermissionsAuthLogic(Set.of("iov:rsms:vehicle:list"));
        when(service.listOptions(eq("BAD"), isNull(), isNull(), isNull()))
                .thenThrow(new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "level 非法或缺失: BAD"));
        mockMvc.perform(get("/api/mpt/rsms/v1/regions/options")
                        .header("Authorization", "Bearer dummy-token")
                        .param("level", "BAD"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    @Test
    @DisplayName("缺少必填 level 参数返回 400 + 610001")
    void missingLevelReturns400And610001() throws Exception {
        AuthUtil.authLogic = new FixedPermissionsAuthLogic(Set.of("iov:rsms:vehicle:list"));
        when(service.listOptions(isNull(), isNull(), isNull(), isNull()))
                .thenThrow(new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "level 非法或缺失: null"));
        mockMvc.perform(get("/api/mpt/rsms/v1/regions/options")
                        .header("Authorization", "Bearer dummy-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("610001"));
    }

    private static class FixedPermissionsAuthLogic extends AuthLogic {
        private final Set<String> permissions;

        FixedPermissionsAuthLogic(Set<String> permissions) {
            this.permissions = permissions;
        }

        @Override
        public Set<String> getPermiList() {
            return permissions;
        }
    }
}
