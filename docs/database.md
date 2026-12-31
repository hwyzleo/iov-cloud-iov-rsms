# IOV-RSMS 数据库说明（Flyway V1 + V2__platform_semantics_v2.sql）

数据库 MySQL 8，`utf8mb4`，InnoDB；时刻 UTC `DATETIME(3)`。**V1 迁移脚本与 16 张旧表保持不变**；
V2 新增 7 张表并做幂等旧数据迁移（可重复执行，生产旧表当前为空亦安全）。所有表含
`create_time/update_time`；V1 使用 `deleted`，V2 使用 `row_valid` 逻辑有效标记，均含 `row_version` 乐观锁。

## V1 表（保留不改）
`rsms_platform_target`（旧平台目标，保留仅作迁移来源/凭据引用兼容）、`rsms_platform_credential`（服务端平台凭据 AES-GCM 密文/引用）、
`rsms_vehicle_access`、`rsms_vehicle_target`（`target_id` 新语义见下）、`rsms_vehicle_access_history`、
`rsms_message`、`rsms_message_anomaly`、`rsms_target_delivery`、`rsms_resend_task`、`rsms_resend_task_item`、
`rsms_alarm_event`、`rsms_alarm_handling`、`rsms_monitoring_window`、`rsms_monitoring_sample`、
`rsms_inspection_report`、`rsms_audit_log`。详见 V1 注释；V1 建表/索引/唯一键未改。

## V2 新表（7 张）
| 表 | 职责 | 关键唯一键/索引 |
|---|---|---|
| `tb_server_platform` | 服务端平台 = 国标/地标/企标监管平台配置（数据接收方）：`code,name,type(1 国标/2 地标/3 企标),url,port,protocol(2025/2016),read_write_sync,heartbeat,description,enabled,access_status,run_state,connection_count,last_test*,last_connected_time,cert_expire_time,credential_ref,connection_params,network_params,security_params` | `uk_sp_code(code)`,`idx_sp_type`,`idx_sp_enabled`,`idx_sp_access_status` |
| `tb_client_platform` | 客户端平台 = 企业侧接入客户端实例（数据发送方），绑定 `server_platform_code`：`unique_code,collect_frequency,report_frequency,encrypt_type(1~5),encrypt_key(AES-GCM 密文只写),enable,hostname,description,vehicle_scope,message_mapping,access_status,last_test*,last_connected_time,cert_expire_time` | `uk_cp_server_unique(server_platform_code, unique_code)`,`idx_cp_server_platform`,`idx_cp_enable`,`idx_cp_access_status`,`idx_cp_unique_code` |
| `tb_client_platform_account` | 客户端平台登入账号：`username,password(AES-GCM 密文),use_limit,enable,sort,description` | `uk_cpa_platform_username(client_platform_id, username)` |
| `tb_client_platform_login_history` | 平台登入历史：`username,hostname,login_time,login_sn,login_result(1 成功/0 失败),failure_reason,failure_count,logout_time,description` | `idx_cplh_platform_login(client_platform_id, login_time)` |
| `tb_client_platform_state` | 客户端平台会话状态：`state(DISCONNECTED/CONNECTING/LOGGED_IN/LOGGED_OUT/FAILED/UNKNOWN),session_id,remote_address,connected_at,last_heartbeat_at,last_login_sn,failure_count,next_retry_at,last_error` | `uk_cps_client_platform(client_platform_id)` |
| `tb_client_platform_cmd` | 客户端平台/车辆下行命令：`command_id,client_platform_id,cmd_type(LOGIN/LOGOUT/SYNC_PLATFORM/SYNC_VEHICLE/QUERY/SETTING/CONTROL/HEARTBEAT/ACTIVATION_ACK/KEY_EXCHANGE),payload,status(PENDING/SENT/ACKED/FAILED/UNKNOWN),sent_at,ack_at,retry_count,error,trace_id` | `uk_cpc_command_id(command_id)`,`idx_cpc_platform_status(client_platform_id,status,create_time)`,`idx_cpc_type_status` |
| `rsms_inspection_report_item` | 检测报告子项：`report_id,item_category,item_type,item_code,total_data_count,error_data_count,total_vehicle_count,error_vehicle_count,description` | `idx_iri_report_id(report_id)` |

## V2 幂等迁移（旧数据/旧表保留）
1. `rsms_platform_target(platform_role='SERVER')` → `tb_server_platform`：`code, name, type（NATIONAL/LOCAL/ENTERPRISE→1/2/3）, url=endpoint_url, port（若 connection_params 为合法 JSON 且有 $.port）, protocol=protocol_version, read_write_sync=1, heartbeat=1, enabled, access_status, credential_ref, connection/network/security_params, last_test*/last_connected_time/cert_expire_time, row_valid=1-deleted`；`description` 追加 `[migrated target=<id>,region=<region>]` 以支持 CLIENT 同地区绑定；使用 `WHERE NOT EXISTS(tb_server_platform.code)` 幂等跳过已存在。
2. `rsms_platform_target(platform_role='CLIENT')` → `tb_client_platform`：`server_platform_code` 取同地区（description `region=` 匹配）或首个有效服务端平台；无服务端平台则跳过（旧数据仍在旧表）；`unique_code` 唯一化为 `<旧 code>_<旧 target_id>`（保证 `(server_platform_code,unique_code)` 唯一）；`collect_frequency=30, report_frequency=30, encrypt_type=1, enable, hostname=username, description, vehicle_scope, message_mapping, access_status, last_test*`；`WHERE NOT EXISTS(unique_code)` 幂等。
3. `rsms_vehicle_target` 目标迁移：`target_id` 旧 CLIENT 平台业务 ID → 新 `tb_client_platform.id` 的 numeric 字符串；先 `INSERT IGNORE` 新关联再删除旧关联行（幂等）；旧 `rsms_platform_target` 数据保留不删除。
4. 旧 `rsms_platform_credential` 保留用于服务端平台 `credentialRef`；客户端平台 `encrypt_key` 与账号 `password` 使用 `CredentialCipher` AES-GCM 加密存储，响应仅 `encryptKeyConfigured/encryptKeyMasked`、`passwordConfigured`。

## 关键设计说明（沿用/更新）
1. **语义**：消息/投递/补报/报警/车辆目标解析均以客户端平台实例（numeric id）为目标，协议版本取绑定服务端平台 `protocol`；消息 `protocol_version` 保留原版本解释。
2. **去重与最新状态**：`rsms_message.dedup_key` 唯一幂等；`sample_key=VIN|类型|采样时间`；迟到/乱序/同采样时间冲突不覆盖较新状态；RS-C04 `latest-state` 严格按采样时间选择最新。
3. **逐目标投递**：`delivery_key=messageId:targetId:kind:resendTaskId`；`acked=1/ack_time` 仅在协议有效成功确认 0x01；无确认仅 `SENT/UNKNOWN`；单目标失败隔离。
4. **补报**：7d 可补性；`success_count` 仅 ACKED；`sent_count`=SENT/UNKNOWN；不可补原因 `EXCEED_7_DAYS/MESSAGE_NOT_FOUND/MISSING_RAW_PAYLOAD/ALREADY_ACKED/DUPLICATE_RESEND/TARGET_UNAVAILABLE/TARGET_PROTOCOL_MISMATCH/VIN_MISMATCH/NO_TARGET/NO_MESSAGES_IN_RANGE`。
5. **报警与下高压**：报警前 30s 数据按历史时间窗 `occurredTime-30s~occurredTime` 查询 `rsms_message`（不再取最近一条 derivedJson）；下高压不得由 `vehicleStatus=0x02||chargingStatus=0x04` 猜测，仅显式配置/信号/事件开启（待契约项见字段矩阵 §8）。
6. **平台间 TCP 状态**：`tb_client_platform_state` 记录 LOGGED_IN/FAILED/nextRetryAt（3min/连续 3 次 30min），`tb_client_platform_login_history` 记录每次登入成功/失败/流水号，`tb_client_platform_cmd` 记录平台命令与车辆下行命令状态/重试。
7. **报告子项**：`rsms_inspection_report_item` 按 `report_id` 关联，报告详情/保存支持 `items`。
8. **审计**：平台/账号/启停/测试/车辆/补报/报警处理/导出/会话踢旧/命令等均写 `rsms_audit_log`（敏感值脱敏）。
9. **静态检查**：`SchemaAndMapperStaticTest` 校验 V1 保留/V2 表列索引/PO-Mapper 映射/文档存在性，不依赖真实 MySQL。

## 字符集与测试夹具/清理规范（2026-12-31）
- 所有表/连接均使用 UTF-8（MySQL `utf8mb4`）；任何 DBA/测试脚本写入中文必须使用 `mysql --default-character-set=utf8mb4` 或走 IOV-RSMS 管理 API，禁止使用默认 latin1 客户端，避免 UTF-8→latin1→UTF-8 双重编码。
- 写入后校验建议：`HEX(col)`（如“国”= `E59BBD`；双重编码特征为 `C3A5...`/`C3A6...` 等）；发现双重编码可用 `CONVERT(BINARY(CONVERT(col USING latin1)) USING utf8mb4)` 逆转（仅针对确认的双重编码值，勿对正常中文执行）。
- E2E 夹具（`SIM-*` 服务端平台、`TEST_UNIQUE_*` 客户端实例、`E2ETEST*` 车辆）及模拟器测试设施应在验证后清理：删除相关 `rsms_*`/`tb_*` 行与 VIAM 测试映射，停止并移除模拟器容器/H2 数据；保留代码模块与 README。
