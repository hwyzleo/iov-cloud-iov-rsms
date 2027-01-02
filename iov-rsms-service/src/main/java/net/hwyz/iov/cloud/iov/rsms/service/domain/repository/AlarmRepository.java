package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmHandling;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringSample;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.AlarmQuery;

import java.util.List;
import java.util.Optional;

public interface AlarmRepository {
    Optional<AlarmEvent> findByAlarmId(String alarmId);

    Optional<AlarmEvent> findById(Long id);

    Optional<AlarmEvent> findOpenByVinAndTypeAndLevel(String vin, String alarmType, int level);

    List<AlarmEvent> listOpenByVin(String vin);

    void insertAlarm(AlarmEvent alarm);

    void updateAlarm(AlarmEvent alarm);

    PageSlice<AlarmEvent> pageAlarms(AlarmQuery query);

    List<AlarmEvent> listAlarms(AlarmQuery query);

    List<AlarmEvent> listByMessageId(String messageId);

    void insertHandling(AlarmHandling handling);

    List<AlarmHandling> listHandlings(String alarmId);

    Optional<MonitoringWindow> findOpenWindow(String vin, String kind);

    List<MonitoringWindow> listOpenWindows(String vin);

    void insertWindow(MonitoringWindow window);

    void updateWindow(MonitoringWindow window);

    List<MonitoringWindow> listWindowsByVin(String vin);

    /** 查询全部监测窗口（只读，用于报告聚合；调用方按时间范围与 scope 过滤）。 */
    List<MonitoringWindow> listAllWindows();

    void insertSample(MonitoringSample sample);

    List<MonitoringSample> listSamples(String windowId);
}
