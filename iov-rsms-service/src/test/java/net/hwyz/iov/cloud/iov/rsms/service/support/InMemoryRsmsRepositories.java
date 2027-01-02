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
                    .filter(v -> query.getModelCode() == null || (v.getModelCode() != null && query.getModelCode().equalsIgnoreCase(v.getModelCode())))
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
            if (existing != vehicle) {
                // 仅合并配置列（非空列，与真实仓储 UpdateWrapper SET 语义一致），绝不覆盖运行状态列
                if (vehicle.getModelCode() != null) existing.setModelCode(vehicle.getModelCode());
                if (vehicle.getPowerType() != null) existing.setPowerType(vehicle.getPowerType());
                if (vehicle.getTerminalId() != null) existing.setTerminalId(vehicle.getTerminalId());
                if (vehicle.getEnterpriseCode() != null) existing.setEnterpriseCode(vehicle.getEnterpriseCode());
                if (vehicle.getRegionCode() != null) existing.setRegionCode(vehicle.getRegionCode());
                if (vehicle.getProtocolVersion() != null) existing.setProtocolVersion(vehicle.getProtocolVersion());
                if (vehicle.getAccessStatus() != null) existing.setAccessStatus(vehicle.getAccessStatus());
                if (vehicle.getEffectiveFrom() != null) existing.setEffectiveFrom(vehicle.getEffectiveFrom());
                if (vehicle.getEffectiveTo() != null) existing.setEffectiveTo(vehicle.getEffectiveTo());
                if (vehicle.getUpdateTime() != null) existing.setUpdateTime(vehicle.getUpdateTime());
                if (vehicle.getUpdateBy() != null) existing.setUpdateBy(vehicle.getUpdateBy());
            }
            existing.setRowVersion(current + 1);
            vehicle.setRowVersion(current + 1);
            vehicles.put(vehicle.getVin(), existing);
            return 1;
        }

        @Override
        public int updateRuntimeStatus(VehicleAccess vehicle) {
            VehicleAccess existing = vehicles.get(vehicle.getVin());
            if (existing == null || Boolean.TRUE.equals(existing.getDeleted())) return 0;
            if (existing != vehicle) {
                existing.setLastReportStatus(vehicle.getLastReportStatus());
                existing.setLastSamplingTime(vehicle.getLastSamplingTime());
                existing.setLastReceiveTime(vehicle.getLastReceiveTime());
                existing.setLastMessageId(vehicle.getLastMessageId());
                existing.setLastForwardTime(vehicle.getLastForwardTime());
                existing.setLastAckTime(vehicle.getLastAckTime());
                existing.setAbnormalReason(vehicle.getAbnormalReason());
                existing.setUpdateTime(vehicle.getUpdateTime());
            }
            return 1;
        }

        @Override
        public int updateVehicleSessionStatus(String vin, String reportStatus, String abnormalReason,
                                              Instant lastReceiveTime, Instant updateTime) {
            VehicleAccess existing = vin == null ? null : vehicles.get(vin);
            if (existing == null || Boolean.TRUE.equals(existing.getDeleted())) return 0;
            existing.setLastReportStatus(reportStatus);
            existing.setAbnormalReason(abnormalReason);
            if (lastReceiveTime != null) existing.setLastReceiveTime(lastReceiveTime);
            existing.setUpdateTime(updateTime);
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
        /** 可选投递仓储引用：用于 targetId/deliveryStatus 子查询过滤（对应真实仓储 EXISTS 子查询）。 */
        public Delivery deliveryStore;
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
            boolean filterTarget = q.getTargetId() != null && !q.getTargetId().isBlank();
            boolean filterStatus = q.getDeliveryStatus() != null && !q.getDeliveryStatus().isBlank();
            if (filterTarget || filterStatus) {
                if (deliveryStore == null) return false;
                boolean matched = deliveryStore.deliveries.stream()
                        .filter(d -> Objects.equals(d.getMessageId(), m.getMessageId()))
                        .anyMatch(d -> (!filterTarget || q.getTargetId().trim().equals(d.getTargetId()))
                                && (!filterStatus || q.getDeliveryStatus().trim().equalsIgnoreCase(d.getStatus())));
                if (!matched) return false;
            }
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
        public List<GbMessage> listMessagesByReportTimeRange(Instant from, Instant to) {
            return messages.values().stream().filter(m -> {
                if (m.getSamplingTime() != null) {
                    return inRange(m.getSamplingTime(), from, to);
                }
                return m.getReceiveTime() != null && inRange(m.getReceiveTime(), from, to);
            }).collect(Collectors.toList());
        }

        private boolean inRange(Instant value, Instant from, Instant to) {
            if (value == null) return false;
            if (from != null && value.isBefore(from)) return false;
            if (to != null && value.isAfter(to)) return false;
            return true;
        }

        @Override
        public List<GbMessage> listByVinAndTypesAndSamplingRange(String vin, Collection<String> types, Instant start,
                                                                 Instant end) {
            return messages.values().stream().filter(m -> Objects.equals(vin, m.getVin()))
                    .filter(m -> m.getSamplingTime() != null)
                    .filter(m -> types == null || types.isEmpty() || (m.getMessageType() != null && types.contains(m.getMessageType())))
                    .filter(m -> start == null || !m.getSamplingTime().isBefore(start))
                    .filter(m -> end == null || !m.getSamplingTime().isAfter(end))
                    .sorted(Comparator.comparing(GbMessage::getSamplingTime))
                    .collect(Collectors.toList());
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
        public List<MessageAnomaly> listAnomaliesByMessageIds(Collection<String> messageIds) {
            if (messageIds == null || messageIds.isEmpty()) return List.of();
            return anomalies.stream().filter(a -> a.getMessageId() != null && messageIds.contains(a.getMessageId()))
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
        public Optional<AlarmEvent> findById(Long id) {
            if (id == null) return Optional.empty();
            return alarms.stream().filter(a -> id.equals(a.getId())).findFirst();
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
            return alarms.stream().filter(a -> query.getVin() == null || (a.getVin() != null && query.getVin().equalsIgnoreCase(a.getVin())))
                    .filter(a -> query.getLevel() == null || query.getLevel().equals(a.getLevel()))
                    .filter(a -> query.getAlarmType() == null || query.getAlarmType().equalsIgnoreCase(a.getAlarmType()))
                    .filter(a -> query.getDeliveryStatus() == null || query.getDeliveryStatus().equalsIgnoreCase(a.getDeliveryStatus()))
                    .filter(a -> query.getHandled() == null || query.getHandled().equals(a.getHandled()))
                    .filter(a -> query.getOccurStart() == null || (a.getOccurredTime() != null && !a.getOccurredTime().isBefore(query.getOccurStart())))
                    .filter(a -> query.getOccurEnd() == null || (a.getOccurredTime() != null && !a.getOccurredTime().isAfter(query.getOccurEnd())))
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
        public List<MonitoringWindow> listAllWindows() {
            return new ArrayList<>(windows);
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
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public void insert(InspectionReport report) {
            if (report.getId() == null) report.setId(seq.getAndIncrement());
            reports.add(report);
        }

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
        public Optional<InspectionReport> findById(Long id) {
            return reports.stream().filter(r -> !Boolean.TRUE.equals(r.getDeleted())
                    && Objects.equals(id, r.getId())).findFirst();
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

    // ======================= V2 新语义仓储（客户端平台/服务端平台/账号/登录历史/状态/命令/报告子项） =======================

    public static class ServerPlatformRepo implements ServerPlatformRepository {
        public final List<ServerPlatform> platforms = new ArrayList<>();
        public final Map<String, PlatformCredential> credentials = new LinkedHashMap<>();
        private final AtomicLong seq = new AtomicLong(1);

        private boolean match(ServerPlatform p, ServerPlatformQuery q) {
            if (Boolean.FALSE.equals(p.getRowValid())) return false;
            if (q.getType() != null && !q.getType().equals(p.getType())) return false;
            if (q.getEnabled() != null && !q.getEnabled().equals(p.getEnabled())) return false;
            if (q.getAccessStatus() != null && !q.getAccessStatus().equalsIgnoreCase(p.getAccessStatus())) return false;
            if (q.getKeyword() != null && !q.getKeyword().isBlank()) {
                String kw = q.getKeyword().toLowerCase();
                return has(p.getName(), kw) || has(p.getCode(), kw) || has(p.getUrl(), kw);
            }
            return true;
        }

        @Override
        public PageSlice<ServerPlatform> page(ServerPlatformQuery query) {
            List<ServerPlatform> list = list(query);
            return InMemoryRsmsRepositories.page(list, query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<ServerPlatform> list(ServerPlatformQuery query) {
            return platforms.stream().filter(p -> match(p, query)).collect(Collectors.toList());
        }

        @Override
        public List<ServerPlatform> listOptions() {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid()))
                    .collect(Collectors.toList());
        }

        @Override
        public Optional<ServerPlatform> findById(Long id) {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid())
                    && Objects.equals(p.getId(), id)).findFirst();
        }

        @Override
        public Optional<ServerPlatform> findByCode(String code) {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid())
                    && Objects.equals(p.getCode(), code)).findFirst();
        }

        @Override
        public void insert(ServerPlatform platform) {
            if (platform.getId() == null) platform.setId(seq.getAndIncrement());
            if (platform.getRowVersion() == null) platform.setRowVersion(1);
            if (platform.getRowValid() == null) platform.setRowValid(true);
            platforms.add(platform);
        }

        @Override
        public int update(ServerPlatform platform, int expectedRowVersion) {
            Optional<ServerPlatform> opt = findById(platform.getId());
            if (opt.isEmpty()) return 0;
            ServerPlatform existing = opt.get();
            int current = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
            if (current != expectedRowVersion) return 0;
            ServerPlatform copy = new ServerPlatform();
            org.springframework.beans.BeanUtils.copyProperties(platform, copy);
            copy.setRowVersion(current + 1);
            platforms.remove(existing);
            platforms.add(copy);
            org.springframework.beans.BeanUtils.copyProperties(copy, platform);
            return 1;
        }

        @Override
        public int softDelete(Long id, Instant now, String operator) {
            Optional<ServerPlatform> opt = findById(id);
            if (opt.isEmpty()) return 0;
            opt.get().setRowValid(false);
            opt.get().setUpdateTime(now);
            opt.get().setUpdateBy(operator);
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

    public static class ClientPlatformRepo implements ClientPlatformRepository {
        public final List<ClientPlatform> platforms = new ArrayList<>();
        private final AtomicLong seq = new AtomicLong(1);

        private boolean match(ClientPlatform p, ClientPlatformQuery q) {
            if (Boolean.FALSE.equals(p.getRowValid())) return false;
            if (q.getServerPlatformCode() != null && !q.getServerPlatformCode().equals(p.getServerPlatformCode())) return false;
            if (q.getUniqueCode() != null && !has(p.getUniqueCode(), q.getUniqueCode())) return false;
            if (q.getEnable() != null && !q.getEnable().equals(p.getEnable())) return false;
            if (q.getAccessStatus() != null && !q.getAccessStatus().equalsIgnoreCase(p.getAccessStatus())) return false;
            if (q.getKeyword() != null && !q.getKeyword().isBlank()) {
                String kw = q.getKeyword();
                return has(p.getUniqueCode(), kw) || has(p.getHostname(), kw)
                        || has(p.getServerPlatformCode(), kw) || has(p.getDescription(), kw);
            }
            return true;
        }

        @Override
        public PageSlice<ClientPlatform> page(ClientPlatformQuery query) {
            return InMemoryRsmsRepositories.page(list(query), query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<ClientPlatform> list(ClientPlatformQuery query) {
            return platforms.stream().filter(p -> match(p, query)).collect(Collectors.toList());
        }

        @Override
        public List<ClientPlatform> listAll() {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid())).collect(Collectors.toList());
        }

        @Override
        public List<ClientPlatform> listByIds(Collection<Long> ids) {
            if (ids == null) return List.of();
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid()) && ids.contains(p.getId()))
                    .collect(Collectors.toList());
        }

        @Override
        public Optional<ClientPlatform> findById(Long id) {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid())
                    && Objects.equals(p.getId(), id)).findFirst();
        }

        @Override
        public Optional<ClientPlatform> findByServerAndUniqueCode(String serverPlatformCode, String uniqueCode) {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid())
                    && Objects.equals(serverPlatformCode, p.getServerPlatformCode())
                    && Objects.equals(uniqueCode, p.getUniqueCode())).findFirst();
        }

        @Override
        public List<ClientPlatform> listByServerPlatformCode(String serverPlatformCode) {
            return platforms.stream().filter(p -> !Boolean.FALSE.equals(p.getRowValid())
                    && Objects.equals(serverPlatformCode, p.getServerPlatformCode())).collect(Collectors.toList());
        }

        @Override
        public void insert(ClientPlatform platform) {
            if (platform.getId() == null) platform.setId(seq.getAndIncrement());
            if (platform.getRowVersion() == null) platform.setRowVersion(1);
            if (platform.getRowValid() == null) platform.setRowValid(true);
            platforms.add(platform);
        }

        @Override
        public int update(ClientPlatform platform, int expectedRowVersion) {
            Optional<ClientPlatform> opt = findById(platform.getId());
            if (opt.isEmpty()) return 0;
            ClientPlatform existing = opt.get();
            int current = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
            if (current != expectedRowVersion) return 0;
            ClientPlatform copy = new ClientPlatform();
            org.springframework.beans.BeanUtils.copyProperties(platform, copy);
            copy.setRowVersion(current + 1);
            platforms.remove(existing);
            platforms.add(copy);
            org.springframework.beans.BeanUtils.copyProperties(copy, platform);
            return 1;
        }

        @Override
        public int softDelete(Long id, Instant now, String operator) {
            Optional<ClientPlatform> opt = findById(id);
            if (opt.isEmpty()) return 0;
            opt.get().setRowValid(false);
            opt.get().setUpdateTime(now);
            opt.get().setUpdateBy(operator);
            return 1;
        }
    }

    public static class ClientAccount implements ClientPlatformAccountRepository {
        public final List<ClientPlatformAccount> accounts = new ArrayList<>();
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public List<ClientPlatformAccount> listByClientPlatformId(Long clientPlatformId) {
            return accounts.stream().filter(a -> !Boolean.FALSE.equals(a.getRowValid())
                    && Objects.equals(clientPlatformId, a.getClientPlatformId()))
                    .sorted(Comparator.comparing(a -> a.getSort() == null ? 99 : a.getSort()))
                    .collect(Collectors.toList());
        }

        @Override
        public List<ClientPlatformAccount> listEnabledByClientPlatformId(Long clientPlatformId) {
            return listByClientPlatformId(clientPlatformId).stream()
                    .filter(a -> Boolean.TRUE.equals(a.getEnable())).collect(Collectors.toList());
        }

        @Override
        public Optional<ClientPlatformAccount> findById(Long id) {
            return accounts.stream().filter(a -> !Boolean.FALSE.equals(a.getRowValid())
                    && Objects.equals(id, a.getId())).findFirst();
        }

        @Override
        public Optional<ClientPlatformAccount> findByUsername(Long clientPlatformId, String username) {
            return accounts.stream().filter(a -> !Boolean.FALSE.equals(a.getRowValid())
                    && Objects.equals(clientPlatformId, a.getClientPlatformId())
                    && Objects.equals(username, a.getUsername())).findFirst();
        }

        @Override
        public long countByClientPlatformId(Long clientPlatformId) {
            return listByClientPlatformId(clientPlatformId).size();
        }

        @Override
        public void insert(ClientPlatformAccount account) {
            if (account.getId() == null) account.setId(seq.getAndIncrement());
            if (account.getRowVersion() == null) account.setRowVersion(1);
            if (account.getRowValid() == null) account.setRowValid(true);
            accounts.add(account);
        }

        @Override
        public int update(ClientPlatformAccount account, int expectedRowVersion) {
            Optional<ClientPlatformAccount> opt = findById(account.getId());
            if (opt.isEmpty()) return 0;
            ClientPlatformAccount existing = opt.get();
            int current = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
            if (current != expectedRowVersion) return 0;
            ClientPlatformAccount copy = new ClientPlatformAccount();
            org.springframework.beans.BeanUtils.copyProperties(account, copy);
            copy.setRowVersion(current + 1);
            accounts.remove(existing);
            accounts.add(copy);
            org.springframework.beans.BeanUtils.copyProperties(copy, account);
            return 1;
        }

        @Override
        public int softDelete(Long id, Instant now, String operator) {
            Optional<ClientPlatformAccount> opt = findById(id);
            if (opt.isEmpty()) return 0;
            opt.get().setRowValid(false);
            opt.get().setUpdateTime(now);
            opt.get().setUpdateBy(operator);
            return 1;
        }
    }

    public static class ClientLoginHistory implements ClientPlatformLoginHistoryRepository {
        public final List<ClientPlatformLoginHistory> histories = new ArrayList<>();
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public void insert(ClientPlatformLoginHistory history) {
            if (history.getId() == null) history.setId(seq.getAndIncrement());
            histories.add(history);
        }

        @Override
        public PageSlice<ClientPlatformLoginHistory> page(LoginHistoryQuery query) {
            List<ClientPlatformLoginHistory> list = histories.stream()
                    .filter(h -> query.getClientPlatformId() == null
                            || Objects.equals(query.getClientPlatformId(), h.getClientPlatformId()))
                    .sorted(Comparator.comparing(ClientPlatformLoginHistory::getLoginTime,
                            Comparator.nullsLast(Comparator.reverseOrder())))
                    .collect(Collectors.toList());
            return InMemoryRsmsRepositories.page(list, query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<ClientPlatformLoginHistory> listByClientPlatformId(Long clientPlatformId) {
            return histories.stream().filter(h -> Objects.equals(clientPlatformId, h.getClientPlatformId()))
                    .collect(Collectors.toList());
        }

        @Override
        public List<ClientPlatformLoginHistory> listByLoginTimeRange(Instant from, Instant to) {
            return histories.stream().filter(h -> !Boolean.FALSE.equals(h.getRowValid()))
                    .filter(h -> h.getLoginTime() != null)
                    .filter(h -> from == null || !h.getLoginTime().isBefore(from))
                    .filter(h -> to == null || !h.getLoginTime().isAfter(to))
                    .collect(Collectors.toList());
        }

        @Override
        public Optional<ClientPlatformLoginHistory> findLatestByClientPlatformId(Long clientPlatformId) {
            return histories.stream().filter(h -> Objects.equals(clientPlatformId, h.getClientPlatformId()))
                    .max(Comparator.comparing(ClientPlatformLoginHistory::getLoginTime,
                            Comparator.nullsFirst(Comparator.naturalOrder())));
        }

        @Override
        public void update(ClientPlatformLoginHistory history) {
            histories.removeIf(h -> Objects.equals(h.getId(), history.getId()));
            histories.add(history);
        }
    }

    public static class ClientState implements ClientPlatformStateRepository {
        public final Map<Long, ClientPlatformState> states = new LinkedHashMap<>();

        @Override
        public Optional<ClientPlatformState> findByClientPlatformId(Long clientPlatformId) {
            return Optional.ofNullable(states.get(clientPlatformId));
        }

        @Override
        public List<ClientPlatformState> listAll() {
            return new ArrayList<>(states.values());
        }

        @Override
        public void save(ClientPlatformState state) {
            ClientPlatformState existing = states.get(state.getClientPlatformId());
            if (existing == null) {
                if (state.getRowVersion() == null) state.setRowVersion(1);
                states.put(state.getClientPlatformId(), state);
            } else {
                int current = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
                state.setRowVersion(current + 1);
                states.put(state.getClientPlatformId(), state);
            }
        }
    }

    public static class ClientCmd implements ClientPlatformCmdRepository {
        public final List<ClientPlatformCmd> commands = new ArrayList<>();
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public void insert(ClientPlatformCmd cmd) {
            if (cmd.getId() == null) cmd.setId(seq.getAndIncrement());
            if (cmd.getRowVersion() == null) cmd.setRowVersion(1);
            commands.add(cmd);
        }

        @Override
        public void update(ClientPlatformCmd cmd) {
            commands.removeIf(c -> Objects.equals(c.getCommandId(), cmd.getCommandId()));
            commands.add(cmd);
        }

        @Override
        public Optional<ClientPlatformCmd> findById(Long id) {
            return commands.stream().filter(c -> Objects.equals(c.getId(), id)).findFirst();
        }

        @Override
        public Optional<ClientPlatformCmd> findByCommandId(String commandId) {
            return commands.stream().filter(c -> Objects.equals(c.getCommandId(), commandId)).findFirst();
        }

        @Override
        public PageSlice<ClientPlatformCmd> page(CommandQuery query) {
            List<ClientPlatformCmd> list = commands.stream()
                    .filter(c -> query.getClientPlatformId() == null
                            || Objects.equals(query.getClientPlatformId(), c.getClientPlatformId()))
                    .filter(c -> query.getStatus() == null || query.getStatus().equalsIgnoreCase(c.getStatus()))
                    .filter(c -> query.getCmdType() == null || query.getCmdType().equalsIgnoreCase(c.getCmdType()))
                    .collect(Collectors.toList());
            return InMemoryRsmsRepositories.page(list, query.getPageNum(), query.getPageSize());
        }

        @Override
        public List<ClientPlatformCmd> listRecentByClientPlatformId(Long clientPlatformId, int limit) {
            return commands.stream().filter(c -> Objects.equals(clientPlatformId, c.getClientPlatformId()))
                    .limit(Math.max(1, limit)).collect(Collectors.toList());
        }

        @Override
        public List<ClientPlatformCmd> listByStatusAndTypes(String status, List<String> cmdTypes) {
            return commands.stream().filter(c -> Objects.equals(status, c.getStatus()))
                    .filter(c -> cmdTypes == null || cmdTypes.isEmpty() || cmdTypes.contains(c.getCmdType()))
                    .collect(Collectors.toList());
        }

        @Override
        public long countByClientPlatformId(Long clientPlatformId) {
            return commands.stream().filter(c -> Objects.equals(clientPlatformId, c.getClientPlatformId())).count();
        }
    }

    public static class ReportItem implements InspectionReportItemRepository {
        public final List<InspectionReportItem> items = new ArrayList<>();
        private final AtomicLong seq = new AtomicLong(1);

        @Override
        public List<InspectionReportItem> listByReportId(String reportId) {
            return items.stream().filter(i -> !Boolean.FALSE.equals(i.getRowValid())
                    && Objects.equals(reportId, i.getReportId())).collect(Collectors.toList());
        }

        @Override
        public PageSlice<InspectionReportItem> page(ReportItemQuery query) {
            List<InspectionReportItem> list = items.stream().filter(i -> query.getReportId() == null
                    || Objects.equals(query.getReportId(), i.getReportId())).collect(Collectors.toList());
            return InMemoryRsmsRepositories.page(list, query.getPageNum(), query.getPageSize());
        }

        @Override
        public void insert(InspectionReportItem item) {
            if (item.getId() == null) item.setId(seq.getAndIncrement());
            if (item.getRowValid() == null) item.setRowValid(true);
            if (item.getRowVersion() == null) item.setRowVersion(1);
            items.add(item);
        }

        @Override
        public int deleteByReportId(String reportId) {
            int count = 0;
            for (InspectionReportItem item : items) {
                if (Objects.equals(reportId, item.getReportId()) && !Boolean.FALSE.equals(item.getRowValid())) {
                    item.setRowValid(false);
                    count++;
                }
            }
            return count;
        }

        @Override
        public long countByReportId(String reportId) {
            return listByReportId(reportId).size();
        }
    }
}
