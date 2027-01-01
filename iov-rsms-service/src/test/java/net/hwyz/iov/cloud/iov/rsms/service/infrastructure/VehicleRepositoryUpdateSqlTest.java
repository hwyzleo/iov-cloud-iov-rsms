package net.hwyz.iov.cloud.iov.rsms.service.infrastructure;

import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.VehicleAccess;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.VehicleAccessMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.VehicleHistoryMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper.VehicleTargetMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.VehicleAccessPo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.repository.VehicleRepositoryImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@DisplayName("车辆仓储 SQL 语义：运行状态更新不碰配置列/row_version，配置更新不碰运行状态列")
class VehicleRepositoryUpdateSqlTest {

    private static final String VIN2 = "LVGBY23E3LG000002";

    private VehicleAccessMapper accessMapper;
    private VehicleRepositoryImpl repository;
    private Object lastEntity;
    private UpdateWrapper<VehicleAccessPo> lastWrapper;
    private int updateReturn;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        accessMapper = mock(VehicleAccessMapper.class);
        repository = new VehicleRepositoryImpl(accessMapper, mock(VehicleTargetMapper.class),
                mock(VehicleHistoryMapper.class));
        lastEntity = "UNSET";
        lastWrapper = null;
        updateReturn = 1;
        when(accessMapper.update(nullable(VehicleAccessPo.class), any())).thenAnswer(invocation -> {
            lastEntity = invocation.getArgument(0);
            lastWrapper = (UpdateWrapper<VehicleAccessPo>) invocation.getArgument(1);
            return updateReturn;
        });
    }

    private Set<String> setColumns(UpdateWrapper<VehicleAccessPo> wrapper) {
        String sqlSet = wrapper.getSqlSet();
        assertNotNull(sqlSet, "UpdateWrapper SET 片段不能为空");
        return Arrays.stream(sqlSet.split(","))
                .map(part -> part.substring(0, part.indexOf('=')).trim())
                .collect(Collectors.toSet());
    }

    @Test
    @DisplayName("updateRuntimeStatus：SET 仅运行状态列（含 abnormal_reason/update_time），无 row_version/配置列，WHERE 无 row_version")
    void updateRuntimeStatusSqlOnlyRuntimeColumns() {
        Instant t = Instant.parse("2025-06-01T04:00:00Z");
        VehicleAccess vehicle = VehicleAccess.builder()
                .vin(VIN2).rowVersion(10367)
                .modelCode("MODEL_A").regionCode("310000").accessStatus("APPROVED")
                .lastReportStatus("ONLINE")
                .lastSamplingTime(t.minusSeconds(5))
                .lastReceiveTime(t)
                .lastMessageId("MSG_1")
                .lastForwardTime(t.minusSeconds(1))
                .lastAckTime(t.minusSeconds(2))
                .abnormalReason(null)
                .updateTime(t)
                .build();

        int updated = repository.updateRuntimeStatus(vehicle);

        assertEquals(1, updated);
        assertNull(lastEntity, "应使用 UpdateWrapper set 列更新，而不是整行 PO 更新");
        assertNotNull(lastWrapper);
        assertEquals(Set.of("last_report_status", "last_sampling_time", "last_receive_time", "last_message_id",
                        "last_forward_time", "last_ack_time", "abnormal_reason", "update_time"),
                setColumns(lastWrapper));
        String where = lastWrapper.getSqlSegment().toLowerCase();
        assertTrue(where.contains("vin"), "WHERE 应包含 vin: " + where);
        assertTrue(where.contains("deleted"), "WHERE 应包含 deleted=0: " + where);
        assertFalse(where.contains("row_version"), "WHERE 不应包含 row_version: " + where);
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(VIN2));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(0));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(null), "abnormal_reason 应可被置为 NULL");
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(t));
    }

    @Test
    @DisplayName("updateVehicleSessionStatus：非空 lastReceiveTime 时 SET 恰为 4 列，null 时仅 3 列；均无 row_version/配置列")
    void sessionStatusSqlOnlySessionColumns() {
        Instant t = Instant.parse("2025-06-01T04:00:00Z");

        int updated = repository.updateVehicleSessionStatus(VIN2, "ONLINE", null, t, t);

        assertEquals(1, updated);
        assertNull(lastEntity);
        assertEquals(Set.of("last_report_status", "abnormal_reason", "last_receive_time", "update_time"),
                setColumns(lastWrapper));
        String where = lastWrapper.getSqlSegment().toLowerCase();
        assertTrue(where.contains("vin"));
        assertTrue(where.contains("deleted"));
        assertFalse(where.contains("row_version"));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue("ONLINE"));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(t));

        // lastReceiveTime 为 null（onFailure）时不更新 last_receive_time
        updated = repository.updateVehicleSessionStatus(VIN2, "ABNORMAL", "INVALID_BCC", null, t.plusSeconds(1));
        assertEquals(1, updated);
        assertEquals(Set.of("last_report_status", "abnormal_reason", "update_time"), setColumns(lastWrapper));
        where = lastWrapper.getSqlSegment().toLowerCase();
        assertFalse(where.contains("row_version"));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue("ABNORMAL"));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue("INVALID_BCC"));

        // 不存在的车辆返回 0 行，不抛异常
        updateReturn = 0;
        assertEquals(0, repository.updateVehicleSessionStatus("LVGBY23E3LG000099", "ONLINE", null, null, t));
    }

    @Test
    @DisplayName("updateVehicle：SET 仅配置列 + row_version=expected+1 + update_time/update_by，无运行状态列；WHERE 含 row_version 与 deleted")
    void configUpdateSqlOnlyConfigColumnsWithOptimisticLock() {
        Instant t = Instant.parse("2025-06-01T04:00:00Z");
        VehicleAccess vehicle = VehicleAccess.builder()
                .vin(VIN2).rowVersion(10367)
                .modelCode("MODEL_NEW").powerType("PURE_ELECTRIC").terminalId("TERM2")
                .enterpriseCode("ENT2").regionCode("310100").protocolVersion("2025")
                .accessStatus("APPROVED").effectiveFrom(t.minusSeconds(3600)).effectiveTo(t.plusSeconds(3600))
                .lastReportStatus("ONLINE").lastSamplingTime(t).lastReceiveTime(t)
                .lastMessageId("MSG_1").lastForwardTime(t).lastAckTime(t).abnormalReason("SHOULD_NOT_WRITE")
                .createTime(t.minusSeconds(7200)).createBy("creator")
                .updateTime(t).updateBy("editor").deleted(false)
                .build();

        int updated = repository.updateVehicle(vehicle, 10367);

        assertEquals(1, updated);
        assertNull(lastEntity, "配置更新也应使用 UpdateWrapper，避免整行覆盖运行状态列");
        assertEquals(Set.of("model_code", "power_type", "terminal_id", "enterprise_code", "region_code",
                        "protocol_version", "access_status", "effective_from", "effective_to",
                        "row_version", "update_time", "update_by"),
                setColumns(lastWrapper));
        assertFalse(setColumns(lastWrapper).contains("last_report_status"));
        assertFalse(setColumns(lastWrapper).contains("abnormal_reason"));
        assertFalse(setColumns(lastWrapper).contains("create_time"));
        assertFalse(setColumns(lastWrapper).contains("create_by"));
        assertFalse(setColumns(lastWrapper).contains("deleted"));
        String where = lastWrapper.getSqlSegment().toLowerCase();
        assertTrue(where.contains("vin"));
        assertTrue(where.contains("row_version"), "WHERE 必须包含 row_version 乐观锁条件: " + where);
        assertTrue(where.contains("deleted"));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(10368), "SET row_version 应为 expected+1");
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(10367), "WHERE row_version 应为 expected");
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue("editor"));
        assertTrue(lastWrapper.getParamNameValuePairs().containsValue(t));

        // 同版本第二次更新影响 0 行（并发冲突由 service 转换为 610003）
        updateReturn = 0;
        assertEquals(0, repository.updateVehicle(vehicle, 10367));
    }
}
