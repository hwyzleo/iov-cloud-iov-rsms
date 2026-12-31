package net.hwyz.iov.cloud.iov.rsms.service.infrastructure;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Flyway SQL 静态检查 / PO-Mapper 映射 / 配置与文档保留")
class SchemaAndMapperStaticTest {

    private static final List<String> MODELS = List.of(
            "PlatformTarget", "PlatformCredential", "VehicleAccess", "VehicleTarget", "VehicleHistory",
            "GbMessage", "MessageAnomaly", "TargetDelivery", "ResendTask", "ResendTaskItem",
            "AlarmEvent", "AlarmHandling", "MonitoringWindow", "MonitoringSample",
            "InspectionReport", "AuditLog");

    private String readResource(String path) throws Exception {
        try (InputStream in = getClass().getResourceAsStream(path)) {
            assertNotNull(in, "资源不存在: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private Map<String, TableDef> parseTables(String sql) {
        Map<String, TableDef> tables = new LinkedHashMap<>();
        Matcher m = Pattern.compile("(?is)CREATE TABLE IF NOT EXISTS\\s+(\\w+)\\s*\\((.*?)\\)\\s*ENGINE\\s*=\\s*InnoDB")
                .matcher(sql);
        while (m.find()) {
            String name = m.group(1);
            String body = m.group(2);
            Set<String> columns = new LinkedHashSet<>();
            for (String line : body.split("\\n")) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) continue;
                if (trimmed.startsWith("PRIMARY KEY") || trimmed.startsWith("UNIQUE KEY")
                        || trimmed.startsWith("KEY ") || trimmed.startsWith("CONSTRAINT")) continue;
                String[] parts = trimmed.split("\\s+");
                columns.add(parts[0]);
            }
            Map<String, List<String>> indexes = new LinkedHashMap<>();
            Matcher im = Pattern.compile("(?m)^\\s*(?:UNIQUE\\s+)?KEY\\s+(\\w+)\\s*\\(([^)]+)\\)").matcher(body);
            while (im.find()) {
                List<String> cols = new ArrayList<>();
                for (String c : im.group(2).split(",")) cols.add(c.trim());
                indexes.put(im.group(1), cols);
            }
            tables.put(name, new TableDef(name, columns, indexes, body));
        }
        return tables;
    }

    private String camelToSnake(String value) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (Character.isUpperCase(ch) && i > 0) sb.append('_');
            sb.append(Character.toLowerCase(ch));
        }
        return sb.toString();
    }

    @Test
    @DisplayName("Flyway V1 SQL：16 张表、列/索引/唯一键完整、均含 create_time/update_time、括号平衡")
    void flywaySqlStaticChecks() throws Exception {
        String sql = readResource("/db/migration/V1__init_rsms_schema.sql");
        Map<String, TableDef> tables = parseTables(sql);
        Set<String> expectedTables = new LinkedHashSet<>(List.of(
                "rsms_platform_target", "rsms_platform_credential", "rsms_vehicle_access",
                "rsms_vehicle_target", "rsms_vehicle_access_history", "rsms_message",
                "rsms_message_anomaly", "rsms_target_delivery", "rsms_resend_task",
                "rsms_resend_task_item", "rsms_alarm_event", "rsms_alarm_handling",
                "rsms_monitoring_window", "rsms_monitoring_sample", "rsms_inspection_report",
                "rsms_audit_log"));
        assertEquals(expectedTables, tables.keySet(), "表集合必须覆盖共享契约要求的全部能力");
        assertEquals(16, sql.chars().filter(c -> c == ';').count(), "SQL 语句数应与表数一致");
        int open = 0, close = 0;
        for (char c : sql.toCharArray()) {
            if (c == '(') open++;
            if (c == ')') close++;
        }
        assertEquals(open, close, "SQL 括号必须平衡");

        for (TableDef table : tables.values()) {
            assertTrue(table.columns.contains("id"), table.name + " 缺少 id 主键");
            assertTrue(table.columns.contains("create_time"), table.name + " 缺少 create_time");
            assertTrue(table.columns.contains("update_time"), table.name + " 缺少 update_time");
            for (Map.Entry<String, List<String>> idx : table.indexes.entrySet()) {
                for (String col : idx.getValue()) {
                    if (col.contains("(") || col.contains("'")) continue;
                    String bare = col.split("\\s+")[0];
                    assertTrue(table.columns.contains(bare),
                            table.name + " 索引 " + idx.getKey() + " 引用不存在列 " + bare);
                }
            }
        }
        // 唯一键支撑去重/最新/补报/审计
        Set<String> uniqueKeys = new LinkedHashSet<>();
        tables.values().forEach(t -> t.body.lines().filter(l -> l.trim().startsWith("UNIQUE KEY"))
                .forEach(l -> uniqueKeys.add(l.trim().split("\\s+")[2])));
        assertTrue(uniqueKeys.containsAll(Set.of(
                "uk_pt_target_id", "uk_pt_role_code", "uk_pc_ref", "uk_va_vin", "uk_vt_vin_target",
                "uk_msg_message_id", "uk_msg_dedup_key", "uk_td_delivery_id", "uk_td_delivery_key",
                "uk_rt_task_id", "uk_ae_alarm_id", "uk_mw_window_id", "uk_ir_report_id", "uk_al_audit_id")),
                "唯一键覆盖不足: " + uniqueKeys);

        // 关键字段覆盖
        assertColumns(tables.get("rsms_platform_target"), "platform_role", "platform_type", "region_code",
                "protocol_version", "endpoint_url", "connection_params", "network_params", "security_params",
                "credential_ref", "vehicle_scope", "message_mapping", "access_status", "enabled",
                "last_test_time", "last_test_success", "last_test_message", "cert_expire_time");
        assertColumns(tables.get("rsms_platform_credential"), "credential_ref", "cipher_text", "key_id",
                "algorithm", "iv", "masked_value", "configured");
        assertColumns(tables.get("rsms_vehicle_access"), "vin", "model_code", "power_type", "terminal_id",
                "enterprise_code", "region_code", "access_status", "protocol_version", "effective_from",
                "effective_to", "last_report_status", "last_sampling_time", "last_receive_time",
                "last_message_id", "last_forward_time", "last_ack_time", "abnormal_reason");
        assertColumns(tables.get("rsms_message"), "message_id", "vin", "protocol_version", "command_flag",
                "message_type", "sampling_time", "receive_time", "raw_payload", "raw_hex", "parsed_json",
                "raw_fields_json", "derived_fields_json", "raw_vs_derived_json", "validation_status",
                "error_code", "duplicate_flag", "out_of_order_flag", "late_flag", "trace_id", "dedup_key");
        assertColumns(tables.get("rsms_target_delivery"), "message_id", "target_id", "status", "error_code",
                "error_message", "retry_count", "next_retry_time", "sent_time", "ack_time", "acked",
                "ack_code", "trace_id", "resend_task_id");
        assertColumns(tables.get("rsms_resend_task"), "vin", "message_ids", "target_ids", "reason", "status",
                "success_count", "failed_count", "not_resendable_count", "operator");
        assertColumns(tables.get("rsms_resend_task_item"), "task_id", "message_id", "target_id", "resendable",
                "not_resendable_reason", "status", "delivery_id");
        assertColumns(tables.get("rsms_alarm_event"), "alarm_type", "level", "general_flags", "faulty_bits",
                "fault_codes", "status", "occurred_time", "cleared_time", "before_data_json", "after_data_json",
                "message_id", "delivery_status", "ack_status", "ack_time", "handled");
        assertColumns(tables.get("rsms_alarm_handling"), "alarm_id", "handled", "note", "operator", "handle_time");
        assertColumns(tables.get("rsms_monitoring_window"), "kind", "start_time", "end_time",
                "sampling_interval_ms", "actual_sample_count", "coverage_satisfied", "status");
        assertColumns(tables.get("rsms_audit_log"), "operator", "action", "object_type", "object_id",
                "before_value", "after_value", "result", "operate_time");
    }

    private void assertColumns(TableDef table, String... expected) {
        assertNotNull(table);
        for (String col : expected) {
            assertTrue(table.columns.contains(col), table.name + " 缺少列 " + col);
        }
    }

    @Test
    @DisplayName("PO @TableName / 字段映射与 Mapper BaseMapper 映射一致")
    void poMapperMapping() throws Exception {
        String sql = readResource("/db/migration/V1__init_rsms_schema.sql");
        Map<String, TableDef> tables = parseTables(sql);
        Set<String> mappedTables = new HashSet<>();
        for (String model : MODELS) {
            Class<?> poClass = Class.forName("net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po." + model + "Po");
            TableName tableName = poClass.getAnnotation(TableName.class);
            assertNotNull(tableName, model + "Po 缺少 @TableName");
            assertTrue(tables.containsKey(tableName.value()), model + "Po 表名未在 SQL 中定义: " + tableName.value());
            mappedTables.add(tableName.value());
            TableDef table = tables.get(tableName.value());
            for (Field field : poClass.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                String col = camelToSnake(field.getName());
                assertTrue(table.columns.contains(col), model + "Po." + field.getName() + " -> " + col
                        + " 未在表 " + table.name + " 中定义");
            }
            Class<?> mapperClass = Class.forName("net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper." + model + "Mapper");
            assertTrue(BaseMapper.class.isAssignableFrom(mapperClass), model + "Mapper 必须继承 BaseMapper");
            assertTrue(mapperClass.isInterface());
        }
        assertEquals(tables.keySet(), mappedTables, "SQL 表与 PO 必须一一映射");
    }

    @Test
    @DisplayName("配置/骨架/文档保留：Nacos/MyBatis/Kafka topic/凭据密钥占位/Jenkinsfile/.github/docs")
    void configurationAndDocsPreserved() throws Exception {
        String bootstrap = readResource("/bootstrap.yml");
        String app = readResource("/application.yml");
        assertTrue(bootstrap.contains("name: iov-rsms"));
        assertTrue(bootstrap.contains("nacos"));
        assertTrue(bootstrap.contains("mysql.yaml") && bootstrap.contains("redis.yaml") && bootstrap.contains("kafka.yaml"));
        assertTrue(bootstrap.contains("flyway"));
        assertTrue(app.contains("mapper-locations"));
        assertTrue(app.contains("zone-id") && app.contains("UTC"));
        assertTrue(app.contains("vagw.rsms.uplink"));
        assertTrue(app.contains("iov.rsms.downlink"));
        assertTrue(app.contains("vagw.rsms.dlq.up"));
        assertTrue(app.contains("vagw.rsms.dlq.down"));
        assertTrue(app.contains("RSMS_CREDENTIAL_KEY"));
        assertTrue(Files.exists(Path.of("../Jenkinsfile")), "Jenkinsfile 必须保留");
        assertTrue(Files.exists(Path.of("../.github/workflows/sync-to-gitee.yml")), ".github 工作流必须保留");
        for (String doc : List.of("gb32960-field-matrix.md", "api.md", "database.md")) {
            Path p = Path.of("../docs", doc);
            assertTrue(Files.exists(p), "文档缺失: " + doc);
            assertTrue(Files.size(p) > 1000, "文档内容不足: " + doc);
        }
        String matrix = Files.readString(Path.of("../docs/gb32960-field-matrix.md"));
        assertTrue(matrix.contains("表2") && matrix.contains("表10") && matrix.contains("表23"));
        assertTrue(matrix.contains("2025") && matrix.contains("2016") && matrix.contains("待地方平台契约核验"));
    }

    private record TableDef(String name, Set<String> columns, Map<String, List<String>> indexes, String body) {
    }
}
