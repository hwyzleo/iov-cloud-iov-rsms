package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.support.OperatorResolver;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformAccountCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ClientPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ServerPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.SensitiveDataMasker;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.PlatformTcpProperties;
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

@DisplayName("凭据/密钥/账号密码 AES-GCM 加密脱敏、平台配置、账号管理、连通性诊断与审计")
class PlatformCredentialAuditTest {

    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.ClientAccount accountRepo;
    private InMemoryRsmsRepositories.ClientLoginHistory loginHistoryRepo;
    private InMemoryRsmsRepositories.ClientState stateRepo;
    private InMemoryRsmsRepositories.ClientCmd cmdRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private CredentialCipher cipher;
    private CredentialService credentialService;
    private AuditService auditService;
    private ServerPlatformAppService serverAppService;
    private ClientPlatformAppService clientAppService;

    @BeforeEach
    void setUp() {
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        accountRepo = new InMemoryRsmsRepositories.ClientAccount();
        loginHistoryRepo = new InMemoryRsmsRepositories.ClientLoginHistory();
        stateRepo = new InMemoryRsmsRepositories.ClientState();
        cmdRepo = new InMemoryRsmsRepositories.ClientCmd();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        cipher = CredentialCipher.withKey(KEY);
        auditService = new AuditService(auditRepo);
        credentialService = new CredentialService(serverRepo, cipher, auditService);
        ServerPlatformRuntimeResolver runtimeResolver = new ServerPlatformRuntimeResolver(clientRepo, stateRepo, loginHistoryRepo);
        serverAppService = new ServerPlatformAppService(serverRepo, credentialService, auditService, runtimeResolver);
        ClientPlatformSessionService sessionService = new ClientPlatformSessionService(accountRepo,
                loginHistoryRepo, stateRepo, cmdRepo, cipher, new PlatformTcpProperties());
        clientAppService = new ClientPlatformAppService(clientRepo, serverRepo, accountRepo, loginHistoryRepo,
                stateRepo, cmdRepo, sessionService,
                new PlatformAdapterRegistry(List.of(new SimulatedPlatformAdapter())), cipher, auditService);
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
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID, assertThrows(RsmsException.class,
                () -> other.decrypt(encrypted)).getErrorCode());
        CredentialCipher unconfigured = CredentialCipher.withKey("");
        assertFalse(unconfigured.isConfigured());
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID, assertThrows(RsmsException.class,
                () -> unconfigured.encrypt("x")).getErrorCode());
    }

    @Test
    @DisplayName("敏感字段脱敏：审计/响应不含明文凭据，保留 credentialConfigured")
    void sensitiveMasking() {
        Map<String, Object> input = Map.of(
                "name", "平台", "credentialRef", "cred_secret_ref", "credentialValue", "TopSecret123",
                "password", "pwd123456", "encryptKey", "mykey12345",
                "credentialConfigured", true, "credentialMasked", "******123");
        @SuppressWarnings("unchecked")
        Map<String, Object> masked = (Map<String, Object>) SensitiveDataMasker.maskValue(input);
        assertEquals("******", masked.get("credentialValue"));
        assertEquals("******", masked.get("password"));
        assertEquals("******", masked.get("encryptKey"));
        assertEquals(true, masked.get("credentialConfigured"));
        assertEquals("******123", masked.get("credentialMasked"));
        String json = SensitiveDataMasker.toMaskedJson(input);
        assertFalse(json.contains("TopSecret123"));
        assertFalse(json.contains("pwd123456"));
        assertFalse(json.contains("cred_secret_ref"));
    }

    @Test
    @DisplayName("服务端平台：凭据密文/引用存储、响应脱敏/不含 credentialValue、审计脱敏")
    void createServerPlatformWithCredential() {
        ServerPlatformCommand cmd = baseServerCommand();
        cmd.setCredentialRef("cred_server_1");
        cmd.setCredentialValue("SuperSecretPass!");
        ServerPlatform created = serverAppService.create(cmd, "admin");
        assertNotNull(created.getId());
        assertTrue(created.getCredentialConfigured());
        assertEquals("******ass!", created.getCredentialMasked());
        assertEquals("cred_server_1", created.getCredentialRef());
        Map<String, Object> view = RsmsWebAssembler.serverPlatformView(created);
        assertTrue((Boolean) view.get("credentialConfigured"));
        assertEquals("******ass!", view.get("credentialMasked"));
        String viewJson = JsonUtils.toJson(view);
        assertFalse(viewJson.contains("SuperSecretPass!"));
        assertFalse(viewJson.contains("credentialValue"));
        assertNotEquals("SuperSecretPass!", serverRepo.credentials.get("cred_server_1").getCipherText());
        assertEquals("SuperSecretPass!", credentialService.resolveSecret("cred_server_1").orElseThrow());
        AuditLog log = auditRepo.logs.stream().filter(l -> "SERVER_PLATFORM_CREATE".equals(l.getAction())).findFirst().orElseThrow();
        assertEquals("admin", log.getOperator());
        assertEquals("SUCCESS", log.getResult());
        assertFalse(log.getAfterValue().contains("SuperSecretPass!"));
        assertTrue(log.getAfterValue().contains("credentialConfigured"));
    }

    @Test
    @DisplayName("客户端平台：绑定服务端校验/unique_code 唯一/encryptType 1~5/encryptKey 只写脱敏/乐观锁/启停/删除")
    void clientPlatformCrudValidation() {
        ServerPlatform server = serverAppService.create(baseServerCommand(), "admin");
        ClientPlatformCommand cmd = baseClientCommand(server.getCode());
        cmd.setEncryptKey("DataSecretKey123");
        ClientPlatform created = clientAppService.create(cmd, "admin");
        assertNotNull(created.getId());
        assertTrue(created.getEncryptKeyConfigured());
        assertEquals("******y123", created.getEncryptKeyMasked());
        assertTrue(created.getEncryptKey().startsWith(""));
        assertNotEquals("DataSecretKey123", created.getEncryptKey());
        Map<String, Object> view = RsmsWebAssembler.clientPlatformView(created);
        String viewJson = JsonUtils.toJson(view);
        assertFalse(viewJson.contains("DataSecretKey123"));
        assertFalse(viewJson.contains("encryptKey\""));
        assertEquals(server.getName(), view.get("serverPlatformName"));
        assertEquals("AES", view.get("encryptTypeName"));

        // unique_code 唯一
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> clientAppService.create(baseClientCommand(server.getCode()), "admin")).getErrorCode());
        // 必须绑定存在且可用的服务端平台
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> clientAppService.create(baseClientCommand("NOT_EXIST"), "admin")).getErrorCode());
        ServerPlatform disabledServer = serverAppService.create(serverCommand("SRV_OFF"), "admin");
        serverAppService.update(disabledServer.getId(), updateServerCommand("SRV_OFF", false), "admin");
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> clientAppService.create(baseClientCommand("SRV_OFF"), "admin")).getErrorCode());
        // encryptType 1~5
        ClientPlatformCommand badEncrypt = baseClientCommand(server.getCode());
        badEncrypt.setUniqueCode("UNIQ_BAD");
        badEncrypt.setEncryptType(9);
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, assertThrows(RsmsException.class,
                () -> clientAppService.create(badEncrypt, "admin")).getErrorCode());

        // 编辑：encryptKey 为空保持原值；乐观锁
        ClientPlatformCommand update = baseClientCommand(server.getCode());
        update.setRowVersion(1);
        update.setCollectFrequency(10);
        update.setEncryptKey("");
        ClientPlatform updated = clientAppService.update(created.getId(), update, "editor");
        assertEquals(2, updated.getRowVersion());
        assertEquals(10, updated.getCollectFrequency());
        assertEquals(created.getEncryptKey(), updated.getEncryptKey(), "encryptKey 为空保持原值");
        ClientPlatformCommand stale = baseClientCommand(server.getCode());
        stale.setRowVersion(1);
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> clientAppService.update(created.getId(), stale, "editor")).getErrorCode());

        // 启停
        ClientPlatform disabled = clientAppService.setEnabled(created.getId(), false, "admin");
        assertFalse(disabled.getEnable());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "CLIENT_PLATFORM_DISABLE".equals(l.getAction())));
        assertTrue(clientAppService.setEnabled(created.getId(), true, "admin").getEnable());

        clientAppService.delete(created.getId(), "admin");
        assertTrue(clientRepo.findById(created.getId()).isEmpty());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "CLIENT_PLATFORM_DELETE".equals(l.getAction())));
    }

    @Test
    @DisplayName("客户端平台账号 CRUD：密码加密存储只写不读/密码为空保持/username 唯一/排序选择")
    void clientPlatformAccounts() {
        ServerPlatform server = serverAppService.create(baseServerCommand(), "admin");
        ClientPlatform client = clientAppService.create(baseClientCommand(server.getCode()), "admin");
        ClientPlatformAccountCommand cmd = new ClientPlatformAccountCommand();
        cmd.setUsername("acct1");
        cmd.setPassword("AcctPass!23");
        cmd.setSort(10);
        ClientPlatformAccount account = clientAppService.createAccount(client.getId(), cmd, "admin");
        assertTrue(account.getPasswordConfigured());
        assertNotEquals("AcctPass!23", account.getPassword());
        Map<String, Object> view = RsmsWebAssembler.accountView(account);
        assertTrue((Boolean) view.get("passwordConfigured"));
        assertFalse(view.containsKey("password"));
        assertFalse(JsonUtils.toJson(view).contains("AcctPass!23"));
        assertEquals(RsmsErrorCode.CONFLICT, assertThrows(RsmsException.class,
                () -> clientAppService.createAccount(client.getId(), cmd, "admin")).getErrorCode());

        ClientPlatformAccountCommand update = new ClientPlatformAccountCommand();
        update.setUsername("acct1");
        update.setPassword("");
        update.setEnable(false);
        ClientPlatformAccount updated = clientAppService.updateAccount(client.getId(), account.getId(), update, "editor");
        assertEquals(account.getPassword(), updated.getPassword(), "密码为空保持原值");
        assertFalse(updated.getEnable());
        assertEquals(1, clientAppService.listAccounts(client.getId()).size());
        assertTrue(clientAppService.detail(client.getId()).getAccountCount() == 1);
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> clientAppService.updateAccount(client.getId(), 9999L, update, "editor")).getErrorCode());
        clientAppService.deleteAccount(client.getId(), account.getId(), "admin");
        assertEquals(0, clientAppService.listAccounts(client.getId()).size());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "CLIENT_PLATFORM_ACCOUNT_DELETE".equals(l.getAction())));
    }

    @Test
    @DisplayName("连通性测试（SIMULATED）：成功/失败诊断写 lastTest* 与审计；列表过滤/操作者回退")
    void connectivityAndList() {
        ServerPlatform server = serverAppService.create(baseServerCommand(), "admin");
        ClientPlatformCommand cmd = baseClientCommand(server.getCode());
        cmd.setMessageMapping("{\"adapter\":\"SIMULATED\",\"simulateTestSuccess\":true}");
        ClientPlatform client = clientAppService.create(cmd, "admin");
        ConnectivityResult ok = clientAppService.testConnectivity(client.getId(), "admin");
        assertTrue(ok.isSuccess());
        assertNotNull(ok.getTestedAt());
        ClientPlatform tested = clientRepo.findById(client.getId()).orElseThrow();
        assertTrue(tested.getLastTestSuccess());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "CLIENT_PLATFORM_TEST".equals(l.getAction())
                && "SUCCESS".equals(l.getResult())));

        ClientPlatformCommand failCmd = baseClientCommand(server.getCode());
        failCmd.setUniqueCode("UNIQ_FAIL");
        failCmd.setMessageMapping("{\"adapter\":\"SIMULATED\",\"simulateTestSuccess\":false,\"simulateTestMessage\":\"模拟平台不可达\"}");
        ClientPlatform fail = clientAppService.create(failCmd, "admin");
        ConnectivityResult failed = clientAppService.testConnectivity(fail.getId(), "admin");
        assertFalse(failed.isSuccess());
        assertTrue(failed.getMessage().contains("不可达"));
        assertFalse(clientRepo.findById(fail.getId()).orElseThrow().getLastTestSuccess());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "CLIENT_PLATFORM_TEST".equals(l.getAction())
                && "FAILURE".equals(l.getResult())));
        assertEquals(RsmsErrorCode.NOT_FOUND, assertThrows(RsmsException.class,
                () -> clientAppService.testConnectivity(99999L, "admin")).getErrorCode());

        ServerPlatformQuery sq = new ServerPlatformQuery();
        sq.setKeyword("国家");
        sq.setType(1);
        assertEquals(1, serverAppService.list(sq).getTotal());
        assertEquals(1, serverAppService.options().size());
        assertFalse(RsmsWebAssembler.serverPlatformOptionView(server).containsKey("securityParams"));

        ClientPlatformQuery cq = new ClientPlatformQuery();
        cq.setServerPlatformCode(server.getCode());
        cq.setUniqueCode("UNIQ_1");
        cq.setEnable(true);
        assertEquals(1, clientAppService.list(cq).getTotal());
        assertEquals("system", OperatorResolver.currentOperator());
        assertEquals("******", SensitiveDataMasker.maskText("abc"));

        SecurityContextHolder.setUserName("ctx_operator");
        try {
            assertEquals("ctx_operator", OperatorResolver.currentOperator());
        } finally {
            SecurityContextHolder.setLocalMap(new java.util.concurrent.ConcurrentHashMap<>());
        }
    }

    private ServerPlatformCommand baseServerCommand() {
        return serverCommand("NAT_1");
    }

    private ServerPlatformCommand serverCommand(String code) {
        ServerPlatformCommand cmd = new ServerPlatformCommand();
        cmd.setName("国家监管平台");
        cmd.setCode(code);
        cmd.setType("NATIONAL");
        cmd.setUrl("https://nat.example.com/rsms");
        cmd.setPort(32960);
        cmd.setProtocol("2025");
        cmd.setReadWriteSync(true);
        cmd.setHeartbeat(true);
        cmd.setEnabled(true);
        cmd.setAccessStatus("APPROVED");
        return cmd;
    }

    private ServerPlatformCommand updateServerCommand(String code, boolean enabled) {
        ServerPlatformCommand cmd = serverCommand(code);
        cmd.setEnabled(enabled);
        cmd.setRowVersion(1);
        return cmd;
    }

    private ClientPlatformCommand baseClientCommand(String serverCode) {
        ClientPlatformCommand cmd = new ClientPlatformCommand();
        cmd.setServerPlatformCode(serverCode);
        cmd.setUniqueCode("UNIQ_1");
        cmd.setCollectFrequency(30);
        cmd.setReportFrequency(30);
        cmd.setEncryptType(3);
        cmd.setEnable(true);
        cmd.setHostname("client-host");
        cmd.setVehicleScope("{\"mode\":\"ALL\"}");
        cmd.setMessageMapping("{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"ACK\"}");
        cmd.setAccessStatus("APPROVED");
        return cmd;
    }
}
