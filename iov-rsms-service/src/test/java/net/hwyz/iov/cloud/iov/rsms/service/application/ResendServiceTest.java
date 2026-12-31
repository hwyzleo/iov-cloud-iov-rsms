package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.PlatformAdapterRegistry;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.platform.SimulatedPlatformAdapter;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.ResendTaskCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.ResendTaskDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.*;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.ResendEligibilityPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.RoutingService;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("补报：7d 可补性/不可补原因/重复识别/逐目标结果/不误记已接收/断点恢复")
class ResendServiceTest {

    private InMemoryRsmsRepositories.Platform platformRepo;
    private InMemoryRsmsRepositories.Vehicle vehicleRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Resend resendRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private DeliveryService deliveryService;
    private ResendService resendService;
    private final Instant now = Instant.now();

    @BeforeEach
    void setUp() {
        platformRepo = new InMemoryRsmsRepositories.Platform();
        vehicleRepo = new InMemoryRsmsRepositories.Vehicle();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        resendRepo = new InMemoryRsmsRepositories.Resend();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        deliveryService = new DeliveryService(deliveryRepo, messageRepo, platformRepo,
                new PlatformAdapterRegistry(List.of(new SimulatedPlatformAdapter())));
        resendService = new ResendService(resendRepo, messageRepo, platformRepo, vehicleRepo,
                deliveryRepo, deliveryService, new RoutingService(), new AuditService(auditRepo));
        vehicleRepo.insertVehicle(VehicleAccess.builder().vin(VIN2).accessStatus("APPROVED")
                .protocolVersion("2025").regionCode("310000").effectiveFrom(now.minusSeconds(86400))
                .rowVersion(1).deleted(false).build());
        platformRepo.insertPlatform(PlatformTarget.builder().targetId("T_ACK").platformRole("CLIENT")
                .platformType("NATIONAL").name("ACK平台").code("T_ACK").protocolVersion("2025")
                .endpointUrl("https://ack.example").accessStatus("APPROVED").enabled(true)
                .messageMapping("{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"ACK\"}")
                .rowVersion(1).deleted(false).build());
        platformRepo.insertPlatform(PlatformTarget.builder().targetId("T_SENT").platformRole("CLIENT")
                .platformType("LOCAL").name("SENT平台").code("T_SENT").protocolVersion("2025")
                .endpointUrl("https://sent.example").accessStatus("APPROVED").enabled(true)
                .messageMapping("{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"SENT\"}")
                .rowVersion(1).deleted(false).build());
        platformRepo.insertPlatform(PlatformTarget.builder().targetId("T_FAIL").platformRole("CLIENT")
                .platformType("LOCAL").name("FAIL平台").code("T_FAIL").protocolVersion("2025")
                .endpointUrl("https://fail.example").accessStatus("APPROVED").enabled(true)
                .messageMapping("{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"FAIL\"}")
                .rowVersion(1).deleted(false).build());
    }

    private GbMessage msg(String id, Instant sampling, byte[] raw) {
        GbMessage m = GbMessage.builder().messageId(id).vin(VIN2).protocolVersion("2025")
                .commandFlag(2).messageType("REALTIME").samplingTime(sampling).receiveTime(sampling)
                .rawPayload(raw).rawHex("0102").payloadLength(raw == null ? 0 : raw.length)
                .validationStatus("VALID").traceId("trace-" + id).build();
        messageRepo.insertMessage(m);
        return m;
    }

    private ResendTaskCommand command(String reason, List<String> messageIds, List<String> targetIds) {
        ResendTaskCommand c = new ResendTaskCommand();
        c.setVin(VIN2);
        c.setReason(reason);
        c.setMessageIds(messageIds);
        c.setTargetIds(targetIds);
        return c;
    }

    @Test
    @DisplayName("可补性策略：超7d/缺失报文/缺失原始报文/目标不可用/已确认/重复补报")
    void eligibilityReasons() {
        GbMessage recent = msg("M1", now.minusSeconds(3600), new byte[]{1, 2});
        GbMessage old = msg("M2", now.minusSeconds(8 * 86400L), new byte[]{1, 2});
        GbMessage noRaw = msg("M3", now.minusSeconds(3600), null);
        PlatformTarget ack = platformRepo.findPlatformById("T_ACK").orElseThrow();
        PlatformTarget disabled = PlatformTarget.builder().targetId("T_OFF").enabled(false)
                .accessStatus("APPROVED").protocolVersion("2025").build();
        PlatformTarget mismatch = PlatformTarget.builder().targetId("T_MIS").enabled(true)
                .accessStatus("APPROVED").protocolVersion("2016").build();
        TargetDelivery acked = TargetDelivery.builder().deliveryId("D1").messageId("M1").targetId("T_ACK")
                .status("ACKED").deliveryKind("INITIAL").build();
        ResendTaskItem sentItem = ResendTaskItem.builder().taskId("RT1").messageId("M1").targetId("T_SENT")
                .status("SENT").build();

        assertEquals(ResendEligibilityPolicy.MESSAGE_NOT_FOUND, ResendEligibilityPolicy.evaluate(VIN2, null, ack, List.of(), List.of(), now));
        assertEquals(ResendEligibilityPolicy.EXCEED_7_DAYS, ResendEligibilityPolicy.evaluate(VIN2, old, ack, List.of(), List.of(), now));
        assertEquals(ResendEligibilityPolicy.MISSING_RAW_PAYLOAD, ResendEligibilityPolicy.evaluate(VIN2, noRaw, ack, List.of(), List.of(), now));
        assertEquals(ResendEligibilityPolicy.TARGET_UNAVAILABLE, ResendEligibilityPolicy.evaluate(VIN2, recent, disabled, List.of(), List.of(), now));
        assertEquals(ResendEligibilityPolicy.TARGET_PROTOCOL_MISMATCH, ResendEligibilityPolicy.evaluate(VIN2, recent, mismatch, List.of(), List.of(), now));
        assertEquals(ResendEligibilityPolicy.ALREADY_ACKED, ResendEligibilityPolicy.evaluate(VIN2, recent, ack, List.of(acked), List.of(), now));
        assertEquals(ResendEligibilityPolicy.DUPLICATE_RESEND, ResendEligibilityPolicy.evaluate(VIN2, recent,
                platformRepo.findPlatformById("T_SENT").orElseThrow(), List.of(), List.of(sentItem), now));
        assertNull(ResendEligibilityPolicy.evaluate(VIN2, recent, ack, List.of(), List.of(), now));
    }

    @Test
    @DisplayName("指定 messageIds 补报：ACKED 计成功；超期/缺失记录不可补原因")
    void createTaskWithMessageIds() {
        msg("M_RECENT", now.minusSeconds(3600), new byte[]{1, 2});
        msg("M_OLD", now.minusSeconds(8 * 86400L), new byte[]{1, 2});
        ResendTask task = resendService.createTask(
                command("监管平台要求补报", List.of("M_RECENT", "M_OLD", "M_MISSING"), List.of("T_ACK")), "tester");
        assertEquals("COMPLETED", task.getStatus());
        assertEquals(3, task.getTotalCount());
        assertEquals(1, task.getSuccessCount(), "仅 ACKED 计成功");
        assertEquals(2, task.getNotResendableCount());
        ResendTaskDetail detail = resendService.detail(task.getTaskId());
        assertEquals(3, detail.getItems().size());
        ResendTaskItem recentItem = detail.getItems().stream().filter(i -> "M_RECENT".equals(i.getMessageId())).findFirst().orElseThrow();
        assertEquals("ACKED", recentItem.getStatus());
        assertTrue(recentItem.getResendable());
        ResendTaskItem oldItem = detail.getItems().stream().filter(i -> "M_OLD".equals(i.getMessageId())).findFirst().orElseThrow();
        assertEquals("NOT_RESENDABLE", oldItem.getStatus());
        assertEquals("EXCEED_7_DAYS", oldItem.getNotResendableReason());
        ResendTaskItem missing = detail.getItems().stream().filter(i -> "M_MISSING".equals(i.getMessageId())).findFirst().orElseThrow();
        assertEquals("MESSAGE_NOT_FOUND", missing.getNotResendableReason());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "RESEND_CREATE".equals(l.getAction())
                && "tester".equals(l.getOperator()) && "RESEND_TASK".equals(l.getObjectType())));
    }

    @Test
    @DisplayName("无确认机制：内部发送成功仅 SENT，不计平台已接收（successCount=0/status=FAILED）")
    void sentNoAckNotCountedAsAccepted() {
        msg("M_SENT", now.minusSeconds(600), new byte[]{1, 2});
        ResendTask task = resendService.createTask(
                command("补报", List.of("M_SENT"), List.of("T_SENT")), "tester");
        assertEquals(0, task.getSuccessCount());
        assertEquals(1, task.getSentCount());
        assertEquals("FAILED", task.getStatus());
        assertNotNull(task.getLastError());
        ResendTaskDetail detail = resendService.detail(task.getTaskId());
        assertEquals("SENT", detail.getItems().get(0).getStatus());
        TargetDelivery delivery = deliveryRepo.findByDeliveryId(detail.getItems().get(0).getDeliveryId()).orElseThrow();
        assertFalse(delivery.getAcked());
        assertNull(delivery.getAckTime());
    }

    @Test
    @DisplayName("失败补报与断点恢复：持久投递重试成功后 refreshTask 更新任务/明细为已确认")
    void failedResendRecovery() {
        msg("M_FAIL", now.minusSeconds(600), new byte[]{1, 2});
        ResendTask task = resendService.createTask(command("补报", List.of("M_FAIL"), List.of("T_FAIL")), "tester");
        assertEquals("FAILED", task.getStatus());
        assertEquals(1, task.getFailedCount());
        ResendTaskDetail detail = resendService.detail(task.getTaskId());
        ResendTaskItem item = detail.getItems().get(0);
        assertEquals("FAILED", item.getStatus());
        TargetDelivery delivery = deliveryRepo.findByDeliveryId(item.getDeliveryId()).orElseThrow();
        assertEquals(1, delivery.getRetryCount());
        assertNotNull(delivery.getNextRetryTime());

        // 平台恢复并到期重试
        platformRepo.findPlatformById("T_FAIL").orElseThrow().setMessageMapping(
                "{\"adapter\":\"SIMULATED\",\"simulateDelivery\":\"ACK\"}");
        delivery.setNextRetryTime(now.minusSeconds(1));
        deliveryRepo.update(delivery);
        assertEquals(1, deliveryService.retryDue(10));
        ResendTask refreshed = resendService.refreshTask(task.getTaskId());
        assertEquals("COMPLETED", refreshed.getStatus());
        assertEquals(1, refreshed.getSuccessCount());
        assertEquals("ACKED", resendService.detail(task.getTaskId()).getItems().get(0).getStatus());
    }

    @Test
    @DisplayName("重复识别与覆盖：再次补报同一已 ACK/SENT 报文记不可补原因；按范围补报无报文明确原因")
    void duplicateAndCoveredAndEmptyRange() {
        msg("M_COVER", now.minusSeconds(600), new byte[]{1, 2});
        ResendTask first = resendService.createTask(command("首次补报", List.of("M_COVER"), List.of("T_ACK")), "u");
        assertEquals("COMPLETED", first.getStatus());
        ResendTask second = resendService.createTask(command("重复补报", List.of("M_COVER"), List.of("T_ACK")), "u");
        assertEquals("NO_RESENDABLE", second.getStatus());
        ResendTaskDetail detail = resendService.detail(second.getTaskId());
        assertEquals("ALREADY_ACKED", detail.getItems().get(0).getNotResendableReason());

        msg("M_SENT2", now.minusSeconds(600), new byte[]{3, 4});
        resendService.createTask(command("首次", List.of("M_SENT2"), List.of("T_SENT")), "u");
        ResendTask dupSent = resendService.createTask(command("重复", List.of("M_SENT2"), List.of("T_SENT")), "u");
        assertEquals("DUPLICATE_RESEND", resendService.detail(dupSent.getTaskId()).getItems().get(0).getNotResendableReason());

        ResendTaskCommand range = new ResendTaskCommand();
        range.setVin(VIN2);
        range.setReason("按时间段补报");
        range.setStartTime(now.minusSeconds(7200));
        range.setEndTime(now.minusSeconds(7000));
        ResendTask empty = resendService.createTask(range, "u");
        assertEquals("NO_RESENDABLE", empty.getStatus());
        assertEquals(ResendEligibilityPolicy.NO_MESSAGES_IN_RANGE,
                resendService.detail(empty.getTaskId()).getItems().get(0).getNotResendableReason());
    }

    @Test
    @DisplayName("范围补报自动路由目标；参数/车辆校验错误码")
    void rangeResendAndValidation() {
        msg("M_RANGE", now.minusSeconds(1800), new byte[]{1, 2});
        ResendTaskCommand range = new ResendTaskCommand();
        range.setVin(VIN2);
        range.setReason("按范围补报");
        range.setStartTime(now.minusSeconds(3600));
        range.setEndTime(now);
        ResendTask task = resendService.createTask(range, "u");
        assertEquals(3, task.getTotalCount(), "3 个 APPROVED 目标全部路由");
        assertEquals(1, task.getSuccessCount(), "仅 T_ACK 已确认");
        assertEquals(1, task.getSentCount(), "T_SENT 内部发送无确认");
        assertEquals(1, task.getFailedCount(), "T_FAIL 失败");
        assertEquals("PARTIAL_SUCCESS", task.getStatus());

        RsmsException missingReason = assertThrows(RsmsException.class, () -> {
            ResendTaskCommand c = command("", List.of("M_RANGE"), null);
            resendService.createTask(c, "u");
        });
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, missingReason.getErrorCode());

        RsmsException noRange = assertThrows(RsmsException.class, () -> {
            ResendTaskCommand c = new ResendTaskCommand();
            c.setVin(VIN2);
            c.setReason("无范围");
            resendService.createTask(c, "u");
        });
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT, noRange.getErrorCode());

        RsmsException wrongVehicle = assertThrows(RsmsException.class, () -> {
            ResendTaskCommand c = command("补报", List.of("M_RANGE"), null);
            c.setVin("LVGBY23E3LG000099");
            resendService.createTask(c, "u");
        });
        assertEquals(RsmsErrorCode.NOT_FOUND, wrongVehicle.getErrorCode());
    }
}
