package net.hwyz.iov.cloud.iov.rsms.service.domain.service;

import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.GbMessage;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.PlatformTarget;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleTarget;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 路由规则：按车辆准入/车辆范围/车辆-目标关联/消息映射/协议版本/启停/准入状态选出目标。
 */
@Component
public class RoutingService {

    public List<PlatformTarget> selectTargets(GbMessage message, VehicleAccess vehicle,
                                              List<VehicleTarget> vehicleTargets,
                                              List<PlatformTarget> candidates) {
        List<PlatformTarget> selected = new ArrayList<>();
        if (message == null || vehicle == null || candidates == null) {
            return selected;
        }
        if (!"APPROVED".equalsIgnoreCase(vehicle.getAccessStatus())) {
            return selected;
        }
        Instant at = message.getSamplingTime() != null ? message.getSamplingTime() : message.getReceiveTime();
        if (!effective(vehicle.getEffectiveFrom(), vehicle.getEffectiveTo(), at)) {
            return selected;
        }
        List<VehicleTarget> associations = vehicleTargets == null ? List.of() : vehicleTargets;
        for (PlatformTarget target : candidates) {
            if (target == null || !Boolean.TRUE.equals(target.getEnabled())) continue;
            if (!"APPROVED".equalsIgnoreCase(target.getAccessStatus())) continue;
            if (!StringUtils.hasText(target.getProtocolVersion())
                    || !target.getProtocolVersion().equalsIgnoreCase(message.getProtocolVersion())) continue;
            if (!associationAllows(target, associations, at)) continue;
            if (!scopeMatches(target.getVehicleScope(), vehicle)) continue;
            if (!mappingMatches(target.getMessageMapping(), message)) continue;
            selected.add(target);
        }
        selected.sort(Comparator.comparing(PlatformTarget::getTargetId, Comparator.nullsLast(String::compareTo)));
        return selected;
    }

    private boolean associationAllows(PlatformTarget target, List<VehicleTarget> associations, Instant at) {
        if (associations.isEmpty()) {
            return true;
        }
        for (VehicleTarget vt : associations) {
            if (vt == null || !Boolean.TRUE.equals(vt.getActive())) continue;
            if (!target.getTargetId().equals(vt.getTargetId())) continue;
            if (StringUtils.hasText(vt.getAccessStatus()) && !"APPROVED".equalsIgnoreCase(vt.getAccessStatus())) {
                continue;
            }
            if (!effective(vt.getEffectiveFrom(), vt.getEffectiveTo(), at)) continue;
            return true;
        }
        return false;
    }

    private boolean effective(Instant from, Instant to, Instant at) {
        if (from != null && at != null && at.isBefore(from)) return false;
        if (to != null && at != null && at.isAfter(to)) return false;
        return true;
    }

    @SuppressWarnings("unchecked")
    public boolean scopeMatches(String vehicleScope, VehicleAccess vehicle) {
        if (!StringUtils.hasText(vehicleScope)) return true;
        String trimmed = vehicleScope.trim();
        if ("ALL".equalsIgnoreCase(trimmed)) return true;
        Object parsed = JsonUtils.parseObject(trimmed);
        if (parsed == null) return false;
        if (parsed instanceof Map<?, ?> rawMap) {
            Map<String, Object> map = (Map<String, Object>) rawMap;
            if ("ALL".equalsIgnoreCase(String.valueOf(map.get("mode")))) return true;
            Collection<Object> selectors = new ArrayList<>();
            addList(selectors, map.get("vins"));
            addList(selectors, map.get("regions"));
            addList(selectors, map.get("regionCodes"));
            addList(selectors, map.get("enterprises"));
            addList(selectors, map.get("enterpriseCodes"));
            if (selectors.isEmpty()) return true;
            return contains(selectors, vehicle.getVin()) || contains(selectors, vehicle.getRegionCode())
                    || contains(selectors, vehicle.getEnterpriseCode());
        }
        if (parsed instanceof Collection<?> col) {
            return contains(col, vehicle.getVin()) || contains(col, vehicle.getRegionCode())
                    || contains(col, vehicle.getEnterpriseCode());
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public boolean mappingMatches(String messageMapping, GbMessage message) {
        if (!StringUtils.hasText(messageMapping)) return true;
        String trimmed = messageMapping.trim();
        if ("ALL".equalsIgnoreCase(trimmed)) return true;
        Object parsed = JsonUtils.parseObject(trimmed);
        if (parsed == null) return false;
        String type = message.getMessageType();
        int commandFlag = message.getCommandFlag() == null ? -1 : message.getCommandFlag();
        if (parsed instanceof Collection<?> col) {
            if (col.isEmpty()) return false;
            return contains(col, type) || contains(col, String.valueOf(commandFlag))
                    || contains(col, String.format("0x%02x", commandFlag));
        }
        if (parsed instanceof Map<?, ?> rawMap) {
            Map<String, Object> map = (Map<String, Object>) rawMap;
            boolean hasRestriction = false;
            if (map.get("messageTypes") instanceof Collection<?> types) {
                hasRestriction = true;
                if (!(contains(types, type) || contains(types, "ALL"))) return false;
            }
            if (map.get("commandFlags") instanceof Collection<?> flags) {
                hasRestriction = true;
                if (!(contains(flags, String.valueOf(commandFlag))
                        || contains(flags, String.format("0x%02x", commandFlag)))) return false;
            }
            if (map.get("excludeMessageTypes") instanceof Collection<?> excluded) {
                if (contains(excluded, type)) return false;
            }
            if (type != null && map.containsKey(type)) {
                hasRestriction = true;
                if (!asBool(map.get(type))) return false;
            }
            String flagKey = String.valueOf(commandFlag);
            String hexKey = String.format("0x%02x", commandFlag);
            if (map.containsKey(flagKey) || map.containsKey(hexKey)) {
                hasRestriction = true;
                Object v = map.containsKey(flagKey) ? map.get(flagKey) : map.get(hexKey);
                if (!asBool(v)) return false;
            }
            // 其他平台扩展映射键（adapter/simulate*/ack*）不构成消息类型限制
            return true;
        }
        return true;
    }

    private boolean asBool(Object value) {
        if (value instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private void addList(Collection<Object> target, Object value) {
        if (value instanceof Collection<?> col) {
            target.addAll(col);
        } else if (value instanceof String s && !s.isBlank()) {
            for (String part : s.split(",")) {
                if (!part.isBlank()) target.add(part.trim());
            }
        }
    }

    private boolean contains(Collection<?> collection, String value) {
        if (value == null) return false;
        for (Object item : collection) {
            if (item != null && value.equalsIgnoreCase(String.valueOf(item))) {
                return true;
            }
        }
        return false;
    }
}
