package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.RequiredArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.cmd.VehicleCommand;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.VehicleDetail;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.VehicleAccessStatus;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleHistory;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PageSlice;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.PlatformRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.VehicleRepository;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.query.VehicleQuery;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 上报车辆准入与目标关联维护（保留历史/版本切换可追溯/审计）。
 */
@Service
@RequiredArgsConstructor
public class VehicleAppService {

    private static final Set<String> POWER_TYPES = Set.of("PURE_ELECTRIC", "PLUG_IN_HYBRID", "FUEL_CELL", "HYBRID", "OTHER");

    private final VehicleRepository vehicleRepository;
    private final PlatformRepository platformRepository;
    private final CredentialService credentialService;
    private final AuditService auditService;

    public PageSlice<VehicleAccess> list(VehicleQuery query) {
        return vehicleRepository.pageVehicles(query);
    }

    public List<VehicleAccess> listForExport(VehicleQuery query) {
        return vehicleRepository.listVehicles(query);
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
        List<String> targetIds = associations.stream().map(VehicleTarget::getTargetId).collect(Collectors.toList());
        List<PlatformTarget> targets = platformRepository.findPlatformsByIds(targetIds);
        targets.forEach(credentialService::enrich);
        List<VehicleHistory> history = vehicleRepository.listHistory(vin);
        return VehicleDetail.builder().vehicle(vehicle).targets(targets).history(history).build();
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
        List<PlatformTarget> targetList = validateTargets(command.getTargetIds());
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
        List<String> targetIds = targetList.stream().map(PlatformTarget::getTargetId).collect(Collectors.toList());
        saveTargets(vin, targetIds, vehicle, now);
        String snapshot = snapshot(vehicle, targetIds);
        insertHistory(vin, "ACCESS", snapshot, operator, now);
        insertHistory(vin, "TARGET", JsonUtils.toJson(Map.of("targetIds", targetIds)), operator, now);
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
        List<PlatformTarget> targetList = command.getTargetIds() == null ? null : validateTargets(command.getTargetIds());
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
            List<String> newTargetIds = targetList.stream().map(PlatformTarget::getTargetId).collect(Collectors.toList());
            saveTargets(normalizedVin, newTargetIds, existing, Instant.now());
            insertHistory(normalizedVin, "TARGET", JsonUtils.toJson(Map.of("targetIds", newTargetIds)), operator,
                    Instant.now());
            currentTargetIds = newTargetIds;
        }
        insertHistory(normalizedVin, "ACCESS", snapshot(existing, currentTargetIds), operator, Instant.now());
        auditService.success(operator, "VEHICLE_UPDATE", "VEHICLE", normalizedVin, before, existing);
        return detail(normalizedVin);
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

    private void insertHistory(String vin, String type, String snapshotJson, String operator, Instant now) {
        vehicleRepository.insertHistory(VehicleHistory.builder()
                .vin(vin).historyType(type).snapshotJson(snapshotJson).operator(operator)
                .changedAt(now).createTime(now).build());
    }

    private String snapshot(VehicleAccess vehicle, List<String> targetIds) {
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
        map.put("targetIds", targetIds == null ? List.of() : targetIds);
        return JsonUtils.toJson(map);
    }

    private List<PlatformTarget> validateTargets(List<String> targetIds) {
        if (targetIds == null || targetIds.isEmpty()) return List.of();
        Set<String> unique = new LinkedHashSet<>();
        for (String id : targetIds) {
            if (!StringUtils.hasText(id)) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "targetIds 含空值");
            }
            unique.add(id.trim());
        }
        List<PlatformTarget> found = platformRepository.findPlatformsByIds(new ArrayList<>(unique));
        Set<String> foundIds = found.stream().map(PlatformTarget::getTargetId).collect(Collectors.toSet());
        List<String> missing = unique.stream().filter(id -> !foundIds.contains(id)).collect(Collectors.toList());
        if (!missing.isEmpty()) {
            throw new RsmsException(RsmsErrorCode.NOT_FOUND, "目标平台不存在: " + missing);
        }
        return found;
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
