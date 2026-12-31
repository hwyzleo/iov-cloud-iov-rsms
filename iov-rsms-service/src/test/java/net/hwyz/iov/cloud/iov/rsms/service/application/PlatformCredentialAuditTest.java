package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.PlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.PlatformRole;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SensitiveDataMasker;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AuditLog;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ConnectivityResult;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.PlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import net.hwyz.iov.cloud.framework.web.context.SecurityContextHolder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("凭据加密/脱敏/平台配置/连通性诊断/审计")
class PlatformCredentialAuditTest {

    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private InMemoryRsmsRepositories.Platform platformRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private CredentialCipher cipher;
    private CredentialService credentialService;
    private AuditService auditService;
    private PlatformAppService platformAppService;

    @BeforeEach
    void setUp() {
        platformRepo = new InMemoryRsmsRepositories.Platform();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        cipher = CredentialCipher.withKey(KEY);
        auditService = new AuditService(auditRepo);
        credentialService = new CredentialService(platformRepo, cipher, auditService);
        platformAppService = new PlatformAppService(platformRepo, credentialService,
                new PlatformAdapterRegistry(List.of(new SimulatedPlatformAdapter())), auditService);
    }

    @Test
    @DisplayName("AES-GCM 加解密与主密钥缺失失败闭锁")
    void credentialCipher() {
        String plain = "P@ssw0rd-Secret!";
        String encrypted = cipher.encrypt(plain);
        assertNotEquals(plain, encrypted);
        assertFalse(encrypted.contains(plain));
        assertEquals(plain, cipher.decrypt(encrypted));
        assertNotEquals(encrypted, cipher.encrypt(plain), "每次随机 IV，密文不同");

        CredentialCipher other = CredentialCipher.withKey(Base64.getEncoder().encodeToString(
                "fedcba9876543210fedcba9876543210".getBytes(StandardCharsets.UTF_8)));
        RsmsException decryptError = assertThrows(RsmsException.class, () -> other.decrypt(encrypted));
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID, decryptError.getErrorCode());

        CredentialCipher unconfigured = CredentialCipher.withKey("");
        assertFalse(unconfigured.isConfigured());
        RsmsException noKey = assertThrows(RsmsException.class, () -> unconfigured.encrypt("x"));
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID, noKey.getErrorCode());
    }

    @Test
    @DisplayName("敏感字段脱敏：审计/响应不含明文凭据，保留 credentialConfigured")
    void sensitiveMasking() {
        Map<String, Object> input = Map.of(
                "name", "平台",
                "credentialRef", "cred_secret_ref",
                "credentialValue", "TopSecret123",
                "password", "pwd123456",
                "credentialConfigured", true,
                "credentialMasked", "******123");
        @SuppressWarnings("unchecked")
        Map<String, Object> masked = (Map<String, Object>) SensitiveDataMasker.maskValue(input);
        assertEquals("******", masked.get("credentialRef"));
        assertEquals("******", masked.get("credentialValue"));
        assertEquals("******", masked.get("password"));
        assertEquals(true, masked.get("credentialConfigured"));
        assertEquals("******123", masked.get("credentialMasked"));
        String json = SensitiveDataMasker.toMaskedJson(input);
        assertFalse(json.contains("TopSecret123"));
        assertFalse(json.contains("pwd123456"));
        assertFalse(json.contains("cred_secret_ref"));
    }

    @Test
    @DisplayName("平台创建：凭据密文/引用存储、响应脱敏、audit 前后值脱敏")
    void createPlatformWithCredential() {
        PlatformCommand cmd = baseCommand();
        cmd.setCredentialRef("cred_platform_1");
        cmd.setCredentialValue("SuperSecretPass!");
        PlatformTarget created = platformAppService.create(PlatformRole.SERVER, cmd, "admin");
        assertNotNull(created.getTargetId());
        assertTrue(created.getCredentialConfigured());
        assertEquals("******ass!", created.getCredentialMasked());
        assertEquals("cred_platform_1", created.getCredentialRef());
        Map<String, Object> view = RsmsWebAssembler.platformView(created);
        assertTrue((Boolean) view.get("credentialConfigured"));
        assertEquals("******ass!", view.get("credentialMasked"));
        String viewJson = JsonUtils.toJson(view);
        assertFalse(viewJson.contains("SuperSecretPass!"));
        assertFalse(viewJson.contains("cred_platform_1"));

        // 落库为密文而非明文
        assertNotEquals("SuperSecretPass!", platformRepo.credentials.get("cred_platform_1").getCipherText());
        assertEquals("SuperSecretPass!", credentialService.resolveSecret("cred_platform_1").orElseThrow());

        // 审计脱敏且记录操作者/对象/前后值/结果
        AuditLog log = auditRepo.logs.stream().filter(l -> "PLATFORM_CREATE".equals(l.getAction())).findFirst().orElseThrow();
        assertEquals("admin", log.getOperator());
        assertEquals("PLATFORM", log.getObjectType());
        assertEquals(created.getTargetId(), log.getObjectId());
        assertEquals("SUCCESS", log.getResult());
        assertNotNull(log.getOperateTime());
        assertFalse(log.getAfterValue().contains("SuperSecretPass!"));
        assertFalse(log.getAfterValue().contains("cred_platform_1"));
        assertTrue(log.getAfterValue().contains("credentialConfigured"));
    }

    @Test
    @DisplayName("凭据仅引用模式、平台修改/乐观锁/删除/枚举校验与审计")
    void updateDeleteAndValidation() {
        PlatformCommand client = clientCommand();
        client.setCredentialRef("vault://rsms/nat");
        PlatformTarget created = platformAppService.create(PlatformRole.CLIENT, client, "admin");
        assertTrue(created.getCredentialConfigured());
        assertEquals("******", created.getCredentialMasked());

        PlatformCommand update = baseCommand();
        update.setName("更新名称");
        update.setRowVersion(1);
        update.setCredentialValue("NewSecretValue");
        update.setCredentialRef("cred_new");
        PlatformTarget updated = platformAppService.update(PlatformRole.CLIENT, created.getTargetId(), update, "editor");
        assertEquals("更新名称", updated.getName());
        assertEquals(2, updated.getRowVersion());
        assertFalse(RsmsWebAssembler.platformView(updated).toString().contains("NewSecretValue"));
        AuditLog updateLog = auditRepo.logs.stream().filter(l -> "PLATFORM_UPDATE".equals(l.getAction())).findFirst().orElseThrow();
        assertEquals("editor", updateLog.getOperator());
        assertFalse(updateLog.getAfterValue().contains("NewSecretValue"));
        assertFalse(updateLog.getBeforeValue().contains("vault://rsms/nat"));

        PlatformCommand conflict = baseCommand();
        conflict.setRowVersion(1);
        RsmsException conflictEx = assertThrows(RsmsException.class,
                () -> platformAppService.update(PlatformRole.CLIENT, created.getTargetId(), conflict, "editor"));
        assertEquals(RsmsErrorCode.CONFLICT, conflictEx.getErrorCode());

        platformAppService.delete(PlatformRole.CLIENT, created.getTargetId(), "admin");
        assertTrue(platformRepo.findPlatformById(created.getTargetId()).isEmpty());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "PLATFORM_DELETE".equals(l.getAction())));

        PlatformCommand badVersion = baseCommand();
        badVersion.setProtocolVersion("2099");
        assertEquals(RsmsErrorCode.VERSION_UNSUPPORTED, assertThrows(RsmsException.class,
                () -> platformAppService.create(PlatformRole.SERVER, badVersion, "admin")).getErrorCode());
        PlatformCommand missingType = baseCommand();
        missingType.setPlatformType(null);
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> platformAppService.create(PlatformRole.CLIENT, missingType, "admin")).getErrorCode());
        PlatformCommand badStatus = baseCommand();
        badStatus.setAccessStatus("UNKNOWN");
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> platformAppService.create(PlatformRole.SERVER, badStatus, "admin")).getErrorCode());
    }

    @Test
    @DisplayName("连通性测试成功/失败诊断并记录最近测试与审计")
    void connectivityTest() {
        PlatformCommand cmd = baseCommand();
        cmd.setCredentialRef("ref_conn");
        PlatformTarget created = platformAppService.create(PlatformRole.SERVER, cmd, "admin");
        ConnectivityResult ok = platformAppService.testConnectivity(PlatformRole.SERVER, created.getTargetId(), "admin");
        assertTrue(ok.isSuccess());
        assertNotNull(ok.getTestedAt());
        PlatformTarget tested = platformRepo.findPlatformById(created.getTargetId()).orElseThrow();
        assertTrue(tested.getLastTestSuccess());
        assertEquals(ok.getTestedAt(), tested.getLastTestTime());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "PLATFORM_TEST".equals(l.getAction())
                && "SUCCESS".equals(l.getResult())));

        tested.setMessageMapping("{\"simulateTestSuccess\":false}");
        ConnectivityResult fail = platformAppService.testConnectivity(PlatformRole.SERVER, created.getTargetId(), "admin");
        assertFalse(fail.isSuccess());
        assertTrue(fail.getMessage().contains("失败"));
        PlatformTarget tested2 = platformRepo.findPlatformById(created.getTargetId()).orElseThrow();
        assertFalse(tested2.getLastTestSuccess());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "PLATFORM_TEST".equals(l.getAction())
                && "FAILURE".equals(l.getResult()) && l.getErrorMessage() != null));
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> platformAppService.testConnectivity(PlatformRole.SERVER, "NOT_EXIST", "admin")).getErrorCode());
    }

    @Test
    @DisplayName("平台列表分页/过滤/凭据脱敏，操作者无安全上下文回退 system")
    void listAndOperatorFallback() {
        platformAppService.create(PlatformRole.SERVER, baseCommand(), "admin");
        PlatformCommand local = baseCommand();
        local.setCode("LOCAL_1");
        local.setName("地方平台");
        local.setRegionCode("310000");
        local.setPlatformType("LOCAL");
        platformAppService.create(PlatformRole.CLIENT, local, "admin");
        PlatformQuery query = new PlatformQuery();
        query.setPageNum(1);
        query.setPageSize(10);
        query.setRegionCode("310000");
        var page = platformAppService.list(PlatformRole.CLIENT, query);
        assertEquals(1, page.getTotal());
        assertEquals("LOCAL_1", page.getRecords().get(0).getCode());
        assertFalse(RsmsWebAssembler.platformView(page.getRecords().get(0)).toString().contains("secret"));
        assertEquals("system", OperatorResolver.currentOperator());
        assertEquals("******", SensitiveDataMasker.maskText("abc"));
    }

    @Test
    @DisplayName("操作者从 SecurityContext 获取（可注入），审计记录该操作者")
    void operatorFromSecurityContext() {
        SecurityContextHolder.setUserName("ctx_operator");
        try {
            assertEquals("ctx_operator", OperatorResolver.currentOperator());
            PlatformTarget created = platformAppService.create(PlatformRole.SERVER, baseCommand(),
                    OperatorResolver.currentOperator());
            AuditLog log = auditRepo.listByObject("PLATFORM", created.getTargetId()).get(0);
            assertEquals("ctx_operator", log.getOperator());
        } finally {
            SecurityContextHolder.setLocalMap(new java.util.concurrent.ConcurrentHashMap<>());
        }
        assertEquals("system", OperatorResolver.currentOperator());
        SecurityContextHolder.setUserId("10086");
        try {
            assertEquals("10086", OperatorResolver.currentOperator());
        } finally {
            SecurityContextHolder.setLocalMap(new java.util.concurrent.ConcurrentHashMap<>());
        }
    }

    private PlatformCommand baseCommand() {
        PlatformCommand cmd = new PlatformCommand();
        cmd.setName("国家监管平台");
        cmd.setCode("NAT_1");
        cmd.setRegionCode("310000");
        cmd.setProtocolVersion("2025");
        cmd.setEndpointUrl("https://nat.example.com/rsms");
        cmd.setPlatformType("NATIONAL");
        cmd.setVehicleScope("{\"mode\":\"ALL\"}");
        cmd.setMessageMapping("{\"adapter\":\"SIMULATED\"}");
        cmd.setEnabled(true);
        cmd.setAccessStatus("APPROVED");
        return cmd;
    }

    private PlatformCommand clientCommand() {
        PlatformCommand cmd = baseCommand();
        cmd.setCode("CLIENT_1");
        cmd.setName("客户端平台");
        return cmd;
    }
}
