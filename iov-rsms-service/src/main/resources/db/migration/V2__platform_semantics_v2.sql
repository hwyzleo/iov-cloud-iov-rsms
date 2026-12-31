-- IOV-RSMS V2__platform_semantics_v2.sql
-- 语义纠正：服务端平台(server platform)=监管平台配置/数据接收方；客户端平台(client platform)=企业侧接入客户端实例/数据发送方（绑定 server_platform_code）；
-- 车辆关联目标 target_id 改为客户端平台实例 numeric id 字符串。V1 表结构/数据全部保留不改；本脚本幂等可重跑。
-- 所有新表含 create_time/update_time/create_by/update_by/row_version/row_valid（row_valid 逻辑删除）。

CREATE TABLE IF NOT EXISTS tb_server_platform (
    id                    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
    code                  VARCHAR(64)  NOT NULL COMMENT '平台编码（唯一）',
    name                  VARCHAR(128) NOT NULL COMMENT '平台名称',
    type                  SMALLINT     NOT NULL DEFAULT 1 COMMENT '1 国标/2 地标/3 企标',
    url                   VARCHAR(512) NULL COMMENT '监管平台接入地址',
    port                  INT          NULL COMMENT '监管平台接入端口',
    protocol              VARCHAR(16)  NOT NULL DEFAULT '2025' COMMENT '协议版本 2025/2016',
    read_write_sync       TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '读写同步 1/0',
    heartbeat             TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '平台心跳开关 1/0',
    description           VARCHAR(1024) NULL COMMENT '描述/迁移来源标记',
    enabled               TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用 1/0',
    access_status         VARCHAR(16)  NOT NULL DEFAULT 'APPROVED' COMMENT 'PENDING/APPROVED/SUSPENDED/REVOKED',
    run_state             VARCHAR(16)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'ONLINE/OFFLINE/DISCONNECTED/UNKNOWN',
    connection_count      INT          NOT NULL DEFAULT 0 COMMENT '当前连接数',
    last_test_time        DATETIME(3)  NULL COMMENT '最近连通性测试时间',
    last_test_success     TINYINT(1)   NULL COMMENT '最近测试是否成功',
    last_test_message     VARCHAR(512) NULL COMMENT '最近测试诊断信息',
    last_connected_time   DATETIME(3)  NULL COMMENT '最近连接/登入时间',
    cert_expire_time      DATETIME(3)  NULL COMMENT '证书到期时间',
    credential_ref        VARCHAR(255) NULL COMMENT '凭据引用（非明文）',
    connection_params     TEXT         NULL COMMENT '连接参数 JSON',
    network_params        TEXT         NULL COMMENT '网络参数 JSON',
    security_params       TEXT         NULL COMMENT '安全参数 JSON（GB/T 40855-2021 5.3 接口预留）',
    row_version           INT          NOT NULL DEFAULT 1 COMMENT '乐观锁版本',
    create_time           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by             VARCHAR(64)  NULL,
    update_by             VARCHAR(64)  NULL,
    row_valid             TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '逻辑有效 1/0',
    PRIMARY KEY (id),
    UNIQUE KEY uk_sp_code (code),
    KEY idx_sp_type (type),
    KEY idx_sp_enabled (enabled),
    KEY idx_sp_access_status (access_status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 服务端平台（监管平台：国标/地标/企标）';

CREATE TABLE IF NOT EXISTS tb_client_platform (
    id                    BIGINT       NOT NULL AUTO_INCREMENT COMMENT '自增主键',
    server_platform_code  VARCHAR(64)  NOT NULL COMMENT '绑定的服务端平台 code',
    unique_code           VARCHAR(255) NOT NULL COMMENT '企业唯一识别码',
    collect_frequency     SMALLINT     NOT NULL DEFAULT 30 COMMENT '采集频率(s)',
    report_frequency      SMALLINT     NOT NULL DEFAULT 30 COMMENT '上报频率(s)',
    encrypt_type          SMALLINT     NOT NULL DEFAULT 1 COMMENT '1 不加密/2 RSA/3 AES/4 SM2/5 SM4',
    encrypt_key           VARCHAR(1024) NULL COMMENT '数据加密密钥（AES-GCM 密文，只写不读）',
    enable                TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用 1/0',
    hostname              VARCHAR(255) NULL COMMENT '客户端主机名/标识',
    description           VARCHAR(1024) NULL COMMENT '描述',
    vehicle_scope         TEXT         NULL COMMENT '车辆范围 JSON',
    message_mapping       TEXT         NULL COMMENT '消息映射/适配器配置 JSON（adapter: TCP/SIMULATED/HTTP）',
    access_status         VARCHAR(16)  NOT NULL DEFAULT 'APPROVED' COMMENT '准入状态',
    last_test_time        DATETIME(3)  NULL,
    last_test_success     TINYINT(1)   NULL,
    last_test_message     VARCHAR(512) NULL,
    last_connected_time   DATETIME(3)  NULL,
    cert_expire_time      DATETIME(3)  NULL,
    row_version           INT          NOT NULL DEFAULT 1,
    create_time           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by             VARCHAR(64)  NULL,
    update_by             VARCHAR(64)  NULL,
    row_valid             TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cp_server_unique (server_platform_code, unique_code),
    KEY idx_cp_server_platform (server_platform_code),
    KEY idx_cp_enable (enable),
    KEY idx_cp_access_status (access_status),
    KEY idx_cp_unique_code (unique_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 客户端平台（企业侧接入客户端实例）';

CREATE TABLE IF NOT EXISTS tb_client_platform_account (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    client_platform_id BIGINT       NOT NULL COMMENT '客户端平台实例 id',
    username           VARCHAR(128) NOT NULL COMMENT '平台登入用户名',
    password           VARCHAR(1024) NULL COMMENT '登入密码（AES-GCM 密文，只写不读）',
    use_limit          SMALLINT     NOT NULL DEFAULT 0 COMMENT '使用限制（0 无限制）',
    enable             TINYINT(1)   NOT NULL DEFAULT 1 COMMENT '是否启用',
    sort               INT          NOT NULL DEFAULT 99 COMMENT '启用账号选择顺序（小优先）',
    description        VARCHAR(512) NULL,
    row_version        INT          NOT NULL DEFAULT 1,
    create_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by          VARCHAR(64)  NULL,
    update_by          VARCHAR(64)  NULL,
    row_valid          TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cpa_platform_username (client_platform_id, username),
    KEY idx_cpa_client_platform (client_platform_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 客户端平台登入账号';

CREATE TABLE IF NOT EXISTS tb_client_platform_login_history (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    client_platform_id BIGINT       NOT NULL,
    username           VARCHAR(128) NULL,
    hostname           VARCHAR(255) NULL,
    login_time         DATETIME(3)  NOT NULL,
    login_sn           INT          NULL COMMENT '平台登入流水号',
    login_result       TINYINT      NULL COMMENT '1 成功/0 失败',
    failure_reason     SMALLINT     NULL COMMENT '失败原因码',
    failure_count      SMALLINT     NULL COMMENT '连续失败次数',
    logout_time        DATETIME(3)  NULL,
    description        VARCHAR(512) NULL,
    row_version        INT          NOT NULL DEFAULT 1,
    create_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by          VARCHAR(64)  NULL,
    update_by          VARCHAR(64)  NULL,
    row_valid          TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    KEY idx_cplh_platform_login (client_platform_id, login_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 客户端平台登入历史';

CREATE TABLE IF NOT EXISTS tb_client_platform_state (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    client_platform_id BIGINT       NOT NULL,
    state              VARCHAR(32)  NOT NULL DEFAULT 'UNKNOWN' COMMENT 'DISCONNECTED/CONNECTING/LOGGED_IN/LOGGED_OUT/FAILED/UNKNOWN',
    session_id         VARCHAR(64)  NULL,
    remote_address     VARCHAR(255) NULL,
    connected_at       DATETIME(3)  NULL,
    last_heartbeat_at  DATETIME(3)  NULL,
    last_login_sn      INT          NULL,
    failure_count      INT          NOT NULL DEFAULT 0,
    next_retry_at      DATETIME(3)  NULL,
    last_error         VARCHAR(512) NULL,
    row_version        INT          NOT NULL DEFAULT 1,
    create_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by          VARCHAR(64)  NULL,
    update_by          VARCHAR(64)  NULL,
    row_valid          TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cps_client_platform (client_platform_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 客户端平台会话状态';

CREATE TABLE IF NOT EXISTS tb_client_platform_cmd (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    command_id         VARCHAR(64)  NOT NULL COMMENT '命令业务 ID',
    client_platform_id BIGINT       NULL COMMENT '客户端平台实例 id（车辆下行命令可空）',
    cmd_type           VARCHAR(32)  NOT NULL COMMENT 'LOGIN/LOGOUT/SYNC_PLATFORM/SYNC_VEHICLE/QUERY/SETTING/CONTROL/HEARTBEAT 等',
    payload            TEXT         NULL COMMENT '命令载荷 JSON（车辆命令含 vin/参数）',
    status             VARCHAR(24)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENT/ACKED/FAILED/UNKNOWN',
    sent_at            DATETIME(3)  NULL,
    ack_at             DATETIME(3)  NULL,
    retry_count        INT          NOT NULL DEFAULT 0,
    error              VARCHAR(512) NULL,
    trace_id           VARCHAR(64)  NULL,
    row_version        INT          NOT NULL DEFAULT 1,
    create_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time        DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by          VARCHAR(64)  NULL,
    update_by          VARCHAR(64)  NULL,
    row_valid          TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uk_cpc_command_id (command_id),
    KEY idx_cpc_platform_status (client_platform_id, status, create_time),
    KEY idx_cpc_type_status (cmd_type, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 客户端平台/车辆下行命令';

CREATE TABLE IF NOT EXISTS rsms_inspection_report_item (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    report_id            VARCHAR(64)  NOT NULL COMMENT '检测报告 ID',
    item_category        VARCHAR(64)  NULL COMMENT '项目类别',
    item_type            VARCHAR(64)  NULL COMMENT '项目类型',
    item_code            VARCHAR(128) NULL COMMENT '项目编码',
    total_data_count     INT          NOT NULL DEFAULT 0 COMMENT '数据总数',
    error_data_count     INT          NOT NULL DEFAULT 0 COMMENT '错误数据数',
    total_vehicle_count  INT          NOT NULL DEFAULT 0 COMMENT '车辆总数',
    error_vehicle_count  INT          NOT NULL DEFAULT 0 COMMENT '错误车辆数',
    description          VARCHAR(1024) NULL,
    row_version          INT          NOT NULL DEFAULT 1,
    create_time          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    update_time          DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    create_by            VARCHAR(64)  NULL,
    update_by            VARCHAR(64)  NULL,
    row_valid            TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    KEY idx_iri_report_id (report_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = 'RSMS 检测报告子项';

-- 幂等迁移：旧 rsms_platform_target(role=SERVER) -> tb_server_platform（旧表/数据保留）
INSERT INTO tb_server_platform (code, name, type, url, port, protocol, read_write_sync, heartbeat, description,
                                enabled, access_status, run_state, connection_count, last_test_time, last_test_success,
                                last_test_message, last_connected_time, cert_expire_time, credential_ref,
                                connection_params, network_params, security_params, row_version, create_time,
                                update_time, create_by, update_by, row_valid)
SELECT t.code, t.name,
       CASE UPPER(IFNULL(t.platform_type, 'NATIONAL'))
           WHEN 'LOCAL' THEN 2 WHEN 'ENTERPRISE' THEN 3 ELSE 1 END,
       t.endpoint_url,
       CASE WHEN t.connection_params IS NOT NULL AND JSON_VALID(t.connection_params)
                 AND JSON_CONTAINS_PATH(t.connection_params, 'one', '$.port')
            THEN CAST(JSON_UNQUOTE(JSON_EXTRACT(t.connection_params, '$.port')) AS UNSIGNED) ELSE NULL END,
       IFNULL(NULLIF(t.protocol_version, ''), '2025'),
       1, 1,
       CONCAT(IFNULL(NULLIF(t.description, ''), ''), IF(NULLIF(t.description, '') IS NULL, '', ' '),
              '[migrated target=', t.target_id, IF(t.region_code IS NOT NULL, CONCAT(',region=', t.region_code), ''), ']'),
       IFNULL(t.enabled, 1), IFNULL(t.access_status, 'APPROVED'), 'UNKNOWN', 0,
       t.last_test_time, t.last_test_success, t.last_test_message, t.last_connected_time, t.cert_expire_time,
       t.credential_ref, t.connection_params, t.network_params, t.security_params, 1,
       IFNULL(t.create_time, CURRENT_TIMESTAMP(3)), IFNULL(t.update_time, CURRENT_TIMESTAMP(3)),
       t.create_by, t.update_by, IF(t.deleted = 1, 0, 1)
FROM rsms_platform_target t
WHERE UPPER(t.platform_role) = 'SERVER'
  AND NOT EXISTS (SELECT 1 FROM tb_server_platform sp WHERE sp.code = t.code);

-- 幂等迁移：旧 rsms_platform_target(role=CLIENT) -> tb_client_platform
-- server_platform_code 优先绑定同地区服务端平台（迁移时 description 记 region=），否则首个服务端平台；无服务端平台则跳过（旧数据保留）。
-- unique_code 唯一化：<旧 code>_<旧 target_id>（target_id 唯一，保证 (server_platform_code, unique_code) 唯一；重复执行跳过）。
INSERT INTO tb_client_platform (server_platform_code, unique_code, collect_frequency, report_frequency, encrypt_type,
                                encrypt_key, enable, hostname, description, vehicle_scope, message_mapping,
                                access_status, last_test_time, last_test_success, last_test_message,
                                last_connected_time, cert_expire_time, row_version, create_time, update_time,
                                create_by, update_by, row_valid)
SELECT COALESCE(
           (SELECT sp.code FROM tb_server_platform sp
            WHERE sp.row_valid = 1 AND t.region_code IS NOT NULL
              AND sp.description LIKE CONCAT('%region=', t.region_code, ']%')
            ORDER BY sp.id LIMIT 1),
           (SELECT sp.code FROM tb_server_platform sp WHERE sp.row_valid = 1 ORDER BY sp.id LIMIT 1)
       ),
       CONCAT(LEFT(t.code, 200), '_', t.target_id),
       30, 30, 1, NULL, IFNULL(t.enabled, 1), t.username,
       CONCAT(IFNULL(NULLIF(t.description, ''), ''), IF(NULLIF(t.description, '') IS NULL, '', ' '),
              '[migrated target=', t.target_id, IF(t.region_code IS NOT NULL, CONCAT(',region=', t.region_code), ''), ']'),
       t.vehicle_scope, t.message_mapping, IFNULL(t.access_status, 'APPROVED'),
       t.last_test_time, t.last_test_success, t.last_test_message, t.last_connected_time, t.cert_expire_time,
       1, IFNULL(t.create_time, CURRENT_TIMESTAMP(3)), IFNULL(t.update_time, CURRENT_TIMESTAMP(3)),
       t.create_by, t.update_by, IF(t.deleted = 1, 0, 1)
FROM rsms_platform_target t
WHERE UPPER(t.platform_role) = 'CLIENT'
  AND EXISTS (SELECT 1 FROM tb_server_platform sp WHERE sp.row_valid = 1)
  AND NOT EXISTS (SELECT 1 FROM tb_client_platform cp
                  WHERE cp.unique_code = CONCAT(LEFT(t.code, 200), '_', t.target_id));

-- 车辆目标关联语义迁移：旧 target_id（旧 CLIENT 平台业务 ID）-> 新客户端平台实例 numeric id 字符串；旧表 rsms_platform_target 保留。
INSERT IGNORE INTO rsms_vehicle_target (vin, target_id, active, effective_from, effective_to, protocol_version,
                                        access_status, create_time, update_time)
SELECT vt.vin, CAST(cp.id AS CHAR), vt.active, vt.effective_from, vt.effective_to, vt.protocol_version,
       vt.access_status, vt.create_time, vt.update_time
FROM rsms_vehicle_target vt
JOIN rsms_platform_target pt ON pt.target_id = vt.target_id AND UPPER(pt.platform_role) = 'CLIENT'
JOIN tb_client_platform cp ON cp.unique_code = CONCAT(LEFT(pt.code, 200), '_', pt.target_id)
WHERE vt.target_id <> CAST(cp.id AS CHAR);

DELETE vt FROM rsms_vehicle_target vt
JOIN rsms_platform_target pt ON pt.target_id = vt.target_id AND UPPER(pt.platform_role) = 'CLIENT'
JOIN tb_client_platform cp ON cp.unique_code = CONCAT(LEFT(pt.code, 200), '_', pt.target_id)
WHERE vt.target_id <> CAST(cp.id AS CHAR);
