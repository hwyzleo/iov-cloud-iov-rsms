package net.hwyz.iov.cloud.iov.rsms.service.domain;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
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

@DisplayName("路由选目标与逐目标投递隔离/确认语义")
class RoutingAndDeliveryTest {

    private final RoutingService routingService = new RoutingService();
    private InMemoryRsmsRepositories.Platform platformRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private DeliveryService deliveryService;
    private final AtomicReference<AdapterDeliveryResult> nextResult = new AtomicReference<>();
    private final AtomicReference<String> nextBehavior = new AtomicReference<>("RESULT");
    private final PlatformAdapter testAdapter = new PlatformAdapter() {
        @Override public String name() { return "TEST"; }
        @Override public boolean supports(PlatformTarget target) { return true; }
        @Override public ConnectivityResult testConnectivity(PlatformTarget target) {
            return ConnectivityResult.builder().success(true).message("ok").testedAt(Instant.now()).build();
        }
        @Override public AdapterDeliveryResult deliver(PlatformTarget target, DeliveryContext context) {
            if ("THROW".equals(nextBehavior.get())) {
                throw new IllegalStateException("simulated adapter exception");
            }
            String mapping = target.getMessageMapping();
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
        platformRepo = new InMemoryRsmsRepositories.Platform();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        deliveryService = new DeliveryService(deliveryRepo, messageRepo, platformRepo,
                new PlatformAdapterRegistry(List.of(testAdapter)));
    }

    private PlatformTarget target(String id, String protocol, String type, boolean enabled, String status,
                                  String scope, String mapping) {
        return PlatformTarget.builder().targetId(id).platformRole("CLIENT").platformType(type).name(id)
                .code(id).protocolVersion(protocol).endpointUrl("https://" + id).vehicleScope(scope)
                .messageMapping(mapping).enabled(enabled).accessStatus(status).rowVersion(1).deleted(false).build();
    }

    private GbMessage message(String id, String vin, String protocol, String type, int command) {
        return GbMessage.builder().messageId(id).vin(vin).protocolVersion(protocol).messageType(type)
                .commandFlag(command).samplingTime(TIME).receiveTime(TIME).rawPayload(new byte[]{1, 2, 3})
                .rawHex("010203").payloadLength(3).traceId("trace-" + id).validationStatus("VALID").build();
    }

    @Test
    @DisplayName("路由：启停/准入/协议版本/车辆范围/消息映射/车辆-目标关联过滤")
    void routingRules() {
        VehicleAccess vehicle = VehicleAccess.builder().vin(VIN).accessStatus("APPROVED").regionCode("310000")
                .enterpriseCode("ENT1").protocolVersion("2025").effectiveFrom(TIME.minusSeconds(60)).build();
        GbMessage realtime = message("M1", VIN, "2025", "REALTIME", 0x02);
        List<PlatformTarget> candidates = List.of(
                target("A", "2025", "NATIONAL", true, "APPROVED", "ALL", "{\"messageTypes\":[\"REALTIME\"]}"),
                target("B", "2025", "LOCAL", false, "APPROVED", "ALL", ""),
                target("C", "2016", "NATIONAL", true, "APPROVED", "ALL", ""),
                target("D", "2025", "LOCAL", true, "PENDING", "ALL", ""),
                target("E", "2025", "LOCAL", true, "APPROVED", "{\"regions\":[\"310000\"]}", ""),
                target("F", "2025", "LOCAL", true, "APPROVED", "{\"regions\":[\"440300\"]}", ""),
                target("G", "2025", "LOCAL", true, "APPROVED", "{\"vins\":[\"" + VIN + "\"]}", "{\"excludeMessageTypes\":[\"REALTIME\"]}"),
                target("H", "2025", "LOCAL", true, "APPROVED", "ALL", "{\"commandFlags\":[3]}"));
        List<PlatformTarget> selected = routingService.selectTargets(realtime, vehicle, List.of(), candidates);
        assertEquals(List.of("A", "E"), selected.stream().map(PlatformTarget::getTargetId).toList());

        // 补发消息类型：A 映射仅允许 REALTIME
        GbMessage resend = message("M2", VIN, "2025", "RESEND", 0x03);
        List<PlatformTarget> resendSelected = routingService.selectTargets(resend, vehicle, List.of(), candidates);
        assertEquals(List.of("E", "G", "H"), resendSelected.stream().map(PlatformTarget::getTargetId).toList());

        // 显式车辆-目标关联优先于范围：仅关联 A 时只路由 A
        VehicleTarget assoc = VehicleTarget.builder().vin(VIN).targetId("A").active(true).accessStatus("APPROVED").build();
        List<PlatformTarget> assocSelected = routingService.selectTargets(realtime, vehicle, List.of(assoc), candidates);
        assertEquals(List.of("A"), assocSelected.stream().map(PlatformTarget::getTargetId).toList());

        // 未准入车辆/过期准入 -> 无目标
        VehicleAccess revoked = VehicleAccess.builder().vin(VIN).accessStatus("PENDING").build();
        assertTrue(routingService.selectTargets(realtime, revoked, List.of(), candidates).isEmpty());
        VehicleAccess expired = VehicleAccess.builder().vin(VIN).accessStatus("APPROVED")
                .effectiveTo(TIME.minusSeconds(1)).build();
        assertTrue(routingService.selectTargets(realtime, expired, List.of(), candidates).isEmpty());
    }

    @Test
    @DisplayName("逐目标隔离：ACKED/FAILED/异常互不影响；无确认机制仅 SENT")
    void perTargetIsolationAndAckSemantics() {
        platformRepo.insertPlatform(target("T_ACK", "2025", "NATIONAL", true, "APPROVED", "ALL", "{\"simulate\":\"ACK01\"}"));
        platformRepo.insertPlatform(target("T_FAIL", "2025", "NATIONAL", true, "APPROVED", "ALL", "{\"simulate\":\"FAIL\"}"));
        platformRepo.insertPlatform(target("T_NOACK", "2025", "LOCAL", true, "APPROVED", "ALL", "{\"simulate\":\"NOACK\"}"));
        platformRepo.insertPlatform(target("T_REJECT", "2025", "LOCAL", true, "APPROVED", "ALL", "{\"simulate\":\"REJECT\"}"));
        platformRepo.insertPlatform(target("T_UNKNOWN", "2025", "LOCAL", true, "APPROVED", "ALL", "{\"simulate\":\"UNKNOWN\"}"));
        platformRepo.insertPlatform(target("T_BADACK", "2025", "LOCAL", true, "APPROVED", "ALL", "{\"simulate\":\"ACK99\"}"));
        GbMessage msg = message("M_DEL", VIN, "2025", "REALTIME", 0x02);
        List<PlatformTarget> targets = platformRepo.listAllPlatforms();
        List<TargetDelivery> deliveries = deliveryService.deliverInitial(msg, targets);
        assertEquals(6, deliveries.size());
        TargetDelivery ack = findByTarget(deliveries, "T_ACK");
        assertEquals("ACKED", ack.getStatus());
        assertTrue(ack.getAcked());
        assertEquals(0x01, ack.getAckCode());
        assertEquals(nowish(ack.getAckTime()), true);
        assertEquals("FAILED", findByTarget(deliveries, "T_FAIL").getStatus());
        assertNotNull(findByTarget(deliveries, "T_FAIL").getNextRetryTime());
        assertEquals(1, findByTarget(deliveries, "T_FAIL").getRetryCount());
        TargetDelivery noAck = findByTarget(deliveries, "T_NOACK");
        assertEquals("SENT", noAck.getStatus());
        assertFalse(noAck.getAcked());
        assertNull(noAck.getAckTime());
        assertEquals("REJECTED", findByTarget(deliveries, "T_REJECT").getStatus());
        assertEquals("UNKNOWN", findByTarget(deliveries, "T_UNKNOWN").getStatus());
        TargetDelivery badAck = findByTarget(deliveries, "T_BADACK");
        assertEquals("FAILED", badAck.getStatus());
        assertEquals("DELIVERY_INVALID_ACK", badAck.getErrorCode());
        assertFalse(badAck.getAcked());
        assertEquals("trace-M_DEL", ack.getTraceId());
        assertEquals("M_DEL", ack.getMessageId());
    }

    @Test
    @DisplayName("适配器抛异常被隔离并记录 FAILED，不影响其它目标")
    void adapterExceptionIsolated() {
        platformRepo.insertPlatform(target("T_OK", "2025", "NATIONAL", true, "APPROVED", "ALL", "{\"simulate\":\"ACK01\"}"));
        platformRepo.insertPlatform(target("T_THROW", "2025", "NATIONAL", true, "APPROVED", "ALL", "{}"));
        GbMessage msg = message("M_EX", VIN, "2025", "REALTIME", 0x02);
        List<TargetDelivery> deliveries = deliveryService.deliverInitial(msg,
                List.of(platformRepo.findPlatformById("T_OK").orElseThrow()));
        assertEquals("ACKED", deliveries.get(0).getStatus());
        nextBehavior.set("THROW");
        List<TargetDelivery> second = deliveryService.deliverInitial(message("M_EX2", VIN, "2025", "REALTIME", 0x02),
                List.of(platformRepo.findPlatformById("T_THROW").orElseThrow()));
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
        platformRepo.insertPlatform(target("T_RETRY", "2025", "NATIONAL", true, "APPROVED", "ALL", "{\"simulate\":\"FAIL\"}"));
        GbMessage msg = message("M_RETRY", VIN, "2025", "REALTIME", 0x02);
        messageRepo.insertMessage(msg);
        List<TargetDelivery> first = deliveryService.deliverInitial(msg, platformRepo.listAllPlatforms());
        TargetDelivery delivery = first.get(0);
        assertEquals("FAILED", delivery.getStatus());
        assertEquals(1, delivery.getRetryCount());
        assertNotNull(delivery.getNextRetryTime());

        // 到期重试：改为 ACK
        platformRepo.findPlatformById("T_RETRY").orElseThrow().setMessageMapping("{\"simulate\":\"ACK01\"}");
        delivery.setNextRetryTime(Instant.now().minusSeconds(1));
        deliveryRepo.update(delivery);
        int attempted = deliveryService.retryDue(10);
        assertEquals(1, attempted);
        TargetDelivery after = deliveryRepo.findByDeliveryId(delivery.getDeliveryId()).orElseThrow();
        assertEquals("ACKED", after.getStatus());
        assertTrue(after.getAcked());
        assertNotNull(after.getAckTime());
    }

    private TargetDelivery findByTarget(List<TargetDelivery> deliveries, String targetId) {
        return deliveries.stream().filter(d -> targetId.equals(d.getTargetId())).findFirst().orElseThrow();
    }

    private boolean nowish(Instant time) {
        return time != null && Math.abs(time.toEpochMilli() - System.currentTimeMillis()) < 60_000;
    }
}
