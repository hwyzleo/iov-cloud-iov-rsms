package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ServerPlatformCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformLoginHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatformState;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("服务端平台运行时状态/连接数/最近连接/诊断由绑定客户端实例会话实时派生")
class ServerPlatformRuntimeDerivationTest {

    private static final String KEY = Base64.getEncoder().encodeToString(
            "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.ClientLoginHistory loginHistoryRepo;
    private InMemoryRsmsRepositories.ClientState stateRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Resend resendRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private ServerPlatformRuntimeResolver resolver;
    private ServerPlatformAppService serverAppService;
    private OpsAppService opsAppService;
    private ServerPlatform server;

    @BeforeEach
    void setUp() {
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        loginHistoryRepo = new InMemoryRsmsRepositories.ClientLoginHistory();
        stateRepo = new InMemoryRsmsRepositories.ClientState();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        resendRepo = new InMemoryRsmsRepositories.Resend();
        messageRepo = new InMemoryRsmsRepositories.Message();
        AuditService auditService = new AuditService(auditRepo);
        CredentialService credentialService = new CredentialService(serverRepo,
                CredentialCipher.withKey(KEY), auditService);
        resolver = new ServerPlatformRuntimeResolver(clientRepo, stateRepo, loginHistoryRepo);
        serverAppService = new ServerPlatformAppService(serverRepo, credentialService, auditService, resolver);
        VehicleSessionService sessionService = new VehicleSessionService(vehicleRepo, auditService);
        opsAppService = new OpsAppService(serverRepo, clientRepo, stateRepo, vehicleRepo, deliveryRepo,
                resendRepo, messageRepo, sessionService, new OpsProperties(), resolver);
        server = ServerPlatform.builder().code("SRV1").name("国家平台").type(1).url(null).port(32960)
                .protocol("2025").enabled(true).accessStatus("APPROVED")
                .runState("UNKNOWN").connectionCount(0).rowVersion(1).rowValid(true).build();
        serverRepo.insert(server);
        server = serverRepo.findByCode("SRV1").orElseThrow();
    }

    private ClientPlatform client(String uniqueCode, Boolean enable, String accessStatus) {
        ClientPlatform c = ClientPlatform.builder().serverPlatformCode("SRV1").uniqueCode(uniqueCode)
                .hostname(uniqueCode).enable(enable).accessStatus(accessStatus).rowValid(true).rowVersion(1).build();
        clientRepo.insert(c);
        return c;
    }

    private void state(Long clientId, String value, Instant connectedAt, String lastError) {
        stateRepo.save(ClientPlatformState.builder().clientPlatformId(clientId).state(value)
                .connectedAt(connectedAt).lastError(lastError).rowValid(true).rowVersion(1).build());
    }

    private void history(Long clientId, Instant loginTime, int result, String description) {
        loginHistoryRepo.insert(ClientPlatformLoginHistory.builder().clientPlatformId(clientId)
                .loginTime(loginTime).loginResult(result).description(description).rowValid(true).build());
    }

    @Test
    @DisplayName("1) 无绑定实例：UNKNOWN/0/null/诊断含未绑定启用客户端实例")
    void noBoundClients() {
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertEquals("UNKNOWN", snapshot.runState());
        assertEquals(0, snapshot.connectionCount());
        assertNull(snapshot.lastConnectedTime());
        assertEquals(0, snapshot.boundTotal());
        assertEquals(0, snapshot.eligibleCount());
        assertTrue(snapshot.diagnostics().contains("runState=UNKNOWN"));
        assertTrue(snapshot.diagnostics().contains("未绑定启用客户端实例"));
        assertTrue(snapshot.diagnostics().contains("绑定实例数=0"));
        assertTrue(snapshot.diagnostics().contains("最近错误=无"));
    }

    @Test
    @DisplayName("2) 仅 disabled 或 SUSPENDED/REVOKED 绑定实例：eligible 为空 → UNKNOWN，boundTotal 正确")
    void ineligibleOnly() {
        client("C_DISABLED", false, "APPROVED");
        client("C_SUSPENDED", true, "SUSPENDED");
        client("C_REVOKED", true, "revoked");
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertEquals("UNKNOWN", snapshot.runState());
        assertEquals(0, snapshot.connectionCount());
        assertNull(snapshot.lastConnectedTime());
        assertEquals(3, snapshot.boundTotal());
        assertEquals(0, snapshot.eligibleCount());
        assertTrue(snapshot.diagnostics().contains("绑定实例数=3"));
        assertTrue(snapshot.diagnostics().contains("启用实例数=0"));
        assertTrue(snapshot.diagnostics().contains("未绑定启用客户端实例"));
    }

    @Test
    @DisplayName("3) 启用绑定实例无 state 或 DISCONNECTED/LOGGED_OUT/CONNECTING → OFFLINE（等待连接）")
    void offlineWaitingConnection() {
        ClientPlatform c = client("C1", true, null);
        ServerPlatformRuntimeResolver.RuntimeSnapshot noState = resolver.resolve(server);
        assertEquals("OFFLINE", noState.runState());
        assertEquals(0, noState.connectionCount());
        assertTrue(noState.diagnostics().contains("最近连接时间=无"));

        for (String stateValue : List.of("DISCONNECTED", "LOGGED_OUT", "CONNECTING")) {
            state(c.getId(), stateValue, null, null);
            ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
            assertEquals("OFFLINE", snapshot.runState(), stateValue);
            assertEquals(0, snapshot.connectionCount(), stateValue);
            assertEquals(0, snapshot.failedCount(), stateValue);
        }
    }

    @Test
    @DisplayName("4) 无 state 且 lastTestSuccess=false → DISCONNECTED，诊断含最近测试失败且敏感信息脱敏")
    void disconnectedByLastTestFailure() {
        ClientPlatform c = client("C1", true, "APPROVED");
        c.setLastTestSuccess(false);
        c.setLastTestMessage("最近测试失败 token=abc123");
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertEquals("DISCONNECTED", snapshot.runState());
        assertEquals(0, snapshot.connectionCount());
        assertEquals(1, snapshot.failedCount());
        assertTrue(snapshot.diagnostics().contains("最近测试失败"));
        assertFalse(snapshot.diagnostics().contains("abc123"));
        assertTrue(snapshot.diagnostics().contains("token=******"));
    }

    @Test
    @DisplayName("5) 无 state 且最近登录历史 loginResult=0 → DISCONNECTED，诊断含脱敏后的最近错误")
    void disconnectedByLoginHistoryFailure() {
        ClientPlatform c = client("C1", true, "APPROVED");
        history(c.getId(), Instant.parse("2026-01-01T00:00:00Z"), 0, "登录失败 password=TopSecret99");
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertEquals("DISCONNECTED", snapshot.runState());
        assertEquals(0, snapshot.connectionCount());
        assertEquals(1, snapshot.failedCount());
        assertTrue(snapshot.diagnostics().contains("登录失败"));
        assertFalse(snapshot.diagnostics().contains("TopSecret99"));
        assertTrue(snapshot.diagnostics().contains("password=******"));
        assertTrue(snapshot.diagnostics().contains("最近错误=登录失败 password=******"));
    }

    @Test
    @DisplayName("6) state=FAILED + lastError → DISCONNECTED/connectionCount=0，诊断含 lastError 且敏感串脱敏")
    void disconnectedByStateFailed() {
        ClientPlatform c = client("C1", true, "APPROVED");
        state(c.getId(), "FAILED", Instant.parse("2026-01-01T00:00:00Z"), "auth failed password=Secret123; token=tok_456");
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertEquals("DISCONNECTED", snapshot.runState());
        assertEquals(0, snapshot.connectionCount());
        assertEquals(1, snapshot.failedCount());
        assertTrue(snapshot.diagnostics().contains("auth failed"));
        assertFalse(snapshot.diagnostics().contains("Secret123"));
        assertFalse(snapshot.diagnostics().contains("tok_456"));
        assertTrue(snapshot.diagnostics().contains("password=******"));
        assertTrue(snapshot.diagnostics().contains("token=******"));
    }

    @Test
    @DisplayName("7) 任一 LOGGED_IN → ONLINE，connectionCount 统计所有 LOGGED_IN，多实例混合诊断计数正确")
    void onlineAndMixedCounts() {
        ClientPlatform loggedIn1 = client("C_ON1", true, "APPROVED");
        ClientPlatform loggedIn2 = client("C_ON2", true, "approved");
        ClientPlatform failed = client("C_FAIL", true, "APPROVED");
        ClientPlatform noState = client("C_NONE", true, "APPROVED");
        ClientPlatform suspended = client("C_SUSP", true, "SUSPENDED");
        state(loggedIn1.getId(), "LOGGED_IN", Instant.parse("2026-01-01T00:00:00Z"), null);
        state(loggedIn2.getId(), "LOGGED_IN", Instant.parse("2026-01-01T00:01:00Z"), null);
        state(failed.getId(), "FAILED", null, "login failed");
        assertEquals(2, resolver.resolve(server).connectionCount());
        assertEquals("ONLINE", resolver.resolve(server).runState());

        // 混合：1 LOGGED_IN + 1 FAILED + 1 无 state + 1 SUSPENDED
        state(loggedIn2.getId(), "DISCONNECTED", null, null);
        ServerPlatformRuntimeResolver.RuntimeSnapshot mixed = resolver.resolve(server);
        assertEquals("ONLINE", mixed.runState());
        assertEquals(1, mixed.connectionCount());
        assertEquals(5, mixed.boundTotal());
        assertEquals(4, mixed.eligibleCount());
        assertEquals(1, mixed.onlineCount());
        assertEquals(1, mixed.failedCount());
        assertTrue(mixed.diagnostics().contains("runState=ONLINE"));
        assertTrue(mixed.diagnostics().contains("绑定实例数=5"));
        assertTrue(mixed.diagnostics().contains("启用实例数=4"));
        assertTrue(mixed.diagnostics().contains("在线数=1"));
        assertTrue(mixed.diagnostics().contains("异常数=1"));
        assertNotNull(suspended);
        assertNotNull(noState);
    }

    @Test
    @DisplayName("8) lastConnectedTime 取多个实例 state.connectedAt/client.lastConnectedTime 最大值")
    void lastConnectedTimeMax() {
        Instant t1 = Instant.parse("2026-01-01T00:00:00Z");
        Instant t2 = Instant.parse("2026-01-01T02:00:00Z");
        Instant t3 = Instant.parse("2026-01-01T03:00:00Z");
        ClientPlatform c1 = client("C1", true, "APPROVED");
        c1.setLastConnectedTime(t1);
        state(c1.getId(), "LOGGED_IN", t2, null);
        ClientPlatform c2 = client("C2", true, "APPROVED");
        c2.setLastConnectedTime(t3);
        ClientPlatform c3 = client("C3", true, "APPROVED");
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertEquals(t3, snapshot.lastConnectedTime());
        assertEquals(1, snapshot.connectionCount());
        assertTrue(snapshot.diagnostics().contains("最近连接时间=" + t3));
        assertNotNull(c3);
    }

    @Test
    @DisplayName("9) detail/status/list/options 派生一致；update/test 后 DB 列不变；ops overview 使用派生值")
    void serviceReadPathsConsistentAndDbColumnsUntouched() {
        Instant connectedAt = Instant.parse("2027-01-01T00:00:00Z");
        ClientPlatform c = client("C1", true, "APPROVED");
        state(c.getId(), "LOGGED_IN", connectedAt, null);

        ServerPlatformCommand command = new ServerPlatformCommand();
        command.setName("国家平台-更新");
        command.setCode("SRV1");
        command.setType("NATIONAL");
        command.setProtocol("2025");
        command.setEnabled(true);
        command.setAccessStatus("APPROVED");
        command.setRowVersion(1);
        ServerPlatform updated = serverAppService.update(server.getId(), command, "editor");
        assertEquals("ONLINE", updated.getRunState());
        assertEquals(1, updated.getConnectionCount());
        assertEquals(connectedAt, updated.getLastConnectedTime());
        assertTrue(updated.getDiagnostics().contains("runState=ONLINE"));

        ServerPlatform afterUpdate = serverRepo.findById(server.getId()).orElseThrow();
        assertEquals("UNKNOWN", afterUpdate.getRunState(), "update 不写派生 runState 列");
        assertEquals(0, afterUpdate.getConnectionCount(), "update 不写派生 connectionCount 列");
        assertNull(afterUpdate.getLastConnectedTime(), "update 不写派生 lastConnectedTime 列");

        serverAppService.testConnectivity(server.getId(), "editor");
        ServerPlatform afterTest = serverRepo.findById(server.getId()).orElseThrow();
        assertEquals("UNKNOWN", afterTest.getRunState(), "testConnectivity 不写派生 runState 列");
        assertEquals(0, afterTest.getConnectionCount(), "testConnectivity 不写派生 connectionCount 列");
        assertNull(afterTest.getLastConnectedTime(), "testConnectivity 不写派生 lastConnectedTime 列");
        assertNotNull(afterTest.getLastTestTime());

        ServerPlatform detail = serverAppService.detail(server.getId());
        assertEquals("ONLINE", detail.getRunState());
        assertEquals(1, detail.getConnectionCount());
        assertEquals(connectedAt, detail.getLastConnectedTime());
        assertTrue(detail.getDiagnostics().contains("runState=ONLINE"));

        Map<String, Object> status = serverAppService.status(server.getId());
        assertEquals("ONLINE", status.get("runState"));
        assertEquals(1, status.get("connectionCount"));
        assertEquals(connectedAt, status.get("lastConnectedTime"));
        assertEquals(detail.getDiagnostics(), status.get("diagnostics"));
        assertNotNull(status.get("lastTestTime"));
        assertNotNull(status.get("lastTestSuccess"));

        PageSlice<ServerPlatform> page = serverAppService.list(new ServerPlatformQuery());
        assertEquals(1, page.getRecords().size());
        ServerPlatform listed = page.getRecords().get(0);
        assertEquals("ONLINE", listed.getRunState());
        assertEquals(1, listed.getConnectionCount());
        assertEquals(connectedAt, listed.getLastConnectedTime());
        assertEquals(detail.getDiagnostics(), listed.getDiagnostics());
        Map<String, Object> listView = RsmsWebAssembler.serverPlatformView(listed);
        assertEquals(detail.getDiagnostics(), listView.get("diagnostics"));
        assertEquals("ONLINE", listView.get("runState"));

        List<ServerPlatform> options = serverAppService.options();
        assertEquals(1, options.size());
        assertEquals("ONLINE", options.get(0).getRunState());
        assertEquals(1, options.get(0).getConnectionCount());
        assertEquals(connectedAt, options.get(0).getLastConnectedTime());
        assertEquals(detail.getDiagnostics(), options.get(0).getDiagnostics());

        ServerPlatform afterReads = serverRepo.findById(server.getId()).orElseThrow();
        assertEquals("UNKNOWN", afterReads.getRunState(), "读取路径不写回 runState 列");
        assertEquals(0, afterReads.getConnectionCount(), "读取路径不写回 connectionCount 列");
        assertNull(afterReads.getLastConnectedTime(), "读取路径不写回 lastConnectedTime 列");

        Map<String, Object> overview = opsAppService.overview();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> serverViews = (List<Map<String, Object>>) overview.get("serverPlatforms");
        assertEquals(1, serverViews.size());
        Map<String, Object> serverView = serverViews.get(0);
        assertEquals(String.valueOf(server.getId()), serverView.get("id"));
        assertEquals("ONLINE", serverView.get("runState"));
        assertEquals(1, serverView.get("connectionCount"));
        assertEquals(connectedAt, serverView.get("lastConnectedTime"));
        assertTrue(String.valueOf(serverView.get("diagnostics")).contains("runState=ONLINE"));
    }

    @Test
    @DisplayName("10) LOGGED_IN 忽略残留 state.lastError 与登录失败历史；混合在线+FAILED 仍取 FAILED 的 lastError")
    void loggedInIgnoresStaleLastErrorAndFailedHistory() {
        ClientPlatform online = client("C_ON", true, "APPROVED");
        state(online.getId(), "LOGGED_IN", Instant.parse("2027-01-01T00:00:00Z"), "TCP 连接失败 password=OldSecret");
        history(online.getId(), Instant.parse("2027-01-01T00:00:00Z"), 0, "旧登录失败 token=oldToken");

        ServerPlatformRuntimeResolver.RuntimeSnapshot single = resolver.resolve(server);
        assertEquals("ONLINE", single.runState());
        assertEquals(1, single.connectionCount());
        assertEquals(0, single.failedCount());
        assertNull(single.lastError());
        assertTrue(single.diagnostics().contains("最近错误=无"));
        assertTrue(single.diagnostics().contains("异常数=0"));
        assertFalse(single.diagnostics().contains("TCP 连接失败"));
        assertFalse(single.diagnostics().contains("旧登录失败"));

        ClientPlatform failed = client("C_FAIL", true, "APPROVED");
        state(failed.getId(), "FAILED", null, "FAILED 实例真实错误");
        ServerPlatformRuntimeResolver.RuntimeSnapshot mixed = resolver.resolve(server);
        assertEquals("ONLINE", mixed.runState());
        assertEquals(1, mixed.connectionCount());
        assertEquals(1, mixed.failedCount());
        assertEquals("FAILED 实例真实错误", mixed.lastError());
        assertTrue(mixed.diagnostics().contains("最近错误=FAILED 实例真实错误"));
        assertTrue(mixed.diagnostics().contains("异常数=1"));
        assertFalse(mixed.diagnostics().contains("TCP 连接失败"));
    }

    @Test
    @DisplayName("11) 脱敏文本保留可读错误信息、掩掉敏感赋值、截断不超过 200 字符")
    void sensitiveTextMaskingAndTruncation() {
        ClientPlatform c = client("C1", true, "APPROVED");
        String longError = "连接失败 password=Secret123 token=abc.def.ghi " + "x".repeat(260);
        state(c.getId(), "FAILED", null, longError);
        ServerPlatformRuntimeResolver.RuntimeSnapshot snapshot = resolver.resolve(server);
        assertTrue(snapshot.lastError().startsWith("连接失败"));
        assertFalse(snapshot.lastError().contains("Secret123"));
        assertFalse(snapshot.lastError().contains("abc.def.ghi"));
        assertTrue(snapshot.lastError().length() <= 200);
        assertTrue(snapshot.diagnostics().length() < 500);
    }
}
