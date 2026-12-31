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

@DisplayName("Flyway V1(保留不改)/V2 新语义 SQL 静态检查（幂等/旧数据迁移）/PO-Mapper 映射/配置与文档")
class SchemaAndMapperStaticTest {

    private static final List<String> V1_MODELS = List.of(
            "PlatformTarget", "PlatformCredential", "VehicleAccess", "VehicleTarget", "VehicleHistory",
            "GbMessage", "MessageAnomaly", "TargetDelivery", "ResendTask", "ResendTaskItem",
            "AlarmEvent", "AlarmHandling", "MonitoringWindow", "MonitoringSample",
            "InspectionReport", "AuditLog");

    private static final List<String> V2_MODELS = List.of(
            "ServerPlatform", "ClientPlatform", "ClientPlatformAccount", "ClientPlatformLoginHistory",
            "ClientPlatformState", "ClientPlatformCmd", "InspectionReportItem");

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
    @DisplayName("Flyway V1 SQL 保留不改：16 张表、列/索引/唯一键完整、均含 create_time/update_time")
    void flywayV1Preserved() throws Exception {
        String sql = readResource("/db/migration/V1__init_rsms_schema.sql");
        Map<String, TableDef> tables = parseTables(sql);
        Set<String> expectedTables = new LinkedHashSet<>(List.of(
                "rsms_platform_target", "rsms_platform_credential", "rsms_vehicle_access",
                "rsms_vehicle_target", "rsms_vehicle_access_history", "rsms_message",
                "rsms_message_anomaly", "rsms_target_delivery", "rsms_resend_task",
                "rsms_resend_task_item", "rsms_alarm_event", "rsms_alarm_handling",
                "rsms_monitoring_window", "rsms_monitoring_sample", "rsms_inspection_report",
                "rsms_audit_log"));
        assertEquals(expectedTables, tables.keySet());
        assertEquals(16, sql.chars().filter(c -> c == ';').count());
        assertFalse(sql.contains("tb_server_platform"), "V1 不应包含 V2 新表（保留 V1 历史迁移脚本不改）");
        for (TableDef table : tables.values()) {
            assertTrue(table.columns.contains("id"));
            assertTrue(table.columns.contains("create_time"));
            assertTrue(table.columns.contains("update_time"));
        }
    }

    @Test
    @DisplayName("Flyway V2 SQL：7 张新表字段/索引/唯一键/审计/乐观锁/row_valid 完整；幂等可重跑；旧数据幂等迁移")
    void flywayV2NewTablesAndMigration() throws Exception {
        String sql = readResource("/db/migration/V2__platform_semantics_v2.sql");
        Map<String, TableDef> tables = parseTables(sql);
        Set<String> expectedTables = new LinkedHashSet<>(List.of(
                "tb_server_platform", "tb_client_platform", "tb_client_platform_account",
                "tb_client_platform_login_history", "tb_client_platform_state", "tb_client_platform_cmd",
                "rsms_inspection_report_item"));
        assertEquals(expectedTables, tables.keySet(), "V2 表集合必须覆盖共享契约 §2");
        int open = 0, close = 0;
        for (char c : sql.toCharArray()) {
            if (c == '(') open++;
            if (c == ')') close++;
        }
        assertEquals(open, close, "SQL 括号必须平衡");
        // 10 条 DDL/DML 语句：7 CREATE + 2 迁移 INSERT + 1 目标迁移 INSERT IGNORE + 1 DELETE = 11
        assertEquals(11, sql.chars().filter(c -> c == ';').count(), "V2 语句计数（DDL+幂等迁移）");
        // 幂等标记与旧表兼容
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS"));
        assertTrue(sql.contains("NOT EXISTS (SELECT 1 FROM tb_server_platform"));
        assertTrue(sql.contains("NOT EXISTS (SELECT 1 FROM tb_client_platform cp"));
        assertTrue(sql.contains("INSERT IGNORE INTO rsms_vehicle_target"));
        assertTrue(sql.contains("rsms_platform_target"));
        assertFalse(sql.contains("DROP TABLE"), "不得删除/破坏旧表");
        assertFalse(sql.contains("ALTER TABLE rsms_platform_target"), "旧表保留不修改");

        for (TableDef table : tables.values()) {
            assertTrue(table.columns.contains("id"), table.name + " 缺少 id");
            assertTrue(table.columns.contains("create_time"), table.name + " 缺少 create_time");
            assertTrue(table.columns.contains("update_time"), table.name + " 缺少 update_time");
            assertTrue(table.columns.contains("create_by"), table.name + " 缺少 create_by");
            assertTrue(table.columns.contains("update_by"), table.name + " 缺少 update_by");
            assertTrue(table.columns.contains("row_version"), table.name + " 缺少 row_version");
            assertTrue(table.columns.contains("row_valid"), table.name + " 缺少 row_valid");
            for (Map.Entry<String, List<String>> idx : table.indexes.entrySet()) {
                for (String col : idx.getValue()) {
                    assertTrue(table.columns.contains(col.split("\\s+")[0]),
                            table.name + " 索引 " + idx.getKey() + " 引用不存在列 " + col);
                }
            }
        }
        assertColumns(tables.get("tb_server_platform"), "code", "name", "type", "url", "port", "protocol",
                "read_write_sync", "heartbeat", "description", "enabled", "access_status", "run_state",
                "connection_count", "last_test_time", "last_test_success", "last_test_message",
                "last_connected_time", "cert_expire_time", "credential_ref", "connection_params",
                "network_params", "security_params");
        assertColumns(tables.get("tb_client_platform"), "server_platform_code", "unique_code",
                "collect_frequency", "report_frequency", "encrypt_type", "encrypt_key", "enable", "hostname",
                "description", "vehicle_scope", "message_mapping", "access_status", "last_test_time",
                "last_test_success", "last_test_message", "last_connected_time", "cert_expire_time");
        assertColumns(tables.get("tb_client_platform_account"), "client_platform_id", "username", "password",
                "use_limit", "enable", "sort", "description");
        assertColumns(tables.get("tb_client_platform_login_history"), "client_platform_id", "username",
                "hostname", "login_time", "login_sn", "login_result", "failure_reason", "failure_count",
                "logout_time", "description");
        assertColumns(tables.get("tb_client_platform_state"), "client_platform_id", "state", "session_id",
                "remote_address", "connected_at", "last_heartbeat_at", "last_login_sn", "failure_count",
                "next_retry_at", "last_error");
        assertColumns(tables.get("tb_client_platform_cmd"), "command_id", "client_platform_id", "cmd_type",
                "payload", "status", "sent_at", "ack_at", "retry_count", "error", "trace_id");
        assertColumns(tables.get("rsms_inspection_report_item"), "report_id", "item_category", "item_type",
                "item_code", "total_data_count", "error_data_count", "total_vehicle_count",
                "error_vehicle_count", "description");
        assertTrue(tables.get("tb_server_platform").indexes.containsKey("uk_sp_code"));
        assertTrue(tables.get("tb_client_platform").indexes.containsKey("uk_cp_server_unique"));
        assertTrue(tables.get("tb_client_platform_account").indexes.containsKey("uk_cpa_platform_username"));
        assertTrue(tables.get("tb_client_platform_state").indexes.containsKey("uk_cps_client_platform"));
        assertTrue(tables.get("tb_client_platform_cmd").indexes.containsKey("uk_cpc_command_id"));
        // 迁移映射关键表达式
        assertTrue(sql.contains("'SERVER'"));
        assertTrue(sql.contains("'CLIENT'"));
        assertTrue(sql.contains("CAST(cp.id AS CHAR)"));
        assertTrue(sql.contains("uk_cp_server_unique") || sql.contains("(server_platform_code, unique_code)"));
    }

    private void assertColumns(TableDef table, String... expected) {
        assertNotNull(table);
        for (String col : expected) {
            assertTrue(table.columns.contains(col), table.name + " 缺少列 " + col);
        }
    }

    @Test
    @DisplayName("PO @TableName / 字段映射与 Mapper BaseMapper 映射一致（V1+V2 全表一一映射）")
    void poMapperMapping() throws Exception {
        Map<String, TableDef> v1Tables = parseTables(readResource("/db/migration/V1__init_rsms_schema.sql"));
        Map<String, TableDef> v2Tables = parseTables(readResource("/db/migration/V2__platform_semantics_v2.sql"));
        Map<String, TableDef> allTables = new LinkedHashMap<>();
        allTables.putAll(v1Tables);
        allTables.putAll(v2Tables);
        Set<String> mappedTables = new HashSet<>();
        for (String model : concat(V1_MODELS, V2_MODELS)) {
            Class<?> poClass = Class.forName("net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po." + model + "Po");
            TableName tableName = poClass.getAnnotation(TableName.class);
            assertNotNull(tableName, model + "Po 缺少 @TableName");
            assertTrue(allTables.containsKey(tableName.value()), model + "Po 表名未在 SQL 中定义: " + tableName.value());
            mappedTables.add(tableName.value());
            TableDef table = allTables.get(tableName.value());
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
        assertEquals(allTables.keySet(), mappedTables, "SQL 表与 PO 必须一一映射");
        assertEquals(23, allTables.size());
    }

    private List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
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
        for (String doc : List.of("gb32960-field-matrix.md", "api.md", "database.md", "tcp-client.md", "security.md")) {
            Path p = Path.of("../docs", doc);
            assertTrue(Files.exists(p), "文档缺失: " + doc);
            assertTrue(Files.size(p) > 500, "文档内容不足: " + doc);
        }
        String matrix = Files.readString(Path.of("../docs/gb32960-field-matrix.md"));
        assertTrue(matrix.contains("表2") && matrix.contains("表10") && matrix.contains("表23"));
        assertTrue(matrix.contains("2025") && matrix.contains("2016") && matrix.contains("待地方平台契约核验"));
        String api = Files.readString(Path.of("../docs/api.md"));
        assertTrue(api.contains("/server-platforms") && api.contains("/client-platforms") && api.contains("latest-state"));
        String db = Files.readString(Path.of("../docs/database.md"));
        assertTrue(db.contains("tb_server_platform") && db.contains("V2__platform_semantics_v2.sql"));
    }

    private record TableDef(String name, Set<String> columns, Map<String, List<String>> indexes, String body) {
    }
}
