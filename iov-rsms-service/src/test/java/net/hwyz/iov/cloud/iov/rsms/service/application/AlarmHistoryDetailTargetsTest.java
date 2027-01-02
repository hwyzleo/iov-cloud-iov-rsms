package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.adapter.web.assembler.RsmsWebAssembler;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.AlarmHandleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.AlarmDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AlarmAppService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmHandling;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformCredential;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.DeliveryRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.AlarmQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ClientPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.TIME;
import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.VIN2;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("报警历史详情/时间字段/目标平台投递信息")
class AlarmHistoryDetailTargetsTest {

    private InMemoryRsmsRepositories.Alarm alarmRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private OpsProperties opsProperties;
    private AlarmAppService alarmAppService;
    private ServerPlatform server1;
    private ServerPlatform server2;
    private ClientPlatform client1;
    private ClientPlatform client2;

    @BeforeEach
    void setUp() {
        alarmRepo = new InMemoryRsmsRepositories.Alarm();
        messageRepo = new InMemoryRsmsRepositories.Message();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        opsProperties = new OpsProperties();
        alarmAppService = new AlarmAppService(alarmRepo, messageRepo, deliveryRepo, clientRepo, serverRepo,
                new AuditService(auditRepo), opsProperties);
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

    private AlarmEvent.AlarmEventBuilder alarmBuilder(String alarmId, String messageId, String relatedMessageIds) {
        return AlarmEvent.builder().alarmId(alarmId).vin(VIN2).alarmType("HIGHEST_LEVEL").level(3)
                .status("OPEN").occurredTime(TIME).lastSeenTime(TIME.plusSeconds(30))
                .messageId(messageId).relatedMessageIds(relatedMessageIds).handled(false);
    }

    private TargetDelivery.TargetDeliveryBuilder delivery(long id, String deliveryId, String messageId,
                                                          String targetId, String status, Instant createTime) {
        return TargetDelivery.builder().id(id).deliveryId(deliveryId).messageId(messageId)
                .targetId(targetId).deliveryKind("INITIAL").status(status)
                .retryCount(0).maxRetry(3).acked(false).createTime(createTime).updateTime(createTime);
    }

    private GbMessage message(String messageId, long id) {
        return GbMessage.builder().id(id).messageId(messageId).vin(VIN2).dedupKey("k-" + messageId)
                .protocolVersion("2025").commandFlag(2).messageType("REALTIME")
                .samplingTime(TIME.plusSeconds(id)).receiveTime(TIME.plusSeconds(id)).build();
    }

    private Map<String, Object> targetByClient(Map<String, Object> view, ClientPlatform client) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> targets = (List<Map<String, Object>>) view.get("targets");
        return targets.stream()
                .filter(item -> String.valueOf(client.getId()).equals(item.get("clientPlatformId")))
                .findFirst().orElseThrow();
    }

    private AlarmEvent findByAlarmId(List<AlarmEvent> alarms, String alarmId) {
        return alarms.stream().filter(a -> alarmId.equals(a.getAlarmId())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("detail 支持 alarmId 与数字 id 等价查找，响应保留业务 alarmId，非存在/非法 ID 返回 610002")
    void detailByAlarmIdOrNumericId() {
        AlarmEvent alarm = alarmBuilder("ALM_DETAIL", "M_D", "[\"M_D\"]")
                .beforeDataJson("{\"before\":1}").afterDataJson("{\"after\":2}").build();
        alarmRepo.insertAlarm(alarm);
        Long dbId = alarm.getId();
        assertNotNull(dbId);
        messageRepo.insertMessage(message("M_D", 1L));
        deliveryRepo.insert(delivery(1L, "DD1", "M_D", String.valueOf(client1.getId()), "ACKED", TIME)
                .acked(true).ackCode(1).ackTime(TIME.plusSeconds(5)).sentTime(TIME.plusSeconds(1)).build());

        AlarmDetail byAlarmId = alarmAppService.detail("ALM_DETAIL");
        AlarmDetail byNumeric = alarmAppService.detail(String.valueOf(dbId));
        AlarmDetail trimmed = alarmAppService.detail("  ALM_DETAIL  ");
        assertEquals("ALM_DETAIL", byAlarmId.getAlarm().getAlarmId());
        assertEquals("ALM_DETAIL", byNumeric.getAlarm().getAlarmId());
        assertEquals("ALM_DETAIL", trimmed.getAlarm().getAlarmId());
        assertEquals(dbId, byNumeric.getAlarm().getId());
        assertEquals(1, byAlarmId.getDeliveries().size());
        assertEquals(1, byNumeric.getDeliveries().size());

        Map<String, Object> view = RsmsWebAssembler.alarmDetailView(byAlarmId);
        assertEquals("ALM_DETAIL", view.get("alarmId"));
        assertInstanceOf(String.class, view.get("id"));
        assertEquals(String.valueOf(dbId), view.get("id"));
        assertEquals(TIME, view.get("occurredTime"));
        assertEquals(TIME.plusSeconds(30), view.get("lastSeenTime"));
        assertEquals(byAlarmId.getDeliveries().size(), ((List<?>) view.get("deliveries")).size());

        Map<String, Object> numericView = RsmsWebAssembler.alarmDetailView(byNumeric);
        assertEquals(view.get("targets"), numericView.get("targets"));
        assertEquals(view.get("deliveries"), numericView.get("deliveries"));
        assertEquals(view.get("handlingRecords"), numericView.get("handlingRecords"));
        assertEquals(view.get("relatedMessages"), numericView.get("relatedMessages"));

        for (String key : List.of("999999", "NOT_EXIST", "999999999999999999999999999", " ")) {
            RsmsException ex = assertThrows(RsmsException.class, () -> alarmAppService.detail(key));
            assertEquals(RsmsErrorCode.NOT_FOUND, ex.getErrorCode());
            assertEquals("610002", ((RsmsErrorCode) ex.getErrorCode()).getCode());
        }
    }

    @Test
    @DisplayName("handle 支持 alarmId 与数字 id；处理记录/审计统一业务 alarmId，handled/handledTime 更新且详情可取到")
    void handleByAlarmIdOrNumericId() {
        AlarmEvent alarm = alarmBuilder("ALM_HANDLE", "M_H", "[\"M_H\"]").build();
        alarmRepo.insertAlarm(alarm);
        Long dbId = alarm.getId();
        messageRepo.insertMessage(message("M_H", 1L));

        AlarmHandleCommand command = new AlarmHandleCommand();
        command.setHandled(true);
        command.setNote("已处置");
        AlarmDetail handled = alarmAppService.handle("ALM_HANDLE", command, "op1");
        assertEquals(Boolean.TRUE, handled.getAlarm().getHandled());
        assertNotNull(handled.getAlarm().getHandledTime());
        assertEquals(1, handled.getHandlings().size());
        assertEquals("ALM_HANDLE", handled.getHandlings().get(0).getAlarmId());
        assertEquals("已处置", handled.getHandlings().get(0).getNote());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "ALARM_HANDLE".equals(l.getAction())
                && "ALM_HANDLE".equals(l.getObjectId()) && "op1".equals(l.getOperator())));
        assertEquals(1, alarmAppService.detail(String.valueOf(dbId)).getHandlings().size());

        command.setHandled(false);
        command.setNote("误报复核");
        AlarmDetail reverted = alarmAppService.handle(String.valueOf(dbId), command, "op2");
        assertEquals(Boolean.FALSE, reverted.getAlarm().getHandled());
        assertNull(reverted.getAlarm().getHandledTime());
        assertEquals(2, reverted.getHandlings().size());
        assertTrue(reverted.getHandlings().stream().allMatch(h -> "ALM_HANDLE".equals(h.getAlarmId())));
        Map<String, Object> view = RsmsWebAssembler.alarmDetailView(reverted);
        assertEquals(Boolean.FALSE, view.get("handled"));
        assertNull(view.get("handledTime"));
        assertEquals(2, ((List<?>) view.get("handlingRecords")).size());
        List<Object> audits = auditRepo.logs.stream().filter(l -> "ALARM_HANDLE".equals(l.getAction()))
                .map(l -> (Object) l).toList();
        assertEquals(2, audits.size());
        assertTrue(auditRepo.logs.stream().filter(l -> "ALARM_HANDLE".equals(l.getAction()))
                .allMatch(l -> "ALM_HANDLE".equals(l.getObjectId())));

        RsmsException ex = assertThrows(RsmsException.class,
                () -> alarmAppService.handle(String.valueOf(dbId + 999), command, "op3"));
        assertEquals(RsmsErrorCode.NOT_FOUND, ex.getErrorCode());
        assertEquals("610002", ((RsmsErrorCode) ex.getErrorCode()).getCode());
    }

    @Test
    @DisplayName("列表/导出目标聚合：messageId+relatedMessageIds 多消息同目标投递去重为 1，状态/时间/字段回填正确")
    void listAndExportTargetsAggregation() {
        messageRepo.insertMessage(message("M_A1", 1L));
        messageRepo.insertMessage(message("M_A2", 2L));
        String targetId = String.valueOf(client1.getId());
        deliveryRepo.insert(delivery(1L, "DA1", "M_A1", targetId, "SENT", TIME)
                .sentTime(TIME.plusSeconds(1)).build());
        deliveryRepo.insert(delivery(2L, "DA2", "M_A1", targetId, "ACKED", TIME.plusSeconds(2))
                .acked(true).ackCode(1).sentTime(TIME.plusSeconds(3)).ackTime(TIME.plusSeconds(10)).build());
        deliveryRepo.insert(delivery(3L, "DA3", "M_A2", targetId, "ACKED", TIME.plusSeconds(3))
                .acked(true).ackCode(1).sentTime(TIME.plusSeconds(15)).ackTime(TIME.plusSeconds(20)).build());

        AlarmEvent alarm = alarmBuilder("ALM_TARGETS", "M_A1", "[\"M_A1\",\"M_A2\"]")
                .clearedTime(TIME.plusSeconds(60)).deliveryStatus("ACKED").build();
        alarmRepo.insertAlarm(alarm);

        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        PageSlice<AlarmEvent> page = alarmAppService.list(query);
        assertEquals(1, page.getTotal());
        AlarmEvent record = page.getRecords().get(0);
        assertEquals(List.of("DA1", "DA2", "DA3"),
                record.getDeliveries().stream().map(TargetDelivery::getDeliveryId).toList());
        Map<String, Object> view = RsmsWebAssembler.alarmSummaryView(record);
        assertInstanceOf(String.class, view.get("id"));
        assertEquals(String.valueOf(record.getId()), view.get("id"));
        assertInstanceOf(String.class, view.get("alarmId"));
        assertEquals("ALM_TARGETS", view.get("alarmId"));
        assertEquals(TIME, view.get("occurredTime"));
        assertEquals(TIME.plusSeconds(60), view.get("clearedTime"));
        assertEquals("ACKED", view.get("deliveryStatus"));
        assertEquals("ACKED", view.get("ackStatus"));
        assertEquals(TIME.plusSeconds(20), view.get("ackTime"));

        List<?> targets = (List<?>) view.get("targets");
        assertEquals(1, targets.size());
        Map<?, ?> target = (Map<?, ?>) targets.get(0);
        assertEquals(Set.of("targetId", "clientPlatformId", "clientPlatformCode", "uniqueCode",
                        "serverPlatformCode", "serverPlatformName", "targetName", "deliveryStatus", "status",
                        "acked", "ackCode", "deliveryCount", "lastSentTime", "lastAckTime", "errorMessage"),
                target.keySet());
        assertEquals(targetId, target.get("targetId"));
        assertInstanceOf(String.class, target.get("targetId"));
        assertEquals(targetId, target.get("clientPlatformId"));
        assertInstanceOf(String.class, target.get("clientPlatformId"));
        assertEquals("T1", target.get("clientPlatformCode"));
        assertEquals("T1", target.get("uniqueCode"));
        assertEquals("SRV1", target.get("serverPlatformCode"));
        assertEquals("国家平台", target.get("serverPlatformName"));
        assertEquals("ACKED", target.get("deliveryStatus"));
        assertEquals("ACKED", target.get("status"));
        assertEquals(true, target.get("acked"));
        assertEquals(1, target.get("ackCode"));
        assertEquals(3, target.get("deliveryCount"));
        assertEquals(TIME.plusSeconds(20), target.get("lastSentTime"));
        assertEquals(TIME.plusSeconds(20), target.get("lastAckTime"));

        List<AlarmEvent> exported = alarmAppService.export(query, "exporter");
        assertEquals(1, exported.size());
        Map<String, Object> exportView = RsmsWebAssembler.alarmSummaryView(exported.get(0));
        assertEquals(view.get("targets"), exportView.get("targets"));
        assertEquals("ACKED", exportView.get("deliveryStatus"));
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "ALARM_EXPORT".equals(l.getAction())
                && "exporter".equals(l.getOperator())));
    }

    @Test
    @DisplayName("多目标报警：relatedMessageIds 中不同消息投递到不同客户端，targets 2 项且保留 alarm 非空状态")
    void multiTargetAlarm() {
        messageRepo.insertMessage(message("M_B1", 1L));
        messageRepo.insertMessage(message("M_B2", 2L));
        deliveryRepo.insert(delivery(11L, "DB1", "M_B1", String.valueOf(client1.getId()), "ACKED", TIME)
                .acked(true).ackCode(1).sentTime(TIME.plusSeconds(2)).ackTime(TIME.plusSeconds(10)).build());
        deliveryRepo.insert(delivery(12L, "DB2", "M_B2", String.valueOf(client2.getId()), "SENT", TIME.plusSeconds(1))
                .sentTime(TIME.plusSeconds(5)).build());
        AlarmEvent alarm = alarmBuilder("ALM_MULTI", "M_B1", "[\"M_B1\",\"M_B2\"]")
                .deliveryStatus("ACKED").ackStatus(null).ackTime(TIME.plusSeconds(99)).build();
        alarmRepo.insertAlarm(alarm);

        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        AlarmEvent record = alarmAppService.list(query).getRecords().get(0);
        Map<String, Object> view = RsmsWebAssembler.alarmSummaryView(record);
        assertEquals(2, ((List<?>) view.get("targets")).size());
        assertEquals("ACKED", view.get("deliveryStatus"));
        assertEquals("ACKED", view.get("ackStatus"));
        assertEquals(TIME.plusSeconds(99), view.get("ackTime"));

        Map<String, Object> target1 = targetByClient(view, client1);
        assertEquals("T1", target1.get("uniqueCode"));
        assertEquals("T1", target1.get("clientPlatformCode"));
        assertEquals("SRV1", target1.get("serverPlatformCode"));
        assertEquals("国家平台", target1.get("serverPlatformName"));
        assertEquals("ACKED", target1.get("deliveryStatus"));
        assertEquals(true, target1.get("acked"));
        assertEquals(1, target1.get("deliveryCount"));
        assertEquals(TIME.plusSeconds(10), target1.get("lastAckTime"));

        Map<String, Object> target2 = targetByClient(view, client2);
        assertEquals("T2", target2.get("uniqueCode"));
        assertEquals("T2", target2.get("clientPlatformCode"));
        assertEquals("SRV2", target2.get("serverPlatformCode"));
        assertEquals("地方平台", target2.get("serverPlatformName"));
        assertEquals("SENT", target2.get("deliveryStatus"));
        assertEquals(false, target2.get("acked"));
        assertEquals(1, target2.get("deliveryCount"));
        assertEquals(TIME.plusSeconds(5), target2.get("lastSentTime"));
    }

    @Test
    @DisplayName("无投递报警 targets=[] 且保留原 deliveryStatus/ackStatus/ackTime，不伪造目标")
    void noDeliveriesAlarm() {
        AlarmEvent withFields = alarmBuilder("ALM_NONE_1", null, null)
                .deliveryStatus("ACKED").ackStatus("ACKED").ackTime(TIME.plusSeconds(7)).build();
        AlarmEvent nullFields = alarmBuilder("ALM_NONE_2", "M_EMPTY", null).build();
        alarmRepo.insertAlarm(withFields);
        alarmRepo.insertAlarm(nullFields);

        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        List<AlarmEvent> records = alarmAppService.list(query).getRecords();
        Map<String, Object> view1 = RsmsWebAssembler.alarmSummaryView(findByAlarmId(records, "ALM_NONE_1"));
        assertEquals(List.of(), view1.get("targets"));
        assertEquals("ACKED", view1.get("deliveryStatus"));
        assertEquals("ACKED", view1.get("ackStatus"));
        assertEquals(TIME.plusSeconds(7), view1.get("ackTime"));

        Map<String, Object> view2 = RsmsWebAssembler.alarmSummaryView(findByAlarmId(records, "ALM_NONE_2"));
        assertEquals(List.of(), view2.get("targets"));
        assertNull(view2.get("deliveryStatus"));
        assertNull(view2.get("ackStatus"));
        assertNull(view2.get("ackTime"));

        Map<String, Object> detailView = RsmsWebAssembler.alarmDetailView(alarmAppService.detail("ALM_NONE_1"));
        assertEquals(List.of(), detailView.get("targets"));
        assertEquals(List.of(), detailView.get("deliveries"));
        assertEquals("ACKED", detailView.get("deliveryStatus"));
    }

    @Test
    @DisplayName("deliveryStatus/ackStatus/ackTime 为空时从 deliveries 回退推导，不修改存储字段")
    void aggregateFallbackFromDeliveries() {
        messageRepo.insertMessage(message("M_F1", 1L));
        messageRepo.insertMessage(message("M_F2", 2L));
        deliveryRepo.insert(delivery(21L, "DF1", "M_F1", String.valueOf(client1.getId()), "SENT", TIME)
                .sentTime(TIME.plusSeconds(1)).build());
        deliveryRepo.insert(delivery(22L, "DF2", "M_F2", String.valueOf(client1.getId()), "ACKED", TIME.plusSeconds(1))
                .acked(true).ackCode(1).sentTime(TIME.plusSeconds(2)).ackTime(TIME.plusSeconds(30)).build());
        deliveryRepo.insert(delivery(23L, "DF3", "M_F3", String.valueOf(client2.getId()), "SENT", TIME.plusSeconds(2))
                .sentTime(TIME.plusSeconds(4)).build());
        deliveryRepo.insert(delivery(24L, "DF4", "M_F4", "LEGACY_TARGET", "SENT", TIME.plusSeconds(3))
                .targetName("旧目标").build());

        alarmRepo.insertAlarm(alarmBuilder("ALM_FALLBACK", "M_F1", "[\"M_F1\",\"M_F2\"]").build());
        alarmRepo.insertAlarm(alarmBuilder("ALM_SENT_ONLY", "M_F3", null).build());
        alarmRepo.insertAlarm(alarmBuilder("ALM_LEGACY", "M_F4", null).build());

        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        List<AlarmEvent> records = alarmAppService.list(query).getRecords();

        AlarmEvent fallback = findByAlarmId(records, "ALM_FALLBACK");
        assertNull(fallback.getDeliveryStatus());
        assertNull(fallback.getAckStatus());
        assertNull(fallback.getAckTime());
        Map<String, Object> fallbackView = RsmsWebAssembler.alarmSummaryView(fallback);
        assertEquals("SENT", fallbackView.get("deliveryStatus"));
        assertEquals("ACKED", fallbackView.get("ackStatus"));
        assertEquals(TIME.plusSeconds(30), fallbackView.get("ackTime"));
        // 视图回退不改动存储字段
        AlarmEvent stored = alarmRepo.findByAlarmId("ALM_FALLBACK").orElseThrow();
        assertNull(stored.getDeliveryStatus());
        assertNull(stored.getAckStatus());
        assertNull(stored.getAckTime());

        Map<String, Object> sentOnlyView = RsmsWebAssembler.alarmSummaryView(findByAlarmId(records, "ALM_SENT_ONLY"));
        assertEquals("SENT", sentOnlyView.get("deliveryStatus"));
        assertEquals("SENT", sentOnlyView.get("ackStatus"));
        assertNull(sentOnlyView.get("ackTime"));

        Map<String, Object> legacyView = RsmsWebAssembler.alarmSummaryView(findByAlarmId(records, "ALM_LEGACY"));
        List<?> legacyTargets = (List<?>) legacyView.get("targets");
        assertEquals(1, legacyTargets.size());
        Map<?, ?> legacyTarget = (Map<?, ?>) legacyTargets.get(0);
        assertEquals("LEGACY_TARGET", legacyTarget.get("targetId"));
        assertNull(legacyTarget.get("clientPlatformId"));
        assertNull(legacyTarget.get("uniqueCode"));
        assertEquals("SENT", legacyView.get("deliveryStatus"));
    }

    @Test
    @DisplayName("批量无 N+1：列表 2 条共享/不共享 relatedMessageIds 仅一次 listByMessageIds、0 次 listByMessageId、至多一次 listByIds；导出一次")
    void batchNoNPlusOne() {
        messageRepo.insertMessage(message("M_N1", 1L));
        messageRepo.insertMessage(message("M_N2", 2L));
        messageRepo.insertMessage(message("M_SHARED", 3L));
        deliveryRepo.insert(delivery(31L, "DN1", "M_N1", String.valueOf(client1.getId()), "ACKED", TIME)
                .acked(true).ackCode(1).build());
        deliveryRepo.insert(delivery(32L, "DN2", "M_N2", String.valueOf(client2.getId()), "SENT", TIME).build());
        deliveryRepo.insert(delivery(33L, "DN3", "M_SHARED", String.valueOf(client1.getId()), "SENT", TIME.plusSeconds(1))
                .build());
        alarmRepo.insertAlarm(alarmBuilder("ALM_N1", "M_N1", "[\"M_N1\",\"M_SHARED\"]").build());
        alarmRepo.insertAlarm(alarmBuilder("ALM_N2", "M_N2", "[\"M_N2\",\"M_SHARED\"]").build());

        CountingDelivery countedDelivery = new CountingDelivery(deliveryRepo);
        CountingClient countedClient = new CountingClient(clientRepo);
        CountingServer countedServer = new CountingServer(serverRepo);
        AlarmAppService service = new AlarmAppService(alarmRepo, messageRepo, countedDelivery, countedClient,
                countedServer, new AuditService(auditRepo), opsProperties);
        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);

        PageSlice<AlarmEvent> page = service.list(query);
        assertEquals(2, page.getTotal());
        assertEquals(1, countedDelivery.listByMessageIdsCalls);
        assertEquals(0, countedDelivery.listByMessageIdCalls);
        assertTrue(countedClient.listByIdsCalls <= 1);
        assertEquals(1, countedClient.listByIdsCalls);
        assertEquals(0, countedClient.findByIdCalls);
        assertEquals(0, countedServer.findByCodeCalls);

        AlarmEvent n1 = findByAlarmId(page.getRecords(), "ALM_N1");
        AlarmEvent n2 = findByAlarmId(page.getRecords(), "ALM_N2");
        assertTrue(n1.getDeliveries().stream().anyMatch(d -> "DN3".equals(d.getDeliveryId())), "共享消息投递不得遗漏");
        assertTrue(n2.getDeliveries().stream().anyMatch(d -> "DN3".equals(d.getDeliveryId())), "共享消息投递不得遗漏");
        assertEquals(1, ((List<?>) RsmsWebAssembler.alarmSummaryView(n1).get("targets")).size());
        assertEquals(2, ((List<?>) RsmsWebAssembler.alarmSummaryView(n2).get("targets")).size());

        countedDelivery.listByMessageIdsCalls = 0;
        countedDelivery.listByMessageIdCalls = 0;
        countedClient.listByIdsCalls = 0;
        countedClient.findByIdCalls = 0;
        countedServer.listCalls = 0;
        List<AlarmEvent> exported = service.export(query, "exporter");
        assertEquals(2, exported.size());
        assertEquals(1, countedDelivery.listByMessageIdsCalls);
        assertEquals(0, countedDelivery.listByMessageIdCalls);
        assertEquals(1, countedClient.listByIdsCalls);
        assertEquals(0, countedClient.findByIdCalls);
        assertEquals(1, countedServer.listCalls);
    }

    @Test
    @DisplayName("详情视图完整字段：deliveries 完整、targets 与列表一致、关联/处理/窗口/前后数据存在、数字 id 等价")
    void detailViewCompleteAndConsistent() {
        messageRepo.insertMessage(message("M_D1", 1L));
        messageRepo.insertMessage(message("M_D2", 2L));
        deliveryRepo.insert(delivery(41L, "DD1", "M_D1", String.valueOf(client1.getId()), "ACKED", TIME)
                .targetName("目标1").acked(true).ackCode(1).sentTime(TIME.plusSeconds(1))
                .ackTime(TIME.plusSeconds(10)).build());
        deliveryRepo.insert(delivery(42L, "DD2", "M_D2", String.valueOf(client2.getId()), "FAILED",
                TIME.plusSeconds(1)).targetName("目标2").errorCode("E2").errorMessage("平台拒绝")
                .sentTime(TIME.plusSeconds(2)).build());
        AlarmEvent alarm = alarmBuilder("ALM_DET", "M_D1", "[\"M_D1\",\"M_D2\"]")
                .clearedTime(TIME.plusSeconds(60)).beforeDataJson("{\"before\":1}")
                .afterDataJson("{\"after\":2}").rawAlarmJson("{\"raw\":true}").traceId("trace-det").build();
        alarmRepo.insertAlarm(alarm);
        Long dbId = alarm.getId();
        alarmRepo.insertHandling(AlarmHandling.builder().alarmId("ALM_DET").handled(true).note("已处理")
                .operator("op").handleTime(TIME).createTime(TIME).build());
        alarmRepo.insertWindow(MonitoringWindow.builder().windowId("W_DET").vin(VIN2).kind("ALARM_3_4")
                .status("CLOSED").startTime(TIME.minusSeconds(30)).endTime(TIME.plusSeconds(60)).build());

        AlarmDetail detail = alarmAppService.detail("ALM_DET");
        Map<String, Object> view = RsmsWebAssembler.alarmDetailView(detail);
        assertEquals("ALM_DET", view.get("alarmId"));
        assertInstanceOf(String.class, view.get("id"));
        assertEquals(String.valueOf(dbId), view.get("id"));
        assertEquals(TIME, view.get("occurredTime"));
        assertEquals(TIME.plusSeconds(60), view.get("clearedTime"));
        assertEquals(TIME.plusSeconds(30), view.get("lastSeenTime"));
        assertEquals("OPEN", view.get("status"));
        assertEquals("FAILED", view.get("deliveryStatus"));
        assertEquals("ACKED", view.get("ackStatus"));
        assertEquals(TIME.plusSeconds(10), view.get("ackTime"));
        assertEquals(false, view.get("handled"));
        assertNull(view.get("handledTime"));
        assertEquals("M_D1", view.get("triggeredByMessageId"));
        assertNotNull(view.get("beforeData"));
        assertNotNull(view.get("afterData"));
        assertEquals("{\"before\":1}", view.get("beforeDataJson"));
        assertEquals("{\"after\":2}", view.get("afterDataJson"));
        assertEquals(Map.of("raw", true), view.get("rawAlarm"));
        assertEquals(1, ((List<?>) view.get("handlingRecords")).size());
        assertEquals(1, ((List<?>) view.get("handlings")).size());
        assertEquals(2, ((List<?>) view.get("relatedMessages")).size());
        assertEquals(1, ((List<?>) view.get("monitoringWindows")).size());

        List<?> targets = (List<?>) view.get("targets");
        assertEquals(2, targets.size());
        List<?> deliveries = (List<?>) view.get("deliveries");
        assertEquals(2, deliveries.size());
        Set<String> expectedDeliveryKeys = Set.of("id", "deliveryId", "messageId", "resendTaskId", "targetId",
                "targetName", "clientPlatformId", "clientPlatformCode", "uniqueCode", "serverPlatformCode",
                "serverPlatformName", "vin", "deliveryKind", "status", "errorCode", "errorMessage", "retryCount",
                "maxRetry", "nextRetryTime", "lastAttemptTime", "sentTime", "ackTime", "acked", "ackCode",
                "traceId", "createTime", "updateTime");
        for (Object item : deliveries) {
            Map<?, ?> deliveryView = (Map<?, ?>) item;
            assertTrue(deliveryView.keySet().containsAll(expectedDeliveryKeys),
                    "detail deliveries 缺少完整字段: " + expectedDeliveryKeys);
        }
        Map<?, ?> failed = deliveries.stream().map(item -> (Map<?, ?>) item)
                .filter(item -> "DD2".equals(item.get("deliveryId"))).findFirst().orElseThrow();
        assertEquals("E2", failed.get("errorCode"));
        assertEquals("平台拒绝", failed.get("errorMessage"));
        assertEquals("FAILED", failed.get("status"));
        assertEquals(false, failed.get("acked"));
        assertNotNull(failed.get("sentTime"));
        assertNotNull(failed.get("createTime"));
        assertNotNull(failed.get("updateTime"));

        // 与列表 view 的 targets 保持一致
        AlarmQuery query = new AlarmQuery();
        query.setVin(VIN2);
        List<AlarmEvent> listed = alarmAppService.list(query).getRecords();
        Map<String, Object> listView = RsmsWebAssembler.alarmSummaryView(findByAlarmId(listed, "ALM_DET"));
        assertEquals(listView.get("targets"), view.get("targets"));
        assertEquals(listView.get("deliveryStatus"), view.get("deliveryStatus"));
        assertEquals(listView.get("ackStatus"), view.get("ackStatus"));
        assertEquals(listView.get("ackTime"), view.get("ackTime"));

        // 数字 id 与 alarmId 详情等价
        Map<String, Object> numericView = RsmsWebAssembler.alarmDetailView(alarmAppService.detail(String.valueOf(dbId)));
        assertEquals(view, numericView);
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
