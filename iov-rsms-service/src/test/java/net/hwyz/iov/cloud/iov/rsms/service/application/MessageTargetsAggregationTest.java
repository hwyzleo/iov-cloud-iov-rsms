package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.MessageDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.MessageAppService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.MessageQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.TIME;
import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.VIN2;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("消息历史列表/导出/详情：目标平台与投递摘要批量装配、去重聚合、无 N+1")
class MessageTargetsAggregationTest {

    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.Resend resendRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private OpsProperties opsProperties;
    private MessageAppService messageAppService;
    private ServerPlatform server1;
    private ServerPlatform server2;
    private ClientPlatform client1;
    private ClientPlatform client2;

    @BeforeEach
    void setUp() {
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        resendRepo = new InMemoryRsmsRepositories.Resend();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        opsProperties = new OpsProperties();
        messageAppService = new MessageAppService(messageRepo, deliveryRepo, clientRepo, serverRepo,
                resendRepo, new AuditService(auditRepo), opsProperties);
        server1 = ServerPlatform.builder().code("SRV1").name("国家平台").type(1).url("127.0.0.1").port(32960)
                .protocol("2025").enabled(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        server2 = ServerPlatform.builder().code("SRV2").name("地方平台").type(2).url("127.0.0.1").port(32960)
                .protocol("2016").enabled(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        serverRepo.insert(server1);
        serverRepo.insert(server2);
        client1 = ClientPlatform.builder().serverPlatformCode("SRV1").uniqueCode("T1").hostname("T1")
                .enable(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        client2 = ClientPlatform.builder().serverPlatformCode("SRV2").uniqueCode("T2").hostname("T2")
                .enable(true).accessStatus("APPROVED").rowValid(true).rowVersion(1).build();
        clientRepo.insert(client1);
        clientRepo.insert(client2);
    }

    private GbMessage message(String messageId, long id, String vin, String validationStatus) {
        return GbMessage.builder().id(id).messageId(messageId).vin(vin).protocolVersion("2025")
                .commandFlag(2).messageType("REALTIME").samplingTime(TIME.plusSeconds(id))
                .receiveTime(TIME.plusSeconds(id)).validationStatus(validationStatus)
                .rawPayload(new byte[]{1, 2}).rawHex("0102").payloadLength(2).build();
    }

    private TargetDelivery.TargetDeliveryBuilder delivery(String deliveryId, String messageId, long id,
                                                          String targetId, String status, Instant createTime) {
        return TargetDelivery.builder().id(id).deliveryId(deliveryId).messageId(messageId)
                .targetId(targetId).deliveryKind("INITIAL").status(status)
                .retryCount(0).maxRetry(3).acked(false).createTime(createTime).updateTime(createTime);
    }

    private Map<String, Object> targetByClient(Map<String, Object> summary, ClientPlatform client) {
        List<?> targets = (List<?>) summary.get("targets");
        return targets.stream().map(item -> (Map<?, ?>) item)
                .filter(item -> String.valueOf(client.getId()).equals(item.get("clientPlatformId")))
                .map(item -> {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> cast = (Map<String, Object>) item;
                    return cast;
                })
                .findFirst().orElseThrow();
    }

    @Test
    @DisplayName("多目标消息列表：targets/平台字段回填/精简 deliveries/顶层兼容/聚合状态（ACKED+SENT、ACKED+FAILED、全 ACKED）")
    void multiTargetMessageListAggregation() {
        messageRepo.insertMessage(message("M_ACK_SENT", 1L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("D1", "M_ACK_SENT", 1L, String.valueOf(client1.getId()), "ACKED", TIME)
                .targetName("目标1").acked(true).ackCode(1).sentTime(TIME).ackTime(TIME.plusSeconds(10))
                .lastAttemptTime(TIME).resendTaskId("RT-NONE").build());
        deliveryRepo.insert(delivery("D2", "M_ACK_SENT", 2L, String.valueOf(client2.getId()), "SENT", TIME.plusSeconds(5))
                .targetName("目标2").sentTime(TIME.plusSeconds(8)).lastAttemptTime(TIME.plusSeconds(7)).build());

        messageRepo.insertMessage(message("M_ACK_FAIL", 2L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("D3", "M_ACK_FAIL", 3L, String.valueOf(client1.getId()), "ACKED", TIME)
                .acked(true).ackCode(1).build());
        deliveryRepo.insert(delivery("D4", "M_ACK_FAIL", 4L, String.valueOf(client2.getId()), "FAILED", TIME.plusSeconds(5))
                .errorCode("E1").errorMessage("平台拒绝").build());

        messageRepo.insertMessage(message("M_ALL_ACK", 3L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("D5", "M_ALL_ACK", 5L, String.valueOf(client1.getId()), "ACKED", TIME)
                .acked(true).ackCode(1).build());
        deliveryRepo.insert(delivery("D6", "M_ALL_ACK", 6L, String.valueOf(client2.getId()), "ACKED", TIME.plusSeconds(5))
                .acked(true).ackCode(1).build());

        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        PageSlice<GbMessage> page = messageAppService.list(query);
        assertEquals(3, page.getTotal());
        GbMessage ackSent = page.getRecords().stream()
                .filter(m -> "M_ACK_SENT".equals(m.getMessageId())).findFirst().orElseThrow();
        assertEquals(2, ackSent.getDeliveries().size());
        assertEquals(String.valueOf(client1.getId()), ackSent.getDeliveries().get(0).getTargetId());
        assertNotNull(ackSent.getDeliveries().get(0).getClientPlatformId());
        assertEquals("SRV1", ackSent.getDeliveries().get(0).getServerPlatformCode());

        Map<String, Object> view = RsmsWebAssembler.messageSummaryView(ackSent);
        List<?> targets = (List<?>) view.get("targets");
        List<?> deliveries = (List<?>) view.get("deliveries");
        assertEquals(2, targets.size());
        assertEquals(2, deliveries.size());
        assertEquals("SENT", view.get("deliveryStatus"));

        Map<String, Object> target1 = targetByClient(view, client1);
        assertInstanceOf(String.class, target1.get("targetId"));
        assertInstanceOf(String.class, target1.get("clientPlatformId"));
        assertEquals(String.valueOf(client1.getId()), target1.get("targetId"));
        assertEquals("T1", target1.get("clientPlatformCode"));
        assertEquals("T1", target1.get("uniqueCode"));
        assertEquals("SRV1", target1.get("serverPlatformCode"));
        assertEquals("国家平台", target1.get("serverPlatformName"));
        assertEquals("ACKED", target1.get("deliveryStatus"));
        assertEquals("ACKED", target1.get("status"));
        assertEquals(true, target1.get("acked"));
        assertEquals(1, target1.get("ackCode"));
        assertEquals(1, target1.get("deliveryCount"));
        assertEquals(TIME.plusSeconds(10), target1.get("lastSentTime"));
        assertEquals(TIME.plusSeconds(10), target1.get("lastAckTime"));

        Map<String, Object> target2 = targetByClient(view, client2);
        assertEquals("T2", target2.get("uniqueCode"));
        assertEquals("SRV2", target2.get("serverPlatformCode"));
        assertEquals("地方平台", target2.get("serverPlatformName"));
        assertEquals("SENT", target2.get("deliveryStatus"));
        assertEquals("SENT", target2.get("status"));
        assertEquals(false, target2.get("acked"));

        Map<?, ?> firstDelivery = (Map<?, ?>) deliveries.get(0);
        assertEquals("D1", firstDelivery.get("deliveryId"));
        assertEquals("M_ACK_SENT", firstDelivery.get("messageId"));
        assertEquals(String.valueOf(client1.getId()), firstDelivery.get("targetId"));
        assertEquals("T1", firstDelivery.get("uniqueCode"));
        assertEquals("国家平台", firstDelivery.get("serverPlatformName"));
        assertEquals("INITIAL", firstDelivery.get("deliveryKind"));
        assertNotNull(firstDelivery.get("retryCount"));
        assertNotNull(firstDelivery.get("maxRetry"));
        assertNotNull(firstDelivery.get("sentTime"));
        assertNotNull(firstDelivery.get("ackTime"));
        assertNotNull(firstDelivery.get("lastAttemptTime"));
        assertFalse(firstDelivery.containsKey("rawPayload"));
        assertFalse(firstDelivery.containsKey("rawPayloadHex"));
        assertFalse(firstDelivery.containsKey("payload"));

        // 顶层兼容字段取第一个 target（按 createTime 排序后 client1 在前），且不覆盖已有非空值
        assertEquals(String.valueOf(client1.getId()), view.get("targetId"));
        assertEquals(String.valueOf(client1.getId()), view.get("clientPlatformId"));
        assertEquals("T1", view.get("clientPlatformCode"));
        assertEquals("T1", view.get("uniqueCode"));
        assertEquals("SRV1", view.get("serverPlatformCode"));
        assertEquals("国家平台", view.get("serverPlatformName"));
        assertEquals("SENT", view.get("deliveryStatus"));

        GbMessage ackFail = page.getRecords().stream()
                .filter(m -> "M_ACK_FAIL".equals(m.getMessageId())).findFirst().orElseThrow();
        assertEquals("FAILED", RsmsWebAssembler.messageSummaryView(ackFail).get("deliveryStatus"));
        GbMessage allAck = page.getRecords().stream()
                .filter(m -> "M_ALL_ACK".equals(m.getMessageId())).findFirst().orElseThrow();
        assertEquals("ACKED", RsmsWebAssembler.messageSummaryView(allAck).get("deliveryStatus"));
    }

    @Test
    @DisplayName("聚合状态优先级与无投递语义：FAILED>REJECTED>SENT>SENDING>PENDING>UNKNOWN，空投递为 null")
    void deliveryStatusPriorityAndEmptySemantics() {
        assertEquals("ACKED", aggregateStatus("ACKED", "ACKED"));
        assertEquals("FAILED", aggregateStatus("ACKED", "FAILED"));
        assertEquals("FAILED", aggregateStatus("REJECTED", "FAILED"));
        assertEquals("REJECTED", aggregateStatus("ACKED", "REJECTED"));
        assertEquals("SENT", aggregateStatus("ACKED", "SENT"));
        assertEquals("SENT", aggregateStatus("SENT", "SENDING"));
        assertEquals("SENDING", aggregateStatus("SENDING", "PENDING"));
        assertEquals("PENDING", aggregateStatus("UNKNOWN", "PENDING"));
        assertEquals("UNKNOWN", aggregateStatus("UNKNOWN"));
        assertNull(aggregateStatus());

        GbMessage none = message("M_NONE", 9L, VIN2, "INVALID");
        Map<String, Object> view = RsmsWebAssembler.messageSummaryView(none);
        assertEquals(List.of(), view.get("targets"));
        assertEquals(List.of(), view.get("deliveries"));
        assertNull(view.get("deliveryStatus"));
        assertNull(view.get("targetId"));
        assertNull(view.get("clientPlatformId"));
        assertNull(view.get("clientPlatformCode"));
        assertNull(view.get("uniqueCode"));
        assertNull(view.get("serverPlatformCode"));
        assertNull(view.get("serverPlatformName"));
    }

    private String aggregateStatus(String... statuses) {
        List<TargetDelivery> deliveries = new ArrayList<>();
        long id = 1;
        for (String status : statuses) {
            deliveries.add(delivery("DS" + id, "M_STATUS", id, String.valueOf(id), status, TIME.plusSeconds(id))
                    .clientPlatformId(id).build());
            id++;
        }
        GbMessage msg = GbMessage.builder().id(100L).messageId("M_STATUS").vin(VIN2)
                .deliveries(deliveries).build();
        return (String) RsmsWebAssembler.messageSummaryView(msg).get("deliveryStatus");
    }

    @Test
    @DisplayName("同一目标多次补发/重试：targets 去重为 1，deliveryCount/最新状态/max 时间聚合正确")
    void sameTargetMultipleDeliveriesDeduplicated() {
        messageRepo.insertMessage(message("M_RESEND", 1L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("R1", "M_RESEND", 1L, String.valueOf(client1.getId()), "FAILED", TIME)
                .sentTime(TIME.plusSeconds(5)).lastAttemptTime(TIME.plusSeconds(6)).ackTime(TIME.plusSeconds(45))
                .errorMessage("首次失败").retryCount(1).build());
        deliveryRepo.insert(delivery("R3", "M_RESEND", 3L, String.valueOf(client1.getId()), "SENT", TIME.plusSeconds(10))
                .sentTime(TIME.plusSeconds(35)).errorMessage("中间重试失败").build());
        deliveryRepo.insert(delivery("R2", "M_RESEND", 2L, String.valueOf(client1.getId()), "ACKED", TIME.plusSeconds(30))
                .sentTime(TIME.plusSeconds(20)).lastAttemptTime(TIME.plusSeconds(25)).ackTime(TIME.plusSeconds(40))
                .acked(true).ackCode(1).resendTaskId("RT1").build());

        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        GbMessage record = messageAppService.list(query).getRecords().get(0);
        assertEquals(List.of("R1", "R3", "R2"),
                record.getDeliveries().stream().map(TargetDelivery::getDeliveryId).toList());

        Map<String, Object> view = RsmsWebAssembler.messageSummaryView(record);
        List<?> targets = (List<?>) view.get("targets");
        assertEquals(1, targets.size());
        Map<?, ?> target = (Map<?, ?>) targets.get(0);
        assertEquals(3, target.get("deliveryCount"));
        assertEquals("ACKED", target.get("status"));
        assertEquals("ACKED", target.get("deliveryStatus"));
        assertEquals(true, target.get("acked"));
        assertEquals(1, target.get("ackCode"));
        assertEquals(TIME.plusSeconds(45), target.get("lastSentTime"));
        assertEquals(TIME.plusSeconds(45), target.get("lastAckTime"));
        assertEquals("中间重试失败", target.get("errorMessage"));
        assertEquals(3, ((List<?>) view.get("deliveries")).size());
        // 整条消息聚合仍按存在 FAILED 优先于 ACKED/SENT 的规则
        assertEquals("FAILED", view.get("deliveryStatus"));

        // 同一 createTime 时按 id 升序，最后一条（id 大）为最新状态
        List<TargetDelivery> sameTime = new ArrayList<>(List.of(
                delivery("E1", "M_TIE", 1L, String.valueOf(client1.getId()), "SENT", TIME)
                        .clientPlatformId(client1.getId()).build(),
                delivery("E2", "M_TIE", 2L, String.valueOf(client1.getId()), "ACKED", TIME)
                        .clientPlatformId(client1.getId()).acked(true).build()));
        GbMessage tie = GbMessage.builder().id(2L).messageId("M_TIE").vin(VIN2).deliveries(sameTime).build();
        Map<?, ?> tieTarget = (Map<?, ?>) ((List<?>) RsmsWebAssembler.messageSummaryView(tie).get("targets")).get(0);
        assertEquals("ACKED", tieTarget.get("status"));
        assertEquals(2, tieTarget.get("deliveryCount"));
    }

    @Test
    @DisplayName("无投递消息（INVALID 未转发）：列表 targets=[]/deliveries=[]/deliveryStatus=null 且顶层无伪造目标")
    void noDeliveriesMessageList() {
        messageRepo.insertMessage(message("M_INVALID", 1L, VIN2, "INVALID"));
        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        GbMessage record = messageAppService.list(query).getRecords().get(0);
        assertNotNull(record.getDeliveries());
        assertTrue(record.getDeliveries().isEmpty());
        Map<String, Object> view = RsmsWebAssembler.messageSummaryView(record);
        assertEquals(List.of(), view.get("targets"));
        assertEquals(List.of(), view.get("deliveries"));
        assertNull(view.get("deliveryStatus"));
        assertNull(view.get("targetId"));
        assertNull(view.get("clientPlatformId"));
        // 未经过服务装配的消息（deliveries=null）也安全
        Map<String, Object> direct = RsmsWebAssembler.messageSummaryView(
                GbMessage.builder().id(2L).messageId("M_NULL").vin(VIN2).build());
        assertEquals(List.of(), direct.get("targets"));
        assertEquals(List.of(), direct.get("deliveries"));
        assertNull(direct.get("deliveryStatus"));
    }

    @Test
    @DisplayName("targetId 查询联动：只返回该目标关联消息且 targets/deliveries 正确")
    void targetIdQueryFilter() {
        messageRepo.deliveryStore = deliveryRepo;
        messageRepo.insertMessage(message("M_T1", 1L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("DT1", "M_T1", 1L, String.valueOf(client1.getId()), "ACKED", TIME).build());
        messageRepo.insertMessage(message("M_T2", 2L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("DT2", "M_T2", 2L, String.valueOf(client2.getId()), "SENT", TIME)
                .sentTime(TIME.plusSeconds(3)).build());
        messageRepo.insertMessage(message("M_NONE", 3L, VIN2, "INVALID"));

        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        query.setTargetId(String.valueOf(client2.getId()));
        PageSlice<GbMessage> page = messageAppService.list(query);
        assertEquals(1, page.getTotal());
        assertEquals(1, page.getRecords().size());
        GbMessage record = page.getRecords().get(0);
        assertEquals("M_T2", record.getMessageId());
        assertEquals(1, record.getDeliveries().size());
        TargetDelivery enriched = record.getDeliveries().get(0);
        assertEquals(client2.getId(), enriched.getClientPlatformId());
        assertEquals("T2", enriched.getUniqueCode());
        assertEquals("SRV2", enriched.getServerPlatformCode());
        assertEquals("地方平台", enriched.getServerPlatformName());

        Map<String, Object> view = RsmsWebAssembler.messageSummaryView(record);
        assertEquals(1, ((List<?>) view.get("targets")).size());
        assertEquals(1, ((List<?>) view.get("deliveries")).size());
        assertEquals("SENT", view.get("deliveryStatus"));
        assertEquals(String.valueOf(client2.getId()), view.get("targetId"));
        assertEquals(String.valueOf(client2.getId()), view.get("clientPlatformId"));
        assertEquals("T2", view.get("uniqueCode"));
    }

    @Test
    @DisplayName("批量无 N+1：列表 3 条一次 listByMessageIds/一次 listByIds；不调用 listByMessageId/findById")
    void listBatchNoNPlusOne() {
        messageRepo.insertMessage(message("MB1", 1L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("DB1", "MB1", 1L, String.valueOf(client1.getId()), "ACKED", TIME).build());
        messageRepo.insertMessage(message("MB2", 2L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("DB2", "MB2", 2L, String.valueOf(client2.getId()), "SENT", TIME).build());
        deliveryRepo.insert(delivery("DB3", "MB2", 3L, String.valueOf(client1.getId()), "FAILED", TIME.plusSeconds(1)).build());
        messageRepo.insertMessage(message("MB3", 3L, VIN2, "INVALID"));

        CountingDelivery countedDelivery = new CountingDelivery(deliveryRepo);
        CountingClient countedClient = new CountingClient(clientRepo);
        CountingServer countedServer = new CountingServer(serverRepo);
        MessageAppService service = new MessageAppService(messageRepo, countedDelivery, countedClient, countedServer,
                resendRepo, new AuditService(auditRepo), opsProperties);
        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        PageSlice<GbMessage> page = service.list(query);
        assertEquals(3, page.getTotal());
        assertEquals(1, countedDelivery.listByMessageIdsCalls);
        assertEquals(0, countedDelivery.listByMessageIdCalls);
        assertEquals(1, countedClient.listByIdsCalls);
        assertEquals(0, countedClient.findByIdCalls);
        assertEquals(1, countedServer.listCalls);
        assertEquals(0, countedServer.findByCodeCalls);
        assertEquals(2, ((List<?>) RsmsWebAssembler.messageSummaryView(page.getRecords().get(1)).get("targets")).size());
    }

    @Test
    @DisplayName("导出批量装配：2 条记录带 targets/deliveries/deliveryStatus，仍记录 MESSAGE_EXPORT 审计")
    void exportEnrichesDeliveriesAndAudits() {
        messageRepo.insertMessage(message("ME1", 1L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("DE1", "ME1", 1L, String.valueOf(client1.getId()), "ACKED", TIME).build());
        deliveryRepo.insert(delivery("DE2", "ME1", 2L, String.valueOf(client2.getId()), "FAILED", TIME.plusSeconds(1))
                .errorMessage("导出失败").build());
        messageRepo.insertMessage(message("ME2", 2L, VIN2, "INVALID"));

        CountingDelivery countedDelivery = new CountingDelivery(deliveryRepo);
        CountingClient countedClient = new CountingClient(clientRepo);
        CountingServer countedServer = new CountingServer(serverRepo);
        MessageAppService service = new MessageAppService(messageRepo, countedDelivery, countedClient, countedServer,
                resendRepo, new AuditService(auditRepo), opsProperties);
        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        List<GbMessage> records = service.export(query, "exporter");
        assertEquals(2, records.size());
        assertEquals(1, countedDelivery.listByMessageIdsCalls);
        assertEquals(0, countedDelivery.listByMessageIdCalls);
        assertEquals(1, countedClient.listByIdsCalls);
        assertEquals(1, countedServer.listCalls);

        Map<String, Object> first = RsmsWebAssembler.messageSummaryView(
                records.stream().filter(m -> "ME1".equals(m.getMessageId())).findFirst().orElseThrow());
        assertEquals(2, ((List<?>) first.get("targets")).size());
        assertEquals(2, ((List<?>) first.get("deliveries")).size());
        assertEquals("FAILED", first.get("deliveryStatus"));
        Map<String, Object> second = RsmsWebAssembler.messageSummaryView(
                records.stream().filter(m -> "ME2".equals(m.getMessageId())).findFirst().orElseThrow());
        assertEquals(List.of(), second.get("targets"));
        assertNull(second.get("deliveryStatus"));
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "MESSAGE_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())
                && l.getAfterValue() != null && l.getAfterValue().contains("\"count\":2")));
    }

    @Test
    @DisplayName("详情：deliveryRecords 完整、targets/deliveries 与列表一致、非 numeric targetId 不抛异常")
    void detailEnrichesAndMatchesList() {
        messageRepo.insertMessage(message("MD1", 1L, VIN2, "VALID"));
        deliveryRepo.insert(delivery("DD1", "MD1", 1L, String.valueOf(client1.getId()), "ACKED", TIME)
                .acked(true).ackCode(1).ackTime(TIME.plusSeconds(5)).build());
        deliveryRepo.insert(delivery("DD2", "MD1", 2L, String.valueOf(client2.getId()), "SENT", TIME.plusSeconds(1))
                .sentTime(TIME.plusSeconds(2)).build());
        deliveryRepo.insert(delivery("DD3", "MD1", 3L, "LEGACY_TARGET", "SENT", TIME.plusSeconds(2))
                .targetName("旧目标").build());

        CountingDelivery countedDelivery = new CountingDelivery(deliveryRepo);
        CountingClient countedClient = new CountingClient(clientRepo);
        CountingServer countedServer = new CountingServer(serverRepo);
        MessageAppService service = new MessageAppService(messageRepo, countedDelivery, countedClient, countedServer,
                resendRepo, new AuditService(auditRepo), opsProperties);
        MessageDetail detail = service.detail("MD1");
        assertEquals(1, countedDelivery.listByMessageIdsCalls);
        assertEquals(0, countedDelivery.listByMessageIdCalls);
        assertEquals(1, countedClient.listByIdsCalls);
        assertEquals(0, countedClient.findByIdCalls);
        assertEquals(1, countedServer.listCalls);
        assertEquals(0, countedServer.findByCodeCalls);
        assertEquals(3, detail.getDeliveries().size());
        TargetDelivery legacy = detail.getDeliveries().stream()
                .filter(d -> "DD3".equals(d.getDeliveryId())).findFirst().orElseThrow();
        assertEquals("LEGACY_TARGET", legacy.getTargetId());
        assertNull(legacy.getClientPlatformId());

        Map<String, Object> detailView = RsmsWebAssembler.messageDetailView(detail);
        assertEquals(3, ((List<?>) detailView.get("deliveryRecords")).size());
        assertEquals(3, ((List<?>) detailView.get("deliveries")).size());
        assertEquals(3, ((List<?>) detailView.get("targets")).size());
        assertEquals("SENT", detailView.get("deliveryStatus"));
        assertTrue(((List<?>) detailView.get("deliveryRecords")).stream()
                .map(item -> (Map<?, ?>) item)
                .anyMatch(item -> "DD3".equals(item.get("deliveryId"))
                        && "LEGACY_TARGET".equals(item.get("targetId"))
                        && item.get("clientPlatformId") == null));
        assertTrue(((List<?>) detailView.get("targets")).stream()
                .map(item -> (Map<?, ?>) item)
                .anyMatch(item -> "LEGACY_TARGET".equals(item.get("targetId"))));

        MessageQuery query = new MessageQuery();
        query.setVin(VIN2);
        GbMessage listRecord = service.list(query).getRecords().get(0);
        Map<String, Object> listView = RsmsWebAssembler.messageSummaryView(listRecord);
        assertEquals(listView.get("targets"), detailView.get("targets"));
        assertEquals(listView.get("deliveries"), detailView.get("deliveries"));
        assertEquals(listView.get("deliveryStatus"), detailView.get("deliveryStatus"));
    }

    private static class CountingDelivery implements DeliveryRepository {
        private final InMemoryRsmsRepositories.Delivery delegate;
        int listByMessageIdCalls;
        int listByMessageIdsCalls;

        CountingDelivery(InMemoryRsmsRepositories.Delivery delegate) {
            this.delegate = delegate;
        }

        @Override
        public Optional<TargetDelivery> findByDeliveryId(String deliveryId) {
            return delegate.findByDeliveryId(deliveryId);
        }

        @Override
        public Optional<TargetDelivery> findByDeliveryKey(String deliveryKey) {
            return delegate.findByDeliveryKey(deliveryKey);
        }

        @Override
        public void insert(TargetDelivery delivery) {
            delegate.insert(delivery);
        }

        @Override
        public void update(TargetDelivery delivery) {
            delegate.update(delivery);
        }

        @Override
        public List<TargetDelivery> listByMessageId(String messageId) {
            listByMessageIdCalls++;
            return delegate.listByMessageId(messageId);
        }

        @Override
        public List<TargetDelivery> listByResendTaskId(String resendTaskId) {
            return delegate.listByResendTaskId(resendTaskId);
        }

        @Override
        public List<TargetDelivery> listByMessageIds(Collection<String> messageIds) {
            listByMessageIdsCalls++;
            return delegate.listByMessageIds(messageIds);
        }

        @Override
        public List<TargetDelivery> listDueRetries(Instant now, int limit) {
            return delegate.listDueRetries(now, limit);
        }

        @Override
        public long countByStatusIn(Collection<String> statuses) {
            return delegate.countByStatusIn(statuses);
        }

        @Override
        public long countByStatus(String status) {
            return delegate.countByStatus(status);
        }

        @Override
        public long countAll() {
            return delegate.countAll();
        }
    }

    private static class CountingClient implements ClientPlatformRepository {
        private final InMemoryRsmsRepositories.ClientPlatformRepo delegate;
        int listByIdsCalls;
        int findByIdCalls;

        CountingClient(InMemoryRsmsRepositories.ClientPlatformRepo delegate) {
            this.delegate = delegate;
        }

        @Override
        public PageSlice<ClientPlatform> page(ClientPlatformQuery query) {
            return delegate.page(query);
        }

        @Override
        public List<ClientPlatform> list(ClientPlatformQuery query) {
            return delegate.list(query);
        }

        @Override
        public List<ClientPlatform> listAll() {
            return delegate.listAll();
        }

        @Override
        public List<ClientPlatform> listByIds(Collection<Long> ids) {
            listByIdsCalls++;
            return delegate.listByIds(ids);
        }

        @Override
        public Optional<ClientPlatform> findById(Long id) {
            findByIdCalls++;
            return delegate.findById(id);
        }

        @Override
        public Optional<ClientPlatform> findByServerAndUniqueCode(String serverPlatformCode, String uniqueCode) {
            return delegate.findByServerAndUniqueCode(serverPlatformCode, uniqueCode);
        }

        @Override
        public List<ClientPlatform> listByServerPlatformCode(String serverPlatformCode) {
            return delegate.listByServerPlatformCode(serverPlatformCode);
        }

        @Override
        public void insert(ClientPlatform platform) {
            delegate.insert(platform);
        }

        @Override
        public int update(ClientPlatform platform, int expectedRowVersion) {
            return delegate.update(platform, expectedRowVersion);
        }

        @Override
        public int softDelete(Long id, Instant now, String operator) {
            return delegate.softDelete(id, now, operator);
        }
    }

    private static class CountingServer implements ServerPlatformRepository {
        private final InMemoryRsmsRepositories.ServerPlatformRepo delegate;
        int listCalls;
        int findByCodeCalls;

        CountingServer(InMemoryRsmsRepositories.ServerPlatformRepo delegate) {
            this.delegate = delegate;
        }

        @Override
        public PageSlice<ServerPlatform> page(ServerPlatformQuery query) {
            return delegate.page(query);
        }

        @Override
        public List<ServerPlatform> list(ServerPlatformQuery query) {
            listCalls++;
            return delegate.list(query);
        }

        @Override
        public List<ServerPlatform> listOptions() {
            return delegate.listOptions();
        }

        @Override
        public Optional<ServerPlatform> findById(Long id) {
            return delegate.findById(id);
        }

        @Override
        public Optional<ServerPlatform> findByCode(String code) {
            findByCodeCalls++;
            return delegate.findByCode(code);
        }

        @Override
        public void insert(ServerPlatform platform) {
            delegate.insert(platform);
        }

        @Override
        public int update(ServerPlatform platform, int expectedRowVersion) {
            return delegate.update(platform, expectedRowVersion);
        }

        @Override
        public int softDelete(Long id, Instant now, String operator) {
            return delegate.softDelete(id, now, operator);
        }

        @Override
        public Optional<PlatformCredential> findCredentialByRef(String credentialRef) {
            return delegate.findCredentialByRef(credentialRef);
        }

        @Override
        public void saveCredential(PlatformCredential credential) {
            delegate.saveCredential(credential);
        }
    }
}
