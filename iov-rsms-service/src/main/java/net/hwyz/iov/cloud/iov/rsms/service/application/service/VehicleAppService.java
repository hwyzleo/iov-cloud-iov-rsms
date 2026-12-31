package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleTargetDetail;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.VehicleAccessStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ClientPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.ServerPlatform;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ClientPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.MessageRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.ServerPlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.ServerPlatformQuery;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 上报车辆准入、客户端平台实例目标关联、RS-C04 最新状态/轨迹/能源查询（保留历史/版本切换可追溯/审计）。
 */
@Service
@RequiredArgsConstructor
public class VehicleAppService {

    private static final Set<String> POWER_TYPES = Set.of("PURE_ELECTRIC", "PLUG_IN_HYBRID", "FUEL_CELL", "HYBRID", "OTHER");
    private static final List<String> REALTIME_TYPES = List.of("REALTIME", "RESEND");

    private final VehicleRepository vehicleRepository;
    private final ClientPlatformRepository clientPlatformRepository;
    private final ServerPlatformRepository serverPlatformRepository;
    private final MessageRepository messageRepository;
    private final VehicleSessionService vehicleSessionService;
    private final AuditService auditService;

    public PageSlice<VehicleAccess> list(VehicleQuery query) {
        return vehicleRepository.pageVehicles(query);
    }

    public List<VehicleAccess> export(VehicleQuery query, String operator) {
        List<VehicleAccess> records = vehicleRepository.listVehicles(query);
        Map<String, Object> audit = new LinkedHashMap<>();
        audit.put("filter", query);
        audit.put("count", records.size());
        auditService.success(operator, "VEHICLE_EXPORT", "VEHICLE", null, null, audit);
        return records;
    }

    public VehicleDetail detail(String vin) {
        VehicleAccess vehicle = vehicleRepository.findByVin(vin)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "车辆不存在: " + vin));
        List<VehicleTarget> associations = vehicleRepository.listTargetsByVin(vin);
        List<VehicleTargetDetail> targets = buildTargetDetails(associations);
        List<VehicleHistory> history = vehicleRepository.listHistory(vin);
        return VehicleDetail.builder().vehicle(vehicle).targets(targets).history(history)
                .session(vehicleSessionService.get(vin)).build();
    }

    public List<VehicleHistory> history(String vin) {
        vehicleRepository.findByVin(vin)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "车辆不存在: " + vin));
        return vehicleRepository.listHistory(vin);
    }

    public VehicleDetail create(VehicleCommand command, String operator) {
        validateCommand(command, true);
        String vin = command.getVin().trim().toUpperCase(Locale.ROOT);
        if (vehicleRepository.findByVin(vin).isPresent()) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "车辆已存在: " + vin);
        }
        Instant now = Instant.now();
        List<String> targetIds = validateTargets(resolveRequestedClientIds(command));
        String protocolVersion = parseProtocolVersion(command.getProtocolVersion(), "2025");
        String accessStatus = parseAccessStatus(command.getAccessStatus(), "PENDING");
        VehicleAccess vehicle = VehicleAccess.builder()
                .vin(vin)
                .modelCode(trimToNull(command.getModelCode()))
                .powerType(normalizePowerType(command.getPowerType()))
                .terminalId(trimToNull(command.getTerminalId()))
                .enterpriseCode(trimToNull(command.getEnterpriseCode()))
                .regionCode(trimToNull(command.getRegionCode()))
                .protocolVersion(protocolVersion)
                .accessStatus(accessStatus)
                .effectiveFrom(command.getEffectiveFrom())
                .effectiveTo(command.getEffectiveTo())
                .lastReportStatus("NEVER")
                .rowVersion(1)
                .deleted(false)
                .createTime(now)
                .updateTime(now)
                .createBy(operator)
                .updateBy(operator)
                .build();
        vehicleRepository.insertVehicle(vehicle);
        saveTargets(vin, targetIds, vehicle, now);
        String snapshot = snapshot(vehicle, targetIds);
        insertHistory(vin, "ACCESS", snapshot, operator, now);
        insertHistory(vin, "TARGET", JsonUtils.toJson(Map.of("clientPlatformIds", targetIds, "targetIds", targetIds)),
                operator, now);
        auditService.success(operator, "VEHICLE_CREATE", "VEHICLE", vin, null, vehicle);
        return detail(vin);
    }

    public VehicleDetail update(String vin, VehicleCommand command, String operator) {
        validateCommand(command, false);
        String normalizedVin = vin.trim().toUpperCase(Locale.ROOT);
        VehicleAccess existing = vehicleRepository.findByVin(normalizedVin)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "车辆不存在: " + vin));
        int expectedVersion = existing.getRowVersion() == null ? 1 : existing.getRowVersion();
        if (command.getRowVersion() != null && !command.getRowVersion().equals(expectedVersion)) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "车辆准入版本冲突");
        }
        VehicleAccess before = copy(existing);
        List<String> requested = resolveRequestedClientIds(command);
        List<String> targetList = requested == null ? null : validateTargets(requested);
        if (command.getModelCode() != null) existing.setModelCode(trimToNull(command.getModelCode()));
        if (command.getPowerType() != null) existing.setPowerType(normalizePowerType(command.getPowerType()));
        if (command.getTerminalId() != null) existing.setTerminalId(trimToNull(command.getTerminalId()));
        if (command.getEnterpriseCode() != null) existing.setEnterpriseCode(trimToNull(command.getEnterpriseCode()));
        if (command.getRegionCode() != null) existing.setRegionCode(trimToNull(command.getRegionCode()));
        if (command.getProtocolVersion() != null) {
            existing.setProtocolVersion(parseProtocolVersion(command.getProtocolVersion(), existing.getProtocolVersion()));
        }
        if (command.getAccessStatus() != null) {
            existing.setAccessStatus(parseAccessStatus(command.getAccessStatus(), existing.getAccessStatus()));
        }
        if (command.getEffectiveFrom() != null) existing.setEffectiveFrom(command.getEffectiveFrom());
        if (command.getEffectiveTo() != null) existing.setEffectiveTo(command.getEffectiveTo());
        existing.setUpdateTime(Instant.now());
        existing.setUpdateBy(operator);
        int updated = vehicleRepository.updateVehicle(existing, expectedVersion);
        if (updated == 0) {
            throw new RsmsException(RsmsErrorCode.CONFLICT, "车辆准入已被并发修改");
        }
        existing.setRowVersion(expectedVersion + 1);
        List<String> currentTargetIds = vehicleRepository.listTargetsByVin(normalizedVin).stream()
                .map(VehicleTarget::getTargetId).collect(Collectors.toList());
        if (targetList != null) {
            saveTargets(normalizedVin, targetList, existing, Instant.now());
            insertHistory(normalizedVin, "TARGET",
                    JsonUtils.toJson(Map.of("clientPlatformIds", targetList, "targetIds", targetList)), operator,
                    Instant.now());
            currentTargetIds = targetList;
        }
        insertHistory(normalizedVin, "ACCESS", snapshot(existing, currentTargetIds), operator, Instant.now());
        auditService.success(operator, "VEHICLE_UPDATE", "VEHICLE", normalizedVin, before, existing);
        return detail(normalizedVin);
    }

    // ---------------- RS-C04 状态/轨迹/能源 ----------------

    public Map<String, Object> latestState(String vin) {
        requireVehicle(vin);
        List<GbMessage> messages = messageRepository.listByVinAndTypesAndSamplingRange(vin, REALTIME_TYPES, null, null);
        GbMessage latest = messages.stream()
                .filter(m -> m.getSamplingTime() != null)
                .filter(m -> !"INVALID".equalsIgnoreCase(m.getValidationStatus()))
                // 不按接收顺序覆盖较新状态：严格按采样时间选择最新；同采样时间取较早接收的那一条
                .min(Comparator.comparing(GbMessage::getSamplingTime, Comparator.reverseOrder())
                        .thenComparing(GbMessage::getReceiveTime, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(GbMessage::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .orElse(null);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("vin", vin);
        if (latest == null) {
            result.put("found", false);
            result.put("samplingTime", null);
            result.put("protocolVersion", null);
            result.put("rawFields", Map.of());
            result.put("derivedFields", Map.of());
            return result;
        }
        result.put("found", true);
        result.put("messageId", latest.getMessageId());
        result.put("messageType", latest.getMessageType());
        result.put("protocolVersion", latest.getProtocolVersion());
        result.put("samplingTime", latest.getSamplingTime());
        result.put("receiveTime", latest.getReceiveTime());
        result.put("validationStatus", latest.getValidationStatus());
        result.put("rawFields", JsonUtils.parseObject(latest.getRawFieldsJson()));
        result.put("derivedFields", JsonUtils.parseObject(latest.getDerivedFieldsJson()));
        result.put("parsedFields", JsonUtils.parseObject(latest.getParsedJson()));
        result.put("rawVsDerived", JsonUtils.parseObject(latest.getRawVsDerivedJson()));
        result.put("traceId", latest.getTraceId());
        return result;
    }

    public List<Map<String, Object>> trajectory(String vin, Instant startTime, Instant endTime) {
        requireVehicle(vin);
        validateRange(startTime, endTime);
        List<GbMessage> messages = messageRepository.listByVinAndTypesAndSamplingRange(vin, REALTIME_TYPES,
                startTime, endTime);
        List<Map<String, Object>> result = new ArrayList<>();
        for (GbMessage m : messages) {
            Map<String, Object> row = baseDataRow(m);
            Map<String, Object> derived = asMap(JsonUtils.parseObject(m.getDerivedFieldsJson()));
            Map<String, Object> raw = asMap(JsonUtils.parseObject(m.getRawFieldsJson()));
            Map<String, Object> position = new LinkedHashMap<>();
            copyPrefixed(derived, "POSITION.", position);
            if (position.isEmpty()) {
                copyPrefixed(derived, "车辆位置数据.", position);
            }
            if (position.isEmpty()) {
                for (String key : List.of("longitude", "latitude", "coordinateSystem", "positioningStatus")) {
                    if (derived.containsKey(key)) position.put(key, derived.get(key));
                }
            }
            row.put("position", position);
            row.put("longitude", findValue(position, raw, derived, "longitude"));
            row.put("latitude", findValue(position, raw, derived, "latitude"));
            row.put("coordinateSystem", findValue(position, raw, derived, "coordinateSystem"));
            result.add(row);
        }
        result.sort(Comparator.comparing(m -> (Instant) ((Map<?, ?>) m).get("samplingTime"),
                Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    public List<Map<String, Object>> energy(String vin, Instant startTime, Instant endTime) {
        requireVehicle(vin);
        validateRange(startTime, endTime);
        List<GbMessage> messages = messageRepository.listByVinAndTypesAndSamplingRange(vin, REALTIME_TYPES,
                startTime, endTime);
        List<Map<String, Object>> result = new ArrayList<>();
        for (GbMessage m : messages) {
            Map<String, Object> row = baseDataRow(m);
            Map<String, Object> derived = asMap(JsonUtils.parseObject(m.getDerivedFieldsJson()));
            Map<String, Object> raw = asMap(JsonUtils.parseObject(m.getRawFieldsJson()));
            Map<String, Object> energy = new LinkedHashMap<>();
            for (String key : List.of("totalVoltage", "totalCurrent", "soc", "dcdcStatus", "insulationResistance")) {
                if (derived.containsKey(key)) energy.put(key, derived.get(key));
            }
            copyPrefixed(derived, "BATTERY_MIN_PARALLEL_VOLTAGE.", energy);
            copyPrefixed(derived, "BATTERY_TEMPERATURE.", energy);
            copyPrefixed(derived, "ENERGY_STORAGE_VOLTAGE.", energy);
            copyPrefixed(derived, "ENERGY_STORAGE_TEMPERATURE.", energy);
            row.put("energy", energy);
            row.put("totalVoltage", findValue(energy, raw, derived, "totalVoltage"));
            row.put("totalCurrent", findValue(energy, raw, derived, "totalCurrent"));
            row.put("soc", findValue(energy, raw, derived, "soc"));
            result.add(row);
        }
        result.sort(Comparator.comparing(m -> (Instant) ((Map<?, ?>) m).get("samplingTime"),
                Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private Map<String, Object> baseDataRow(GbMessage m) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("messageId", m.getMessageId());
        row.put("vin", m.getVin());
        row.put("protocolVersion", m.getProtocolVersion());
        row.put("messageType", m.getMessageType());
        row.put("samplingTime", m.getSamplingTime());
        row.put("receiveTime", m.getReceiveTime());
        row.put("validationStatus", m.getValidationStatus());
        row.put("rawFields", JsonUtils.parseObject(m.getRawFieldsJson()));
        row.put("derivedFields", JsonUtils.parseObject(m.getDerivedFieldsJson()));
        row.put("rawVsDerived", JsonUtils.parseObject(m.getRawVsDerivedJson()));
        row.put("rawPayloadHex", m.getRawHex());
        row.put("traceId", m.getTraceId());
        return row;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : new LinkedHashMap<>();
    }

    private void copyPrefixed(Map<String, Object> source, String prefix, Map<String, Object> target) {
        source.forEach((k, v) -> {
            if (k != null && k.startsWith(prefix)) {
                target.put(k.substring(prefix.length()), v);
            }
        });
    }

    private Object findValue(Map<String, Object> primary, Map<String, Object> raw, Map<String, Object> derived,
                             String key) {
        if (primary.containsKey(key)) return primary.get(key);
        if (derived.containsKey(key)) return derived.get(key);
        if (raw.containsKey(key)) return raw.get(key);
        for (Map<String, Object> map : List.of(derived, raw)) {
            for (Map.Entry<String, Object> e : map.entrySet()) {
                if (e.getKey() != null && e.getKey().endsWith("." + key)) return e.getValue();
            }
        }
        return null;
    }

    private void requireVehicle(String vin) {
        vehicleRepository.findByVin(vin.trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.NOT_FOUND, "车辆不存在: " + vin));
    }

    private void validateRange(Instant start, Instant end) {
        if (start != null && end != null && start.isAfter(end)) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "startTime 不能晚于 endTime");
        }
    }

    // ---------------- target helpers ----------------

    private List<String> resolveRequestedClientIds(VehicleCommand command) {
        if (command.getClientPlatformIds() != null) return command.getClientPlatformIds();
        return command.getTargetIds();
    }

    private List<String> validateTargets(List<String> targetIds) {
        if (targetIds == null) return null;
        if (targetIds.isEmpty()) return List.of();
        Set<Long> ids = new LinkedHashSet<>();
        for (String id : targetIds) {
            if (!StringUtils.hasText(id)) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "clientPlatformIds 含空值");
            }
            try {
                ids.add(Long.parseLong(id.trim()));
            } catch (NumberFormatException e) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT,
                        "clientPlatformIds 必须为客户端平台实例 numeric id: " + id);
            }
        }
        List<ClientPlatform> found = clientPlatformRepository.listByIds(ids);
        Set<Long> foundIds = found.stream().map(ClientPlatform::getId).collect(Collectors.toSet());
        List<Long> missing = ids.stream().filter(id -> !foundIds.contains(id)).collect(Collectors.toList());
        if (!missing.isEmpty()) {
            throw new RsmsException(RsmsErrorCode.NOT_FOUND, "客户端平台实例不存在: " + missing);
        }
        return ids.stream().map(String::valueOf).collect(Collectors.toList());
    }

    private void saveTargets(String vin, List<String> targetIds, VehicleAccess vehicle, Instant now) {
        for (String targetId : targetIds) {
            VehicleTarget target = VehicleTarget.builder()
                    .vin(vin)
                    .targetId(targetId)
                    .active(true)
                    .protocolVersion(vehicle.getProtocolVersion())
                    .accessStatus(vehicle.getAccessStatus())
                    .effectiveFrom(vehicle.getEffectiveFrom())
                    .effectiveTo(vehicle.getEffectiveTo())
                    .createTime(now)
                    .updateTime(now)
                    .build();
            vehicleRepository.upsertTarget(target);
        }
        vehicleRepository.deactivateTargetsNotIn(vin, targetIds, now);
    }

    private List<VehicleTargetDetail> buildTargetDetails(List<VehicleTarget> associations) {
        List<VehicleTargetDetail> result = new ArrayList<>();
        if (associations == null || associations.isEmpty()) return result;
        List<Long> ids = new ArrayList<>();
        for (VehicleTarget vt : associations) {
            try {
                ids.add(Long.parseLong(vt.getTargetId()));
            } catch (RuntimeException ignored) {
                // 兼容旧 target_id 记录：无法解析时仍展示 targetId
            }
        }
        Map<Long, ClientPlatform> clients = clientPlatformRepository.listByIds(ids).stream()
                .collect(Collectors.toMap(ClientPlatform::getId, c -> c, (a, b) -> a));
        Map<String, ServerPlatform> servers = serverPlatformRepository.list(new ServerPlatformQuery()).stream()
                .collect(Collectors.toMap(ServerPlatform::getCode, s -> s, (a, b) -> a));
        for (VehicleTarget vt : associations) {
            Long clientId = null;
            try {
                clientId = Long.parseLong(vt.getTargetId());
            } catch (RuntimeException ignored) {
                // legacy
            }
            ClientPlatform client = clientId == null ? null : clients.get(clientId);
            ServerPlatform server = client == null ? null : servers.get(client.getServerPlatformCode());
            result.add(VehicleTargetDetail.builder()
                    .clientPlatformId(clientId)
                    .clientPlatformCode(client == null ? null : client.getUniqueCode())
                    .uniqueCode(client == null ? null : client.getUniqueCode())
                    .serverPlatformCode(client == null ? null : client.getServerPlatformCode())
                    .serverPlatformName(server == null ? null : server.getName())
                    .protocolVersion(server != null ? server.getProtocol() : vt.getProtocolVersion())
                    .accessStatus(StringUtils.hasText(vt.getAccessStatus()) ? vt.getAccessStatus()
                            : (client == null ? null : client.getAccessStatus()))
                    .active(vt.getActive())
                    .enabled(client == null ? null : client.getEnable())
                    .effectiveFrom(vt.getEffectiveFrom())
                    .effectiveTo(vt.getEffectiveTo())
                    .targetId(vt.getTargetId())
                    .build());
        }
        return result;
    }

    private void insertHistory(String vin, String type, String snapshotJson, String operator, Instant now) {
        vehicleRepository.insertHistory(VehicleHistory.builder()
                .vin(vin).historyType(type).snapshotJson(snapshotJson).operator(operator)
                .changedAt(now).createTime(now).build());
    }

    private String snapshot(VehicleAccess vehicle, List<String> clientPlatformIds) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("vin", vehicle.getVin());
        map.put("modelCode", vehicle.getModelCode());
        map.put("powerType", vehicle.getPowerType());
        map.put("terminalId", vehicle.getTerminalId());
        map.put("enterpriseCode", vehicle.getEnterpriseCode());
        map.put("regionCode", vehicle.getRegionCode());
        map.put("protocolVersion", vehicle.getProtocolVersion());
        map.put("accessStatus", vehicle.getAccessStatus());
        map.put("effectiveFrom", vehicle.getEffectiveFrom());
        map.put("effectiveTo", vehicle.getEffectiveTo());
        map.put("clientPlatformIds", clientPlatformIds == null ? List.of() : clientPlatformIds);
        map.put("targetIds", clientPlatformIds == null ? List.of() : clientPlatformIds);
        return JsonUtils.toJson(map);
    }

    private void validateCommand(VehicleCommand command, boolean create) {
        if (command == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "请求体不能为空");
        }
        if (create) {
            if (!StringUtils.hasText(command.getVin())) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "vin 不能为空");
            }
            String vin = command.getVin().trim();
            if (vin.length() != 17) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "vin 必须为 17 位");
            }
        }
        if (command.getProtocolVersion() != null) parseProtocolVersion(command.getProtocolVersion(), "2025");
        if (command.getAccessStatus() != null) parseAccessStatus(command.getAccessStatus(), "PENDING");
        if (command.getPowerType() != null) normalizePowerType(command.getPowerType());
        if (command.getEffectiveFrom() != null && command.getEffectiveTo() != null
                && command.getEffectiveFrom().isAfter(command.getEffectiveTo())) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "effectiveFrom 不能晚于 effectiveTo");
        }
    }

    private String parseProtocolVersion(String value, String defaultValue) {
        if (!StringUtils.hasText(value)) return defaultValue;
        return ProtocolVersion.fromCode(value)
                .orElseThrow(() -> new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                        "协议版本不支持: " + value)).getCode();
    }

    private String parseAccessStatus(String value, String defaultValue) {
        if (!StringUtils.hasText(value)) return defaultValue;
        try {
            return VehicleAccessStatus.valueOf(value.trim().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "accessStatus 非法: " + value);
        }
    }

    private String normalizePowerType(String value) {
        if (!StringUtils.hasText(value)) return null;
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!POWER_TYPES.contains(normalized)) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "powerType 非法: " + value);
        }
        return normalized;
    }

    private VehicleAccess copy(VehicleAccess source) {
        VehicleAccess target = new VehicleAccess();
        BeanUtils.copyProperties(source, target);
        return target;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
