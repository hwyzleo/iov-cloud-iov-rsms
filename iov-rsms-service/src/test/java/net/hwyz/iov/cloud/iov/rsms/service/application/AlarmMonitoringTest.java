package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.AlarmHandleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.AlarmDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AlarmAppService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AlarmService;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.AuditService;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.TargetDelivery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.Gb32960Parser;
import net.hwyz.iov.cloud.iov.rsms.service.domain.service.MonitoringPolicy;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.OpsProperties;
import net.hwyz.iov.cloud.iov.rsms.service.support.InMemoryRsmsRepositories;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static net.hwyz.iov.cloud.iov.rsms.service.support.GbTestData.*;
import static org.junit.jupiter.api.Assertions.*;

@DisplayName("报警事件/热事件/下高压与3-4级报警监测/处理分离")
class AlarmMonitoringTest {

    private InMemoryRsmsRepositories.Alarm alarmRepo;
    private InMemoryRsmsRepositories.Message messageRepo;
    private InMemoryRsmsRepositories.Audit auditRepo;
    private InMemoryRsmsRepositories.Delivery deliveryRepo;
    private InMemoryRsmsRepositories.ServerPlatformRepo serverRepo;
    private InMemoryRsmsRepositories.ClientPlatformRepo clientRepo;
    private AlarmService alarmService;
    private AlarmAppService alarmAppService;
    private final Gb32960Parser parser = new Gb32960Parser();
    private int seq = 0;

    @BeforeEach
    void setUp() {
        alarmRepo = new InMemoryRsmsRepositories.Alarm();
        messageRepo = new InMemoryRsmsRepositories.Message();
        auditRepo = new InMemoryRsmsRepositories.Audit();
        deliveryRepo = new InMemoryRsmsRepositories.Delivery();
        serverRepo = new InMemoryRsmsRepositories.ServerPlatformRepo();
        clientRepo = new InMemoryRsmsRepositories.ClientPlatformRepo();
        alarmService = new AlarmService(alarmRepo, messageRepo);
        alarmAppService = new AlarmAppService(alarmRepo, messageRepo, deliveryRepo, clientRepo, serverRepo,
                new AuditService(auditRepo), new OpsProperties());
    }

    private record ParsedMsg(GbPacket packet, GbMessage message) {}

    private ParsedMsg message(Instant time, byte[]... items) {
        B data = b().time(time);
        for (byte[] item : items) data.raw(item);
        byte[] raw = wrap(ProtocolVersion.V2025, 0x02, 0xFE, VIN2, data.build());
        GbPacket packet = parser.parse(raw);
        String id = "MSG-" + (++seq);
        GbMessage msg = GbMessage.builder().messageId(id).vin(VIN2).protocolVersion("2025")
                .commandFlag(2).messageType("REALTIME").samplingTime(time).receiveTime(time)
                .rawPayload(raw).rawHex("00").payloadLength(raw.length).validationStatus("VALID")
                .traceId("trace-" + id).build();
        messageRepo.insertMessage(msg);
        return new ParsedMsg(packet, msg);
    }

    private byte[] alarmClear2025() {
        return item(0x06, b().u8(0).u32(0).u8(0).u8(0).u8(0).u8(0).u8(0).build());
    }

    @Test
    @DisplayName("报警发生/持续/解除：事件前后数据、关联报文、通用报警/故障列表")
    void alarmLifecycle() {
        Instant t1 = TIME;
        ParsedMsg m1 = message(t1, alarm2025(2, 0x2L));
        List<AlarmEvent> created = alarmService.processMessage(m1.message(), m1.packet(), "{\"prev\":true}");
        assertEquals(3, created.size());
        AlarmEvent highest = created.stream().filter(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())).findFirst().orElseThrow();
        assertEquals(2, highest.getLevel());
        assertEquals("OPEN", highest.getStatus());
        assertEquals(t1, highest.getOccurredTime());
        assertTrue(highest.getBeforeDataJson().contains("MSG-1"));
        assertTrue(highest.getBeforeDataJson().contains("samplingTime"));
        assertTrue(highest.getAfterDataJson().contains("ALARM"));
        assertEquals("MSG-1", highest.getMessageId());
        assertTrue(highest.getRelatedMessageIds().contains("MSG-1"));
        assertTrue(created.stream().anyMatch(a -> "GENERAL_FLAG".equals(a.getAlarmType())
                && a.getGeneralFlags() == 2L && a.getFaultyBits().contains("1")));
        assertTrue(created.stream().anyMatch(a -> "FAULT_LIST".equals(a.getAlarmType())
                && a.getFaultCodes().contains("batteryFaultCodes") || a.getFaultCodes().contains("11223344")));

        Instant t2 = t1.plusSeconds(60);
        ParsedMsg m2 = message(t2, alarm2025(2, 0x2L));
        List<AlarmEvent> continued = alarmService.processMessage(m2.message(), m2.packet(), null);
        assertEquals(3, continued.size());
        AlarmEvent highest2 = alarmRepo.alarms.stream().filter(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())).findFirst().orElseThrow();
        assertEquals(1, alarmRepo.alarms.stream().filter(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())).count());
        assertEquals(t1, highest2.getOccurredTime());
        assertEquals(t2, highest2.getLastSeenTime());
        assertTrue(highest2.getRelatedMessageIds().contains("MSG-2"));

        Instant t3 = t1.plusSeconds(120);
        ParsedMsg m3 = message(t3, alarmClear2025());
        List<AlarmEvent> cleared = alarmService.processMessage(m3.message(), m3.packet(), null);
        assertEquals(3, cleared.size());
        assertTrue(alarmRepo.alarms.stream().allMatch(a -> "CLEARED".equals(a.getStatus())));
        AlarmEvent clearedHighest = alarmRepo.alarms.stream().filter(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())).findFirst().orElseThrow();
        assertEquals(t3, clearedHighest.getClearedTime());
        assertTrue(clearedHighest.getRelatedMessageIds().contains("MSG-3"));
    }

    @Test
    @DisplayName("热事件报警标志 bit23 强制等级 4，生成 THERMAL_EVENT")
    void thermalEvent() {
        ParsedMsg m = message(TIME, alarm2025(1, 1L << 23));
        assertEquals(4, MonitoringPolicy.effectiveAlarmLevel(m.packet()));
        assertTrue(MonitoringPolicy.thermalEvent(m.packet()));
        List<AlarmEvent> events = alarmService.processMessage(m.message(), m.packet(), null);
        assertTrue(events.stream().anyMatch(a -> "THERMAL_EVENT".equals(a.getAlarmType()) && a.getLevel() == 4));
    }

    @Test
    @DisplayName("转发/确认状态与人工处理分离：人工处理不改变原始报警事实/监管回执")
    void handlingSeparateFromFactAndAck() {
        ParsedMsg m = message(TIME, alarm2025(3, 0x2L));
        List<AlarmEvent> events = alarmService.processMessage(m.message(), m.packet(), null);
        AlarmEvent highest = events.stream().filter(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())).findFirst().orElseThrow();
        TargetDelivery delivery = TargetDelivery.builder().deliveryId("D1").messageId(m.message().getMessageId())
                .targetId("T1").status("ACKED").acked(true).ackCode(1).ackTime(TIME.plusSeconds(5)).build();
        alarmService.applyDeliveryStatus(m.message().getMessageId(), List.of(delivery));
        AlarmEvent afterAck = alarmRepo.findByAlarmId(highest.getAlarmId()).orElseThrow();
        assertEquals("ACKED", afterAck.getDeliveryStatus());
        assertEquals("ACKED", afterAck.getAckStatus());
        assertEquals(TIME.plusSeconds(5), afterAck.getAckTime());

        AlarmHandleCommand handle = new AlarmHandleCommand();
        handle.setHandled(true);
        handle.setNote("已联系车主处置");
        AlarmDetail detail = alarmAppService.handle(highest.getAlarmId(), handle, "operator1");
        assertEquals(true, detail.getAlarm().getHandled());
        assertNotNull(detail.getAlarm().getHandledTime());
        assertEquals(1, detail.getHandlings().size());
        assertEquals("已联系车主处置", detail.getHandlings().get(0).getNote());
        assertEquals("operator1", detail.getHandlings().get(0).getOperator());
        AlarmEvent handled = alarmRepo.findByAlarmId(highest.getAlarmId()).orElseThrow();
        assertEquals("OPEN", handled.getStatus(), "人工处理不改变报警状态");
        assertEquals(TIME, handled.getOccurredTime());
        assertNull(handled.getClearedTime());
        assertEquals("ACKED", handled.getDeliveryStatus(), "人工处理不改变监管回执");
        assertEquals("ACKED", handled.getAckStatus());
        assertEquals(TIME.plusSeconds(5), handled.getAckTime());
        assertEquals(highest.getBeforeDataJson(), handled.getBeforeDataJson());
        assertEquals(highest.getAfterDataJson(), handled.getAfterDataJson());
        assertEquals(3, handled.getLevel());
        assertTrue(auditRepo.logs.stream().anyMatch(l -> "ALARM_HANDLE".equals(l.getAction())
                && "operator1".equals(l.getOperator())));

        handle.setHandled(false);
        handle.setNote("误报复核");
        AlarmDetail detail2 = alarmAppService.handle(highest.getAlarmId(), handle, "operator2");
        assertEquals(false, detail2.getAlarm().getHandled());
        assertEquals(2, detail2.getHandlings().size());
    }

    @Test
    @DisplayName("下高压 1h 监测窗口：≥1Hz、59m30s~1h 内电池数据覆盖；超窗口关闭")
    void lowVoltageWindow() {
        Instant t0 = TIME;
        ParsedMsg powerDown = message(t0, vehicle2025WithPowerDown(), minParallelVoltage2025(), batteryTemp2025());
        // 2025 5.2.4 无显式下高压字段：不得从 vehicleStatus=0x02/chargingStatus=0x04 猜测；仅显式信号/事件开启
        assertFalse(MonitoringPolicy.isPowerDown(null));
        assertFalse(MonitoringPolicy.isPowerDown(false));
        assertTrue(MonitoringPolicy.isPowerDown(true));
        assertTrue(MonitoringPolicy.hasBatteryVoltageOrTemperature(powerDown.packet()));
        List<MonitoringWindow> noSignalWindows = alarmService.processMonitoring(powerDown.message(), powerDown.packet());
        assertTrue(noSignalWindows.isEmpty());
        assertTrue(alarmRepo.findOpenWindow(VIN2, "LOW_VOLTAGE_1H").isEmpty(), "无显式下高压信号不得开启窗口");
        List<MonitoringWindow> windows = alarmService.processMonitoring(powerDown.message(), powerDown.packet(), true);
        MonitoringWindow opened = alarmRepo.findOpenWindow(VIN2, "LOW_VOLTAGE_1H").orElseThrow();
        assertEquals(t0, opened.getStartTime());
        assertEquals(t0.plusSeconds(3600), opened.getEndTime());
        assertEquals(1000L, opened.getSamplingIntervalMs());
        assertEquals(1, opened.getActualSampleCount());
        assertFalse(opened.getCoverageSatisfied());
        assertNotNull(alarmRepo.samples.get(0).getBatteryDataJson());
        assertNotNull(alarmRepo.samples.get(0).getTemperatureDataJson());
        assertEquals(3600, MonitoringPolicy.LOW_VOLTAGE_WINDOW_SECONDS);
        assertEquals(3570, MonitoringPolicy.LOW_VOLTAGE_REPORT_FROM_OFFSET_SECONDS);

        // 59m30s~1h 内有一条电池数据 -> 覆盖满足
        Instant tFinal = t0.plusSeconds(3590);
        ParsedMsg finalMsg = message(tFinal, vehicle2025WithPowerDown(), minParallelVoltage2025(), batteryTemp2025());
        alarmService.processMonitoring(finalMsg.message(), finalMsg.packet(), true);
        MonitoringWindow updated = alarmRepo.findOpenWindow(VIN2, "LOW_VOLTAGE_1H").orElseThrow();
        assertEquals(2, updated.getActualSampleCount());
        assertTrue(updated.getCoverageSatisfied());
        assertEquals(tFinal, updated.getLastSampleTime());

        // 超过 1h 窗口关闭，不再收集样本
        ParsedMsg afterEnd = message(t0.plusSeconds(3601), vehicle2025WithPowerDown(), minParallelVoltage2025());
        alarmService.processMonitoring(afterEnd.message(), afterEnd.packet(), true);
        assertTrue(alarmRepo.findOpenWindow(VIN2, "LOW_VOLTAGE_1H").isEmpty());
        assertTrue(alarmRepo.windows.stream().anyMatch(w -> "LOW_VOLTAGE_1H".equals(w.getKind()) && "CLOSED".equals(w.getStatus())));
        assertEquals(2, alarmRepo.samples.size());

        assertFalse(MonitoringPolicy.lowVoltageFinalWindowCovered(t0, t0.plusSeconds(3569), true));
        assertTrue(MonitoringPolicy.lowVoltageFinalWindowCovered(t0, t0.plusSeconds(3570), true));
        assertFalse(MonitoringPolicy.lowVoltageFinalWindowCovered(t0, t0.plusSeconds(3601), true));
        assertFalse(MonitoringPolicy.lowVoltageFinalWindowCovered(t0, t0.plusSeconds(3580), false));
    }

    @Test
    @DisplayName("下高压监测中 3/4 级报警：首帧为故障时间点，后 30s 周期、采样 ≤1s")
    void lowVoltageAlarm34Window() {
        Instant t0 = TIME;
        ParsedMsg first = message(t0, vehicle2025WithPowerDown(), minParallelVoltage2025());
        alarmService.processMonitoring(first.message(), first.packet(), true);
        Instant alarmTime = t0.plusSeconds(10);
        ParsedMsg alarmMsg = message(alarmTime, vehicle2025WithPowerDown(), alarm2025(3, 0x2L));
        alarmService.processMonitoring(alarmMsg.message(), alarmMsg.packet(), true);
        MonitoringWindow window = alarmRepo.findOpenWindow(VIN2, "ALARM_3_4_LOW_VOLTAGE").orElseThrow();
        assertEquals(t0, window.getStartTime(), "以终端启动后第一帧作为故障时间点");
        assertEquals(t0.plusSeconds(30), window.getEndTime());
        assertEquals(1000L, window.getSamplingIntervalMs());
        assertEquals(1, window.getActualSampleCount());

        // ≥1s 间隔内下一帧
        ParsedMsg next = message(t0.plusSeconds(11), vehicle2025WithPowerDown(), alarm2025(3, 0x2L));
        alarmService.processMonitoring(next.message(), next.packet(), true);
        MonitoringWindow updated = alarmRepo.findOpenWindow(VIN2, "ALARM_3_4_LOW_VOLTAGE").orElseThrow();
        assertEquals(2, updated.getActualSampleCount());
        assertEquals(1000L, alarmRepo.samples.get(alarmRepo.samples.size() - 1).getIntervalMs());

        // 到达 30s 后关闭
        ParsedMsg end = message(t0.plusSeconds(30), vehicle2025WithPowerDown(), alarm2025(3, 0x2L));
        alarmService.processMonitoring(end.message(), end.packet(), true);
        assertTrue(alarmRepo.findOpenWindow(VIN2, "ALARM_3_4_LOW_VOLTAGE").isEmpty());
        assertTrue(alarmRepo.windows.stream().anyMatch(w -> "ALARM_3_4_LOW_VOLTAGE".equals(w.getKind())
                && "CLOSED".equals(w.getStatus())));
    }

    @Test
    @DisplayName("正常行驶 3/4 级报警：监测窗口覆盖故障前 30s 至解除，采样 ≤1s")
    void normalAlarm34Window() {
        Instant t0 = TIME;
        ParsedMsg pre = message(t0.minusSeconds(20), vehicle2025());
        alarmService.processMonitoring(pre.message(), pre.packet());
        ParsedMsg alarm = message(t0, alarm2025(3, 0x2L));
        alarmService.processMonitoring(alarm.message(), alarm.packet());
        MonitoringWindow window = alarmRepo.findOpenWindow(VIN2, "ALARM_3_4").orElseThrow();
        assertEquals(t0.minusSeconds(30), window.getStartTime(), "故障发生前 30s 开始");
        assertEquals(1000L, window.getSamplingIntervalMs());
        assertEquals(1, window.getActualSampleCount());
        assertTrue(window.getCoverageSatisfied());

        ParsedMsg clear = message(t0.plusSeconds(20), alarmClear2025());
        alarmService.processMonitoring(clear.message(), clear.packet());
        assertTrue(alarmRepo.findOpenWindow(VIN2, "ALARM_3_4").isEmpty());
        MonitoringWindow closed = alarmRepo.windows.stream().filter(w -> "ALARM_3_4".equals(w.getKind())).findFirst().orElseThrow();
        assertEquals("CLOSED", closed.getStatus());
        assertEquals(20, closed.getEndTime().getEpochSecond() - t0.getEpochSecond());
    }

    private byte[] vehicle2025WithPowerDown() {
        return item(0x01, b().u8(0x02).u8(0x04).u8(0x01).u16(0).u32(100000).u16(3000).u16(30000)
                .u8(80).u8(1).u8(0x2E).u16(5000).build());
    }

    @Test
    @DisplayName("报警前 30s 数据按历史时间窗 occurredTime-30s~occurredTime 查询 rsms_message，不取最近一条 derivedJson")
    void beforeWindowQuery() {
        Instant t0 = TIME;
        // 窗口外较早报文（40s 前）不应包含；窗口内（20s 前）应包含；窗口外较晚（+10s，稍后插入）不应包含
        ParsedMsg oldMsg = message(t0.minusSeconds(40), vehicle2025());
        ParsedMsg inWindow = message(t0.minusSeconds(20), vehicle2025());
        ParsedMsg alarmMsg = message(t0, alarm2025(2, 0x2L));
        // 故意把较晚消息（接收时间更早但采样时间更晚）放入仓储模拟“最近一条 derivedJson”
        ParsedMsg later = message(t0.plusSeconds(10), vehicle2025());
        List<AlarmEvent> events = alarmService.processMessage(alarmMsg.message(), alarmMsg.packet(),
                "{\"latest\":\"should-not-be-used\"}");
        AlarmEvent highest = events.stream().filter(a -> "HIGHEST_LEVEL".equals(a.getAlarmType())).findFirst().orElseThrow();
        String before = highest.getBeforeDataJson();
        assertTrue(before.contains(inWindow.message().getMessageId()));
        assertFalse(before.contains(oldMsg.message().getMessageId()), "超出 occurredTime-30s 的报文不得包含");
        assertFalse(before.contains(later.message().getMessageId()), "晚于 occurredTime 的报文不得包含");
        assertFalse(before.contains("should-not-be-used"), "不得取最近一条 derivedJson 覆盖时间窗查询");
    }
}
