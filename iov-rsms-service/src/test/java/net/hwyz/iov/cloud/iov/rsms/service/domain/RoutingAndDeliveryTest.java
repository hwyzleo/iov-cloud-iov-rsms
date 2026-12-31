package net.hwyz.iov.cloud.iov.rsms.service.domain;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.DeliveryService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.port.PlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.AckPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.DeliveryRetryPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.RoutingService;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("路由（客户端平台实例绑定服务端平台）与逐目标投递隔离/确认语义")
class RoutingAndDeliveryTest {

    private final RoutingService routingService = new RoutingService();
    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private DeliveryService deliveryService;
    private final AtomicReference<AdapterDeliveryResult> nextResult = new AtomicReference<>();
    private final AtomicReference<String> nextBehavior = new AtomicReference<>("RESULT");
    private final PlatformAdapter testAdapter = new PlatformAdapter() {
        @Override public String name() { return "TEST"; }
        @Override public boolean supports(ClientPlatform client, ServerPlatform server) { return true; }
        @Override public ConnectivityResult testConnectivity(ClientPlatform client, ServerPlatform server) {
            return ConnectivityResult.builder().success(true).message("ok").testedAt(Instant.now()).build();
        }
        @Override public AdapterDeliveryResult deliver(ClientPlatform client, ServerPlatform server, DeliveryContext context) {
            if ("THROW".equals(nextBehavior.get())) throw new IllegalStateException("simulated adapter exception");
            String mapping = client.getMessageMapping();
            if (mapping.contains("ACK01")) return AdapterDeliveryResult.acked(0x01);
            if (mapping.contains("ACK99")) return AdapterDeliveryResult.acked(0x99);
            if (mapping.contains("ACK02")) return AdapterDeliveryResult.acked(0x02);
            if (mapping.contains("ACK04")) return AdapterDeliveryResult.acked(0x04);
            if (mapping.contains("NOACK")) return AdapterDeliveryResult.sentNoAck();
            if (mapping.contains("FAIL")) return AdapterDeliveryResult.failed("SIM_FAIL", "失败", true);
            if (mapping.contains("UNKNOWN")) return AdapterDeliveryResult.unknown("未知", true);
            if (mapping.contains("REJECT")) return AdapterDeliveryResult.rejected(0x02, "拒绝");
            return nextResult.get() == null ? AdapterDeliveryResult.sentNoAck() : nextResult.get();
        }
    };

    @BeforeEach
    void setUp() {
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        serverRepo.insert(server("SRV_2025", "2025", true, "APPROVED"));
        serverRepo.insert(server("SRV_2016", "2016", true, "APPROVED"));
        deliveryService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo,
                new PlatformAdapterRegistry(List.of(testAdapter)));
    }

    private ServerPlatform server(String code, String protocol, boolean enabled, String status) {
        return ServerPlatform.builder().code(code).name(code).type(1).url("127.0.0.1").port(32960)
                .protocol(protocol).enabled(enabled).accessStatus(status).rowValid(true).rowVersion(1).build();
    }

    private ClientPlatform target(String uniqueCode, String serverCode, boolean enabled, String status,
                                  String scope, String mapping) {
        return ClientPlatform.builder().serverPlatformCode(serverCode).uniqueCode(uniqueCode)
                .enable(enabled).accessStatus(status).vehicleScope(scope).messageMapping(mapping)
                .hostname(uniqueCode).collectFrequency(30).reportFrequency(30).encryptType(1)
                .rowValid(true).rowVersion(1).build();
    }

    private GbMessage message(String id, String vin, String protocol, String type, int command) {
        return GbMessage.builder().messageId(id).vin(vin).protocolVersion(protocol).messageType(type)
                .commandFlag(command).samplingTime(TIME).receiveTime(TIME).rawPayload(new byte[]{1, 2, 3})
                .rawHex("010203").payloadLength(3).traceId("trace-" + id).validationStatus("VALID").build();
    }

    @Test
    @DisplayName("路由：客户端平台启用/准入/绑定服务端协议版本/车辆范围/消息映射/车辆-目标关联过滤")
    void routingRules() {
        VehicleAccess vehicle = VehicleAccess.builder().vin(VIN).accessStatus("APPROVED").regionCode("310000")
                .enterpriseCode("ENT1").protocolVersion("2025").effectiveFrom(TIME.minusSeconds(60)).build();
        GbMessage realtime = message("M1", VIN, "2025", "REALTIME", 0x02);
        ClientPlatform a = target("A", "SRV_2025", true, "APPROVED", "ALL", "{\"messageTypes\":[\"REALTIME\"]}");
        ClientPlatform b = target("B", "SRV_2025", false, "APPROVED", "ALL", "");
        ClientPlatform c = target("C", "SRV_2016", true, "APPROVED", "ALL", "");
        ClientPlatform d = target("D", "SRV_2025", true, "PENDING", "ALL", "");
        ClientPlatform e = target("E", "SRV_2025", true, "APPROVED", "{\"regions\":[\"310000\"]}", "");
        ClientPlatform f = target("F", "SRV_2025", true, "APPROVED", "{\"regions\":[\"440300\"]}", "");
        ClientPlatform g = target("G", "SRV_2025", true, "APPROVED", "{\"vins\":[\"" + VIN + "\"]}",
                "{\"excludeMessageTypes\":[\"REALTIME\"]}");
        ClientPlatform h = target("H", "SRV_2025", true, "APPROVED", "ALL", "{\"commandFlags\":[3]}");
        clientRepo.insert(a); clientRepo.insert(b); clientRepo.insert(c); clientRepo.insert(d);
        clientRepo.insert(e); clientRepo.insert(f); clientRepo.insert(g); clientRepo.insert(h);
        List<ServerPlatform> servers = serverRepo.list(new net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery());
        List<ClientPlatform> candidates = clientRepo.listAll();
        List<ClientPlatform> selected = routingService.selectTargets(realtime, vehicle, List.of(), candidates, servers);
        assertEquals(List.of("A", "E"), selected.stream().map(ClientPlatform::getUniqueCode).toList());

        GbMessage resend = message("M2", VIN, "2025", "RESEND", 0x03);
        List<ClientPlatform> resendSelected = routingService.selectTargets(resend, vehicle, List.of(), candidates, servers);
        assertEquals(List.of("E", "G", "H"), resendSelected.stream().map(ClientPlatform::getUniqueCode).toList());

        // 显式车辆-客户端平台关联优先于范围与映射：仅关联 A 时只路由 A
        VehicleTarget assoc = VehicleTarget.builder().vin(VIN).targetId(String.valueOf(a.getId())).active(true)
                .accessStatus("APPROVED").build();
        List<ClientPlatform> assocSelected = routingService.selectTargets(realtime, vehicle, List.of(assoc), candidates, servers);
        assertEquals(List.of("A"), assocSelected.stream().map(ClientPlatform::getUniqueCode).toList());

        // 服务端平台停用/未准入不路由
        serverRepo.findByCode("SRV_2025").orElseThrow().setEnabled(false);
        servers = serverRepo.list(new net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery());
        assertTrue(routingService.selectTargets(realtime, vehicle, List.of(), candidates, servers).isEmpty());

        VehicleAccess revoked = VehicleAccess.builder().vin(VIN).accessStatus("PENDING").build();
        assertTrue(routingService.selectTargets(realtime, revoked, List.of(), candidates, servers).isEmpty());
        VehicleAccess expired = VehicleAccess.builder().vin(VIN).accessStatus("APPROVED")
                .effectiveTo(TIME.minusSeconds(1)).build();
        assertTrue(routingService.selectTargets(realtime, expired, List.of(), candidates, servers).isEmpty());
    }

    @Test
    @DisplayName("逐目标隔离：ACKED/FAILED/异常互不影响；无确认机制仅 SENT")
    void perTargetIsolationAndAckSemantics() {
        ClientPlatform c1 = target("T_ACK", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"ACK01\"}");
        ClientPlatform c2 = target("T_FAIL", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"FAIL\"}");
        ClientPlatform c3 = target("T_NOACK", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"NOACK\"}");
        ClientPlatform c4 = target("T_REJECT", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"REJECT\"}");
        ClientPlatform c5 = target("T_UNKNOWN", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"UNKNOWN\"}");
        ClientPlatform c6 = target("T_BADACK", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"ACK99\"}");
        List.of(c1, c2, c3, c4, c5, c6).forEach(clientRepo::insert);
        GbMessage msg = message("M_DEL", VIN, "2025", "REALTIME", 0x02);
        List<TargetDelivery> deliveries = deliveryService.deliverInitial(msg, clientRepo.listAll());
        assertEquals(6, deliveries.size());
        TargetDelivery ack = findByTarget(deliveries, String.valueOf(c1.getId()));
        assertEquals("ACKED", ack.getStatus());
        assertTrue(ack.getAcked());
        assertEquals(0x01, ack.getAckCode());
        assertEquals(String.valueOf(c1.getId()), ack.getTargetId());
        assertEquals("T_ACK", ack.getClientPlatformCode());
        assertEquals("SRV_2025", ack.getServerPlatformCode());
        assertEquals("FAILED", findByTarget(deliveries, String.valueOf(c2.getId())).getStatus());
        assertNotNull(findByTarget(deliveries, String.valueOf(c2.getId())).getNextRetryTime());
        TargetDelivery noAck = findByTarget(deliveries, String.valueOf(c3.getId()));
        assertEquals("SENT", noAck.getStatus());
        assertFalse(noAck.getAcked());
        assertNull(noAck.getAckTime());
        assertEquals("REJECTED", findByTarget(deliveries, String.valueOf(c4.getId())).getStatus());
        assertEquals("UNKNOWN", findByTarget(deliveries, String.valueOf(c5.getId())).getStatus());
        TargetDelivery badAck = findByTarget(deliveries, String.valueOf(c6.getId()));
        assertEquals("FAILED", badAck.getStatus());
        assertEquals("DELIVERY_INVALID_ACK", badAck.getErrorCode());
        assertFalse(badAck.getAcked());
        assertEquals("trace-M_DEL", ack.getTraceId());
    }

    @Test
    @DisplayName("适配器抛异常被隔离并记录 FAILED，不影响其它目标")
    void adapterExceptionIsolated() {
        ClientPlatform ok = target("T_OK", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"ACK01\"}");
        ClientPlatform throwTarget = target("T_THROW", "SRV_2025", true, "APPROVED", "ALL", "{}");
        clientRepo.insert(ok); clientRepo.insert(throwTarget);
        List<TargetDelivery> first = deliveryService.deliverInitial(
                message("M_EX", VIN, "2025", "REALTIME", 0x02), List.of(ok));
        assertEquals("ACKED", first.get(0).getStatus());
        nextBehavior.set("THROW");
        List<TargetDelivery> second = deliveryService.deliverInitial(
                message("M_EX2", VIN, "2025", "REALTIME", 0x02), List.of(throwTarget));
        assertEquals("FAILED", second.get(0).getStatus());
        assertEquals("DELIVERY_FAILED", second.get(0).getErrorCode());
    }

    @Test
    @DisplayName("AckPolicy：2025/2016 应答码合法性与非法确认不记 ACKED；退避策略")
    void ackPolicyAndRetryBackoff() {
        assertEquals("ACKED", AckPolicy.resolveStatus(net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025,
                AdapterDeliveryResult.acked(0x01)).name());
        assertEquals("REJECTED", AckPolicy.resolveStatus(net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025,
                AdapterDeliveryResult.acked(0x04)).name());
        assertEquals("FAILED", AckPolicy.resolveStatus(net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2016,
                AdapterDeliveryResult.acked(0x04)).name());
        assertEquals("SENT", AckPolicy.resolveStatus(net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025,
                AdapterDeliveryResult.sentNoAck()).name());
        assertEquals("FAILED", AckPolicy.resolveStatus(net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025,
                AdapterDeliveryResult.acked(0x99)).name());
        assertEquals("UNKNOWN", AckPolicy.resolveStatus(net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion.V2025,
                null).name());
        assertEquals(60, DeliveryRetryPolicy.backoffSeconds(1));
        assertEquals(120, DeliveryRetryPolicy.backoffSeconds(2));
        assertEquals(1800, DeliveryRetryPolicy.backoffSeconds(20));
        Instant now = Instant.now();
        assertEquals(now.plusSeconds(60), DeliveryRetryPolicy.nextRetryTime(now, 1));
    }

    @Test
    @DisplayName("持久投递重试：到期失败投递重试成功后转 ACKED，超过最大重试不再调度")
    void retryDue() {
        ClientPlatform retry = target("T_RETRY", "SRV_2025", true, "APPROVED", "ALL", "{\"simulate\":\"FAIL\"}");
        clientRepo.insert(retry);
        GbMessage msg = message("M_RETRY", VIN, "2025", "REALTIME", 0x02);
        messageRepo.insertMessage(msg);
        List<TargetDelivery> first = deliveryService.deliverInitial(msg, List.of(retry));
        TargetDelivery delivery = first.get(0);
        assertEquals("FAILED", delivery.getStatus());
        assertEquals(1, delivery.getRetryCount());
        assertNotNull(delivery.getNextRetryTime());
        retry.setMessageMapping("{\"simulate\":\"ACK01\"}");
        clientRepo.update(retry, 1);
        delivery.setNextRetryTime(Instant.now().minusSeconds(1));
        deliveryRepo.update(delivery);
        assertEquals(1, deliveryService.retryDue(10));
        TargetDelivery after = deliveryRepo.findByDeliveryId(delivery.getDeliveryId()).orElseThrow();
        assertEquals("ACKED", after.getStatus());
        assertTrue(after.getAcked());
        assertNotNull(after.getAckTime());
    }

    @Test
    @DisplayName("SimulatedPlatformAdapter 支持 adapter=SIMULATED 并模拟 SENT/ACKED/FAILED")
    void simulatedAdapter() {
        SimulatedPlatformAdapter simulated = new SimulatedPlatformAdapter();
        ClientPlatform ack = target("SIM_ACK", "SRV_2025", true, "APPROVED", "ALL",
                "{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"ACKED\"}");
        ClientPlatform fail = target("SIM_FAIL", "SRV_2025", true, "APPROVED", "ALL",
                "{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"FAILED\"}");
        ClientPlatform sent = target("SIM_SENT", "SRV_2025", true, "APPROVED", "ALL",
                "{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"SENT\"}");
        ServerPlatform server = server("SRV_2025", "2025", true, "APPROVED");
        DeliveryService simService = new DeliveryService(deliveryRepo, messageRepo, clientRepo, serverRepo,
                new PlatformAdapterRegistry(List.of(simulated)));
        GbMessage msg = message("M_SIM", VIN, "2025", "REALTIME", 0x02);
        assertEquals("ACKED", simService.deliverInitial(msg, List.of(ack)).get(0).getStatus());
        assertEquals("FAILED", simService.deliverInitial(message("M_SIM2", VIN, "2025", "REALTIME", 0x02),
                List.of(fail)).get(0).getStatus());
        assertEquals("SENT", simService.deliverInitial(message("M_SIM3", VIN, "2025", "REALTIME", 0x02),
                List.of(sent)).get(0).getStatus());
        assertTrue(simulated.supports(ack, server));
        assertFalse(simulated.supports(target("X", "SRV_2025", true, "APPROVED", "ALL", "{}"), server));
    }

    private TargetDelivery findByTarget(List<TargetDelivery> deliveries, String targetId) {
        return deliveries.stream().filter(d -> targetId.equals(d.getTargetId())).findFirst().orElseThrow();
    }
}
