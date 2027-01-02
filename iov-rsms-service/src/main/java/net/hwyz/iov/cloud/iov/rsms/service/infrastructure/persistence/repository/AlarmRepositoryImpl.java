package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmEvent;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.AlarmHandling;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringSample;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.MonitoringWindow;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.AlarmRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.AlarmQuery;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.AlarmEventMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.AlarmHandlingMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.MonitoringSampleMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.MonitoringWindowMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.AlarmEventPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.AlarmHandlingPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.MonitoringSamplePo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.MonitoringWindowPo;
import org.springframework.stereotype.Repository;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Repository
@RequiredArgsConstructor
public class AlarmRepositoryImpl implements AlarmRepository {

    private final AlarmEventMapper alarmMapper;
    private final AlarmHandlingMapper handlingMapper;
    private final MonitoringWindowMapper windowMapper;
    private final MonitoringSampleMapper sampleMapper;

    @Override
    public Optional<AlarmEvent> findByAlarmId(String alarmId) {
        return Optional.ofNullable(alarmMapper.selectOne(new QueryWrapper<AlarmEventPo>().eq("alarm_id", alarmId)))
                .map(this::toDomain);
    }

    @Override
    public Optional<AlarmEvent> findById(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(alarmMapper.selectById(id)).map(this::toDomain);
    }

    @Override
    public Optional<AlarmEvent> findOpenByVinAndTypeAndLevel(String vin, String alarmType, int level) {
        return Optional.ofNullable(alarmMapper.selectOne(new QueryWrapper<AlarmEventPo>()
                        .eq("vin", vin).eq("alarm_type", alarmType).eq("level", level)
                        .eq("status", "OPEN").orderByDesc("occurred_time").last("LIMIT 1")))
                .map(this::toDomain);
    }

    @Override
    public List<AlarmEvent> listOpenByVin(String vin) {
        return alarmMapper.selectList(new QueryWrapper<AlarmEventPo>()
                        .eq("vin", vin).eq("status", "OPEN")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public void insertAlarm(AlarmEvent alarm) {
        AlarmEventPo po = PoConverter.copy(alarm, AlarmEventPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getHandled() == null) po.setHandled(false);
        alarmMapper.insert(po);
    }

    @Override
    public void updateAlarm(AlarmEvent alarm) {
        AlarmEventPo po = PoConverter.copy(alarm, AlarmEventPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        alarmMapper.update(po, new UpdateWrapper<AlarmEventPo>().eq("alarm_id", alarm.getAlarmId()));
    }

    @Override
    public PageSlice<AlarmEvent> pageAlarms(AlarmQuery query) {
        QueryWrapper<AlarmEventPo> wrapper = conditions(query);
        long total = alarmMapper.selectCount(wrapper);
        int pageNum = query.getPageNum() == null || query.getPageNum() < 1 ? 1 : query.getPageNum();
        int pageSize = query.getPageSize() == null || query.getPageSize() < 1 ? 20 : Math.min(query.getPageSize(), 200);
        wrapper.orderByDesc("occurred_time").orderByDesc("id")
                .last("LIMIT " + ((long) (pageNum - 1) * pageSize) + "," + pageSize);
        List<AlarmEvent> records = alarmMapper.selectList(wrapper).stream()
                .map(this::toDomain).collect(Collectors.toList());
        return new PageSlice<>(records, total);
    }

    @Override
    public List<AlarmEvent> listAlarms(AlarmQuery query) {
        return alarmMapper.selectList(conditions(query).orderByDesc("occurred_time").orderByDesc("id")).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public List<AlarmEvent> listByMessageId(String messageId) {
        return alarmMapper.selectList(new QueryWrapper<AlarmEventPo>()
                        .and(w -> w.eq("message_id", messageId).or().like("related_message_ids", messageId))).stream()
                .map(this::toDomain).collect(Collectors.toList());
    }

    @Override
    public void insertHandling(AlarmHandling handling) {
        AlarmHandlingPo po = PoConverter.copy(handling, AlarmHandlingPo::new);
        if (po.getCreateTime() == null) po.setCreateTime(Instant.now());
        handlingMapper.insert(po);
    }

    @Override
    public List<AlarmHandling> listHandlings(String alarmId) {
        return handlingMapper.selectList(new QueryWrapper<AlarmHandlingPo>()
                        .eq("alarm_id", alarmId).orderByAsc("handle_time").orderByAsc("id")).stream()
                .map(po -> PoConverter.copy(po, AlarmHandling::new)).collect(Collectors.toList());
    }

    @Override
    public Optional<MonitoringWindow> findOpenWindow(String vin, String kind) {
        return Optional.ofNullable(windowMapper.selectOne(new QueryWrapper<MonitoringWindowPo>()
                        .eq("vin", vin).eq("kind", kind).eq("status", "OPEN")
                        .orderByDesc("start_time").last("LIMIT 1")))
                .map(po -> PoConverter.copy(po, MonitoringWindow::new));
    }

    @Override
    public List<MonitoringWindow> listOpenWindows(String vin) {
        return windowMapper.selectList(new QueryWrapper<MonitoringWindowPo>()
                        .eq("vin", vin).eq("status", "OPEN")).stream()
                .map(po -> PoConverter.copy(po, MonitoringWindow::new)).collect(Collectors.toList());
    }

    @Override
    public void insertWindow(MonitoringWindow window) {
        MonitoringWindowPo po = PoConverter.copy(window, MonitoringWindowPo::new);
        Instant now = Instant.now();
        if (po.getCreateTime() == null) po.setCreateTime(now);
        if (po.getUpdateTime() == null) po.setUpdateTime(now);
        if (po.getStatus() == null) po.setStatus("OPEN");
        if (po.getActualSampleCount() == null) po.setActualSampleCount(0);
        if (po.getCoverageSatisfied() == null) po.setCoverageSatisfied(false);
        windowMapper.insert(po);
    }

    @Override
    public void updateWindow(MonitoringWindow window) {
        MonitoringWindowPo po = PoConverter.copy(window, MonitoringWindowPo::new);
        po.setId(null);
        if (po.getUpdateTime() == null) po.setUpdateTime(Instant.now());
        windowMapper.update(po, new UpdateWrapper<MonitoringWindowPo>().eq("window_id", window.getWindowId()));
    }

    @Override
    public List<MonitoringWindow> listWindowsByVin(String vin) {
        return windowMapper.selectList(new QueryWrapper<MonitoringWindowPo>()
                        .eq("vin", vin).orderByDesc("start_time")).stream()
                .map(po -> PoConverter.copy(po, MonitoringWindow::new)).collect(Collectors.toList());
    }

    @Override
    public List<MonitoringWindow> listAllWindows() {
        return windowMapper.selectList(new QueryWrapper<>()).stream()
                .map(po -> PoConverter.copy(po, MonitoringWindow::new)).collect(Collectors.toList());
    }

    @Override
    public void insertSample(MonitoringSample sample) {
        MonitoringSamplePo po = PoConverter.copy(sample, MonitoringSamplePo::new);
        if (po.getCreateTime() == null) po.setCreateTime(Instant.now());
        sampleMapper.insert(po);
    }

    @Override
    public List<MonitoringSample> listSamples(String windowId) {
        return sampleMapper.selectList(new QueryWrapper<MonitoringSamplePo>()
                        .eq("window_id", windowId).orderByAsc("sampling_time")).stream()
                .map(po -> PoConverter.copy(po, MonitoringSample::new)).collect(Collectors.toList());
    }

    private AlarmEvent toDomain(AlarmEventPo po) {
        return PoConverter.copy(po, AlarmEvent::new);
    }

    private QueryWrapper<AlarmEventPo> conditions(AlarmQuery query) {
        QueryWrapper<AlarmEventPo> wrapper = new QueryWrapper<>();
        if (StringUtils.hasText(query.getVin())) wrapper.eq("vin", query.getVin().trim());
        if (query.getLevel() != null) wrapper.eq("level", query.getLevel());
        if (StringUtils.hasText(query.getAlarmType())) wrapper.eq("alarm_type", query.getAlarmType().trim());
        if (query.getOccurStart() != null) wrapper.ge("occurred_time", query.getOccurStart());
        if (query.getOccurEnd() != null) wrapper.le("occurred_time", query.getOccurEnd());
        if (query.getClearStart() != null) wrapper.ge("cleared_time", query.getClearStart());
        if (query.getClearEnd() != null) wrapper.le("cleared_time", query.getClearEnd());
        if (StringUtils.hasText(query.getDeliveryStatus())) wrapper.eq("delivery_status", query.getDeliveryStatus().trim());
        if (query.getHandled() != null) wrapper.eq("handled", query.getHandled() ? 1 : 0);
        return wrapper;
    }
}
