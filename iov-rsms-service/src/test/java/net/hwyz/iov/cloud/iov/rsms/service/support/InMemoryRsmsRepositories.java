package net.hwyz.iov.cloud.iov.rsms.service.support;

import net.hwyz.iov.cloud.iov.rsms.service.domain.model.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.*;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.*;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * 纯内存仓储实现（测试用，不依赖 MySQL/Spring）。
 */
public final class InMemoryRsmsRepositories {

    private InMemoryRsmsRepositories() {
    }

    private static <T> PageSlice<T> page(List<T> all, Integer pageNum, Integer pageSize) {
        int pn = pageNum == null || pageNum < 1 ? 1 : pageNum;
        int ps = pageSize == null || pageSize < 1 ? 20 : Math.min(pageSize, 200);
        int from = Math.min((pn - 1) * ps, all.size());
        int to = Math.min(from + ps, all.size());
        return new PageSlice<>(new ArrayList<>(all.subList(from, to)), all.size());
    }

    private static boolean has(String value, String filter) {
        return filter == null || filter.isBlank() || (value != null && value.toLowerCase().contains(filter.toLowerCase()));
    }

    public static class Platform implements PlatformRepository {
        public final List<PlatformTarget> targets = new ArrayList<>();
        public final Map<String, PlatformCredential> credentials = new LinkedHashMap<>();
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public PageSlice<PlatformTarget> pagePlatforms(PlatformQuery query) {
            return page(listPlatforms(query), query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<PlatformTarget> listPlatforms(PlatformQuery query) {
            return targets.stream().filter(t -> match(t, query)).collect(Collectors.toList());
        }

        private boolean match(PlatformTarget t, PlatformQuery q) {
            if (Boolean.TRUE.equals(t.getDeleted())) return false;
            if (q.getRole() != null && !q.getRole().equalsIgnoreCase(t.getPlatformRole())) return false;
            if (q.getPlatformType() != null && !q.getPlatformType().equalsIgnoreCase(t.getPlatformType())) return false;
            if (q.getRegionCode() != null && !q.getRegionCode().equals(t.getRegionCode())) return false;
            if (q.getEnabled() != null && !q.getEnabled().equals(t.getEnabled())) return false;
            if (q.getAccessStatus() != null && !q.getAccessStatus().equalsIgnoreCase(t.getAccessStatus())) return false;
            if (q.getKeyword() != null && !q.getKeyword().isBlank()) {
                String kw = q.getKeyword().toLowerCase();
                return (t.getName() != null && t.getName().toLowerCase().contains(kw))
                        || (t.getCode() != null && t.getCode().toLowerCase().contains(kw));
            }
            return true;
        }

        @Override
        public Optional<PlatformTarget> findPlatformById(String targetId) {
            return targets.stream().filter(t -> !Boolean.TRUE.equals(t.getDeleted())
                    && Objects.equals(t.getTargetId(), targetId)).findFirst();
        }

        @Override
        public Optional<PlatformTarget> findPlatformByCode(String role, String code) {
            return targets.stream().filter(t -> !Boolean.TRUE.equals(t.getDeleted())
                    && Objects.equals(t.getPlatformRole(), role) && Objects.equals(t.getCode(), code)).findFirst();
        }

        @Override
        public List<PlatformTarget> findPlatformsByIds(Collection<String> targetIds) {
            if (targetIds == null) return List.of();
            return targets.stream().filter(t -> !Boolean.TRUE.equals(t.getDeleted())
                    && targetIds.contains(t.getTargetId())).collect(Collectors.toList());
        }

        @Override
        public List<PlatformTarget> listAllPlatforms() {
            return targets.stream().filter(t -> !Boolean.TRUE.equals(t.getDeleted())).collect(Collectors.toList());
        }

        @Override
        public void insertPlatform(PlatformTarget target) {
            if (target.getId() == null) target.setId(seq.getAndIncrement());
            targets.add(target);
        }

        @Override
        public int updatePlatform(PlatformTarget target, int expectedRowVersion) {
            Optional<PlatformTarget> existingOpt = findPlatformById(target.getTargetId());
            if (existingOpt.isEmpty()) return 0;
            PlatformTarget existing = existingOpt.get();
            int current = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
            if (current != expectedRowVersion) return 0;
            PlatformTarget copy = copy(target);
            copy.setId(existing.getId());
            copy.setRowVersion(current + 1);
            targets.remove(existing);
            targets.add(copy);
            // 同步调用方对象
            copyInto(copy, target);
            return 1;
        }

        private void copyInto(PlatformTarget src, PlatformTarget dst) {
            org.springframework.beans.BeanUtils.copyProperties(src, dst);
        }

        private PlatformTarget copy(PlatformTarget src) {
            PlatformTarget t = new PlatformTarget();
            org.springframework.beans.BeanUtils.copyProperties(src, t);
            return t;
        }

        @Override
        public int softDeletePlatform(String targetId, Instant now, String operator) {
            Optional<PlatformTarget> existing = findPlatformById(targetId);
            if (existing.isEmpty()) return 0;
            existing.get().setDeleted(true);
            existing.get().setUpdateTime(now);
            existing.get().setUpdateBy(operator);
            return 1;
        }

        @Override
        public Optional<PlatformCredential> findCredentialByRef(String credentialRef) {
            return Optional.ofNullable(credentials.get(credentialRef));
        }

        @Override
        public void saveCredential(PlatformCredential credential) {
            credentials.put(credential.getCredentialRef(), credential);
        }
    }

    public static class Vehicle implements VehicleRepository {
        public final Map<String, VehicleAccess> vehicles = new LinkedHashMap<>();
        public final List<VehicleTarget> targets = new ArrayList<>();
        public final List<VehicleHistory> histories = new ArrayList<>();

        @Override
        public PageSlice<VehicleAccess> pageVehicles(VehicleQuery query) {
            return page(listVehicles(query), query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<VehicleAccess> listVehicles(VehicleQuery query) {
            return vehicles.values().stream().filter(v -> !Boolean.TRUE.equals(v.getDeleted()))
                    .filter(v -> has(v.getVin(), query.getVin()))
                    .filter(v -> query.getModelCode() == null || query.getModelCode().equals(v.getModelCode()))
                    .filter(v -> query.getTerminalId() == null || query.getTerminalId().equals(v.getTerminalId()))
                    .filter(v -> query.getRegionCode() == null || query.getRegionCode().equals(v.getRegionCode()))
                    .filter(v -> query.getAccessStatus() == null || query.getAccessStatus().equalsIgnoreCase(v.getAccessStatus()))
                    .filter(v -> query.getReportStatus() == null || query.getReportStatus().equalsIgnoreCase(v.getLastReportStatus()))
                    .collect(Collectors.toList());
        }

        @Override
        public Optional<VehicleAccess> findByVin(String vin) {
            return Optional.ofNullable(vehicles.get(vin));
        }

        @Override
        public void insertVehicle(VehicleAccess vehicle) {
            vehicles.put(vehicle.getVin(), vehicle);
        }

        @Override
        public int updateVehicle(VehicleAccess vehicle, int expectedRowVersion) {
            VehicleAccess existing = vehicles.get(vehicle.getVin());
            if (existing == null) return 0;
            int current = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
            if (current != expectedRowVersion) return 0;
            vehicle.setRowVersion(current + 1);
            vehicles.put(vehicle.getVin(), vehicle);
            return 1;
        }

        @Override
        public List<VehicleTarget> listTargetsByVin(String vin) {
            return targets.stream().filter(t -> vin.equals(t.getVin()) && Boolean.TRUE.equals(t.getActive()))
                    .collect(Collectors.toList());
        }

        @Override
        public List<VehicleTarget> listAllActiveVehicleTargets() {
            return targets.stream().filter(t -> Boolean.TRUE.equals(t.getActive())).collect(Collectors.toList());
        }

        @Override
        public void upsertTarget(VehicleTarget target) {
            targets.removeIf(t -> t.getVin().equals(target.getVin()) && t.getTargetId().equals(target.getTargetId()));
            targets.add(target);
        }

        @Override
        public void deactivateTargetsNotIn(String vin, List<String> keepTargetIds, Instant now) {
            for (VehicleTarget t : targets) {
                if (vin.equals(t.getVin()) && (keepTargetIds == null || !keepTargetIds.contains(t.getTargetId()))) {
                    t.setActive(false);
                    t.setUpdateTime(now);
                }
            }
        }

        @Override
        public void insertHistory(VehicleHistory history) {
            histories.add(history);
        }

        @Override
        public List<VehicleHistory> listHistory(String vin) {
            return histories.stream().filter(h -> vin.equals(h.getVin())).collect(Collectors.toList());
        }
    }

    public static class Message implements MessageRepository {
        public final Map<String, GbMessage> messages = new LinkedHashMap<>();
        public final List<MessageAnomaly> anomalies = new ArrayList<>();
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public Optional<GbMessage> findByMessageId(String messageId) {
            return Optional.ofNullable(messages.get(messageId));
        }

        @Override
        public Optional<GbMessage> findByIdOrMessageId(String id) {
            GbMessage byId = messages.get(id);
            if (byId != null) return Optional.of(byId);
            return messages.values().stream().filter(m -> id.equals(String.valueOf(m.getId()))).findFirst();
        }

        @Override
        public Optional<GbMessage> findByDedupKey(String dedupKey) {
            return messages.values().stream().filter(m -> dedupKey.equals(m.getDedupKey())).findFirst();
        }

        @Override
        public Optional<GbMessage> findLatestByVinAndType(String vin, String messageType) {
            return messages.values().stream()
                    .filter(m -> Objects.equals(vin, m.getVin()) && Objects.equals(messageType, m.getMessageType()))
                    .filter(m -> m.getSamplingTime() != null)
                    .max(Comparator.comparing(GbMessage::getSamplingTime).thenComparing(GbMessage::getId,
                            Comparator.nullsFirst(Long::compareTo)));
        }

        public void insertMessage(GbMessage message) {
            if (message.getId() == null) message.setId(seq.getAndIncrement());
            messages.put(message.getMessageId(), message);
        }

        @Override
        public void updateMessage(GbMessage message) {
            messages.put(message.getMessageId(), message);
        }

        @Override
        public PageSlice<GbMessage> pageMessages(MessageQuery query) {
            return page(listMessages(query), query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<GbMessage> listMessages(MessageQuery query) {
            return messages.values().stream().filter(m -> filter(m, query)).collect(Collectors.toList());
        }

        private boolean filter(GbMessage m, MessageQuery q) {
            if (q.getVin() != null && !has(m.getVin(), q.getVin())) return false;
            if (q.getMessageType() != null && !q.getMessageType().equalsIgnoreCase(m.getMessageType())) return false;
            if (q.getProtocolVersion() != null && !q.getProtocolVersion().equals(m.getProtocolVersion())) return false;
            if (q.getSamplingTimeStart() != null && (m.getSamplingTime() == null || m.getSamplingTime().isBefore(q.getSamplingTimeStart()))) return false;
            if (q.getSamplingTimeEnd() != null && (m.getSamplingTime() == null || m.getSamplingTime().isAfter(q.getSamplingTimeEnd()))) return false;
            if (q.getErrorCode() != null && !q.getErrorCode().equals(m.getErrorCode())) return false;
            if (q.getKeyword() != null && !q.getKeyword().isBlank()) return has(m.getVin(), q.getKeyword()) || has(m.getMessageId(), q.getKeyword());
            return true;
        }

        @Override
        public List<GbMessage> listByVinAndSamplingRange(String vin, Instant start, Instant end) {
            return messages.values().stream().filter(m -> vin.equals(m.getVin()))
                    .filter(m -> m.getSamplingTime() != null)
                    .filter(m -> start == null || !m.getSamplingTime().isBefore(start))
                    .filter(m -> end == null || !m.getSamplingTime().isAfter(end))
                    .sorted(Comparator.comparing(GbMessage::getSamplingTime)).collect(Collectors.toList());
        }

        @Override
        public List<GbMessage> listByIds(List<String> messageIds) {
            if (messageIds == null) return List.of();
            return messageIds.stream().map(messages::get).filter(Objects::nonNull).collect(Collectors.toList());
        }

        @Override
        public void insertAnomaly(MessageAnomaly anomaly) {
            anomalies.add(anomaly);
        }

        @Override
        public List<MessageAnomaly> listAnomaliesByMessageId(String messageId) {
            return anomalies.stream().filter(a -> messageId != null && messageId.equals(a.getMessageId()))
                    .collect(Collectors.toList());
        }

        @Override
        public long countAnomalies() { return anomalies.size(); }

        @Override
        public long countMessages() { return messages.size(); }
    }

    public static class Delivery implements DeliveryRepository {
        public final List<TargetDelivery> deliveries = new ArrayList<>();

        @Override
        public Optional<TargetDelivery> findByDeliveryId(String deliveryId) {
            return deliveries.stream().filter(d -> deliveryId.equals(d.getDeliveryId())).findFirst();
        }

        @Override
        public Optional<TargetDelivery> findByDeliveryKey(String deliveryKey) {
            return deliveries.stream().filter(d -> deliveryKey.equals(d.getDeliveryKey())).findFirst();
        }

        @Override
        public void insert(TargetDelivery delivery) {
            deliveries.add(delivery);
        }

        @Override
        public void update(TargetDelivery delivery) {
            deliveries.removeIf(d -> d.getDeliveryId().equals(delivery.getDeliveryId()));
            deliveries.add(delivery);
        }

        @Override
        public List<TargetDelivery> listByMessageId(String messageId) {
            return deliveries.stream().filter(d -> Objects.equals(messageId, d.getMessageId())).collect(Collectors.toList());
        }

        @Override
        public List<TargetDelivery> listByResendTaskId(String resendTaskId) {
            return deliveries.stream().filter(d -> Objects.equals(resendTaskId, d.getResendTaskId())).collect(Collectors.toList());
        }

        @Override
        public List<TargetDelivery> listByMessageIds(Collection<String> messageIds) {
            return deliveries.stream().filter(d -> messageIds != null && messageIds.contains(d.getMessageId())).collect(Collectors.toList());
        }

        @Override
        public List<TargetDelivery> listDueRetries(Instant now, int limit) {
            return deliveries.stream().filter(d -> List.of("PENDING", "FAILED", "UNKNOWN").contains(d.getStatus()))
                    .filter(d -> d.getNextRetryTime() == null || !d.getNextRetryTime().isAfter(now))
                    .limit(Math.max(1, limit)).collect(Collectors.toList());
        }

        @Override
        public long countByStatusIn(Collection<String> statuses) {
            return deliveries.stream().filter(d -> statuses != null && statuses.contains(d.getStatus())).count();
        }

        @Override
        public long countByStatus(String status) {
            return deliveries.stream().filter(d -> status.equals(d.getStatus())).count();
        }

        @Override
        public long countAll() { return deliveries.size(); }
    }

    public static class Resend implements ResendRepository {
        public final List<ResendTask> tasks = new ArrayList<>();
        public final List<ResendTaskItem> items = new ArrayList<>();

        @Override
        public void insertTask(ResendTask task) { tasks.add(task); }

        @Override
        public void updateTask(ResendTask task) {
            tasks.removeIf(t -> t.getTaskId().equals(task.getTaskId()));
            tasks.add(task);
        }

        @Override
        public Optional<ResendTask> findByTaskId(String taskId) {
            return tasks.stream().filter(t -> taskId.equals(t.getTaskId())).findFirst();
        }

        @Override
        public PageSlice<ResendTask> pageTasks(ResendTaskQuery query) {
            List<ResendTask> filtered = tasks.stream()
                    .filter(t -> query.getVin() == null || query.getVin().equals(t.getVin()))
                    .filter(t -> query.getStatus() == null || query.getStatus().equalsIgnoreCase(t.getStatus()))
                    .filter(t -> query.getTargetId() == null || items.stream().anyMatch(i ->
                            t.getTaskId().equals(i.getTaskId()) && query.getTargetId().equals(i.getTargetId())))
                    .collect(Collectors.toList());
            return page(filtered, query.getPageNum(), query.getPageSize());
        }

        @Override
        public void insertItem(ResendTaskItem item) {
            item.setId((long) items.size() + 1);
            items.add(item);
        }

        @Override
        public void updateItem(ResendTaskItem item) {
            items.removeIf(i -> Objects.equals(i.getId(), item.getId()));
            items.add(item);
        }

        @Override
        public List<ResendTaskItem> listItemsByTaskId(String taskId) {
            return items.stream().filter(i -> taskId.equals(i.getTaskId())).collect(Collectors.toList());
        }

        @Override
        public List<ResendTaskItem> listItemsByMessageId(String messageId) {
            return items.stream().filter(i -> messageId.equals(i.getMessageId())).collect(Collectors.toList());
        }

        @Override
        public List<ResendTask> listAllTasks() { return new ArrayList<>(tasks); }

        @Override
        public long countByStatus(String status) {
            return tasks.stream().filter(t -> status.equals(t.getStatus())).count();
        }
    }

    public static class Alarm implements AlarmRepository {
        public final List<AlarmEvent> alarms = new ArrayList<>();
        public final List<AlarmHandling> handlings = new ArrayList<>();
        public final List<MonitoringWindow> windows = new ArrayList<>();
        public final List<MonitoringSample> samples = new ArrayList<>();

        @Override
        public Optional<AlarmEvent> findByAlarmId(String alarmId) {
            return alarms.stream().filter(a -> alarmId.equals(a.getAlarmId())).findFirst();
        }

        @Override
        public Optional<AlarmEvent> findOpenByVinAndTypeAndLevel(String vin, String alarmType, int level) {
            return alarms.stream().filter(a -> vin.equals(a.getVin()) && alarmType.equals(a.getAlarmType())
                    && Objects.equals(a.getLevel(), level) && "OPEN".equals(a.getStatus())).findFirst();
        }

        @Override
        public List<AlarmEvent> listOpenByVin(String vin) {
            return alarms.stream().filter(a -> vin.equals(a.getVin()) && "OPEN".equals(a.getStatus())).collect(Collectors.toList());
        }

        @Override
        public void insertAlarm(AlarmEvent alarm) {
            alarm.setId((long) alarms.size() + 1);
            alarms.add(alarm);
        }

        @Override
        public void updateAlarm(AlarmEvent alarm) {
            alarms.removeIf(a -> a.getAlarmId().equals(alarm.getAlarmId()));
            alarms.add(alarm);
        }

        @Override
        public PageSlice<AlarmEvent> pageAlarms(AlarmQuery query) {
            return page(listAlarms(query), query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<AlarmEvent> listAlarms(AlarmQuery query) {
            return alarms.stream().filter(a -> query.getVin() == null || query.getVin().equals(a.getVin()))
                    .filter(a -> query.getLevel() == null || query.getLevel().equals(a.getLevel()))
                    .filter(a -> query.getAlarmType() == null || query.getAlarmType().equalsIgnoreCase(a.getAlarmType()))
                    .filter(a -> query.getDeliveryStatus() == null || query.getDeliveryStatus().equalsIgnoreCase(a.getDeliveryStatus()))
                    .filter(a -> query.getHandled() == null || query.getHandled().equals(a.getHandled()))
                    .filter(a -> query.getOccurStart() == null || !a.getOccurredTime().isBefore(query.getOccurStart()))
                    .filter(a -> query.getOccurEnd() == null || !a.getOccurredTime().isAfter(query.getOccurEnd()))
                    .collect(Collectors.toList());
        }

        @Override
        public List<AlarmEvent> listByMessageId(String messageId) {
            return alarms.stream().filter(a -> messageId.equals(a.getMessageId())
                    || (a.getRelatedMessageIds() != null && a.getRelatedMessageIds().contains(messageId)))
                    .collect(Collectors.toList());
        }

        @Override
        public void insertHandling(AlarmHandling handling) { handlings.add(handling); }

        @Override
        public List<AlarmHandling> listHandlings(String alarmId) {
            return handlings.stream().filter(h -> alarmId.equals(h.getAlarmId())).collect(Collectors.toList());
        }

        @Override
        public Optional<MonitoringWindow> findOpenWindow(String vin, String kind) {
            return windows.stream().filter(w -> vin.equals(w.getVin()) && kind.equals(w.getKind())
                    && "OPEN".equals(w.getStatus())).findFirst();
        }

        @Override
        public List<MonitoringWindow> listOpenWindows(String vin) {
            return windows.stream().filter(w -> vin.equals(w.getVin()) && "OPEN".equals(w.getStatus())).collect(Collectors.toList());
        }

        @Override
        public void insertWindow(MonitoringWindow window) {
            window.setId((long) windows.size() + 1);
            windows.add(window);
        }

        @Override
        public void updateWindow(MonitoringWindow window) {
            windows.removeIf(w -> w.getWindowId().equals(window.getWindowId()));
            windows.add(window);
        }

        @Override
        public List<MonitoringWindow> listWindowsByVin(String vin) {
            return windows.stream().filter(w -> vin.equals(w.getVin())).collect(Collectors.toList());
        }

        @Override
        public void insertSample(MonitoringSample sample) { samples.add(sample); }

        @Override
        public List<MonitoringSample> listSamples(String windowId) {
            return samples.stream().filter(s -> windowId.equals(s.getWindowId())).collect(Collectors.toList());
        }
    }

    public static class Report implements ReportRepository {
        public final List<InspectionReport> reports = new ArrayList<>();

        @Override
        public void insert(InspectionReport report) { reports.add(report); }

        @Override
        public void update(InspectionReport report) {
            reports.removeIf(r -> r.getReportId().equals(report.getReportId()));
            reports.add(report);
        }

        @Override
        public int softDelete(String reportId, Instant now, String operator) {
            Optional<InspectionReport> r = findById(reportId);
            if (r.isEmpty()) return 0;
            r.get().setDeleted(true);
            r.get().setUpdateTime(now);
            r.get().setUpdateBy(operator);
            return 1;
        }

        @Override
        public Optional<InspectionReport> findById(String reportId) {
            return reports.stream().filter(r -> !Boolean.TRUE.equals(r.getDeleted()) && reportId.equals(r.getReportId())).findFirst();
        }

        @Override
        public PageSlice<InspectionReport> page(ReportQuery query) {
            return InMemoryRsmsRepositories.page(list(query), query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<InspectionReport> list(ReportQuery query) {
            return reports.stream().filter(r -> !Boolean.TRUE.equals(r.getDeleted()))
                    .filter(r -> query.getStandardVersion() == null || query.getStandardVersion().equals(r.getStandardVersion()))
                    .filter(r -> query.getReportType() == null || query.getReportType().equalsIgnoreCase(r.getReportType()))
                    .filter(r -> query.getResult() == null || query.getResult().equals(r.getResult()))
                    .filter(r -> query.getModelCode() == null || query.getModelCode().equals(r.getModelCode()))
                    .filter(r -> has(r.getTestObject(), query.getTestObject()))
                    .collect(Collectors.toList());
        }
    }

    public static class Audit implements AuditRepository {
        public final List<AuditLog> logs = new ArrayList<>();

        @Override
        public void insert(AuditLog log) { logs.add(log); }

        @Override
        public List<AuditLog> listRecent(int limit) {
            return logs.stream().limit(limit).collect(Collectors.toList());
        }

        @Override
        public List<AuditLog> listByObject(String objectType, String objectId) {
            return logs.stream().filter(l -> Objects.equals(objectType, l.getObjectType())
                    && Objects.equals(objectId, l.getObjectId())).collect(Collectors.toList());
        }
    }
}
