# IOV-RSMS 数据库说明（Flyway V1__init_rsms_schema.sql）

数据库：MySQL 8，`utf8mb4`，引擎 InnoDB；所有绝对时刻以 UTC 写入 `DATETIME(3)`（服务内 `Instant` + `UtcInstantTypeHandler`）。
迁移脚本：`iov-rsms-service/src/main/resources/db/migration/V1__init_rsms_schema.sql`。
**所有表均含 `create_time` / `update_time`**（默认 `CURRENT_TIMESTAMP(3)`）。

## 表清单与职责

| 表 | 职责 | 关键唯一键/索引 |
|---|---|---|
| `rsms_platform_target` | 服务端/客户端平台目标：主体、地区、协议版本、连接/网络/安全参数、凭据引用、车辆范围、消息映射、准入状态、启停、最近连通性测试/证书到期 | `uk_pt_target_id(target_id)`、`uk_pt_role_code(platform_role,code)`、`idx_pt_role_type`、`idx_pt_region`、`idx_pt_status` |
| `rsms_platform_credential` | 凭据配置：AES-GCM 密文、密钥引用、IV、脱敏值、是否配置；不存明文 | `uk_pc_ref(credential_ref)` |
| `rsms_vehicle_access` | 车辆准入：vin、车型、动力类型、终端、企业归属、地区、准入状态、协议版本、生效/失效时间、最近上报状态/采样/接收/转发/确认时间、异常原因 | `uk_va_vin(vin)`、`idx_va_status_region`、`idx_va_report_status`、`idx_va_model_terminal` |
| `rsms_vehicle_target` | 车辆-平台目标关联（active/有效期/协议/准入） | `uk_vt_vin_target(vin,target_id)`、`idx_vt_target`、`idx_vt_vin_active` |
| `rsms_vehicle_access_history` | 车辆准入与目标关联历史快照（ACCESS/TARGET，可回退追溯） | `idx_vah_vin_time(vin,changed_at)`、`idx_vah_type` |
| `rsms_message` | 监管报文：原始 `raw_payload` LONGBLOB + `raw_hex`、解析 JSON、raw/derived 分列、协议版本、命令/消息类型、VIN、采样/接收时间、校验状态/错误、重复/乱序/迟到标识、trace/上游 message_id、`dedup_key`、`sample_key` | `uk_msg_message_id`、`uk_msg_dedup_key(dedup_key)`、`idx_msg_vin_time`、`idx_msg_type_time`、`idx_msg_validation`、`idx_msg_trace`、`idx_msg_receive_time` |
| `rsms_message_anomaly` | 异常队列：解析失败/校验错误/异常值/无效值/缺字段/不支持版本/准入/适用性/重复/乱序/迟到等；保留原始 bytes/hex，不静默丢弃 | `uk_anomaly_id`、`idx_anomaly_message`、`idx_anomaly_vin_type`、`idx_anomaly_time`、`idx_anomaly_severity` |
| `rsms_target_delivery` | 逐目标投递状态机：PENDING/SENDING/SENT/ACKED/REJECTED/FAILED/UNKNOWN、错误、重试次数/下次重试、发送/确认时间、ackCode、acked、trace、关联报文/补报任务 | `uk_td_delivery_id`、`uk_td_delivery_key(delivery_key)`、`idx_td_message`、`idx_td_target_status`、`idx_td_vin_status`、`idx_td_retry(status,next_retry_time)`、`idx_td_resend`、`idx_td_trace` |
| `rsms_resend_task` | 补报任务：vin/时间范围/messageIds/targetIds/原因/状态/总数/成功（仅 ACKED）/失败/内部发送未确认/不可补数量/操作者/起止时间/lastError/trace | `uk_rt_task_id`、`idx_rt_vin_status`、`idx_rt_created` |
| `rsms_resend_task_item` | 补报明细：逐报文/目标结果、是否可补、不可补原因、状态、错误、尝试次数/时间、关联 delivery | `idx_rti_task`、`idx_rti_message_target`、`idx_rti_status` |
| `rsms_alarm_event` | 报警事件：类型（HIGHEST_LEVEL/GENERAL_FLAG/THERMAL_EVENT/FAULT_LIST）、等级 0~4、通用标志/故障位/故障码、状态 OPEN/CLEARED、发生/解除/最近时间、前后数据、关联报文、转发/确认状态与时间、人工处理标记、trace | `uk_ae_alarm_id`、`idx_ae_vin_level`、`idx_ae_status`、`idx_ae_delivery`、`idx_ae_handled`、`idx_ae_type_time` |
| `rsms_alarm_handling` | 报警处理记录（操作者/时间/note/handled），与原始报警事实/监管回执分离 | `idx_ah_alarm_time` |
| `rsms_monitoring_window` | 下高压 1h 监测窗口（LOW_VOLTAGE_1H）与 3/4 级报警监测窗口（ALARM_3_4 / ALARM_3_4_LOW_VOLTAGE）：起止时间、采样间隔、样本数、首末样本时间、覆盖满足、状态、关联报文 | `uk_mw_window_id`、`idx_mw_vin_kind(vin,kind,status)`、`idx_mw_time` |
| `rsms_monitoring_sample` | 监测窗口时序样本：报文、采样时间、间隔、电池/温度原始衍生数据、报警等级 | `idx_ms_window_time`、`idx_ms_message` |
| `rsms_inspection_report` | 检测报告：标准版本、测试对象、车型、环境、用例、结果、证据、缺陷、报告文件、类型 INTERNAL/PLATFORM_JOINT/THIRD_PARTY | `uk_ir_report_id`、`idx_ir_type_result`、`idx_ir_standard_model` |
| `rsms_audit_log` | 审计日志：操作者、动作、对象类型/ID、前后值（脱敏）、结果、错误、trace、操作时间 | `uk_al_audit_id`、`idx_al_object`、`idx_al_operator_time`、`idx_al_action` |

## 关键设计说明

1. **去重与最新状态**：`rsms_message.dedup_key` = 原始报文 SHA-256（唯一键，幂等）；`sample_key` = `VIN|消息类型|采样时间`。
   解析后若采样时间早于车辆 `last_sampling_time` 或相同采样时间内容冲突，设置 `out_of_order_flag/late_flag` 并记录异常，
   **不覆盖**较新采样状态（`rsms_vehicle_access.last_sampling_time/last_message_id`）。重复报文不新增记录，记录
   `DUPLICATE_MESSAGE`（handling_status=`IGNORED_IDEMPOTENT`）。
2. **原始值/衍生值**：`rsms_message.raw_fields_json`、`derived_fields_json`、`raw_vs_derived_json` 分别保存；
   `raw_vs_derived_json` 中每字段含 `raw/rawHex/derived/unit/quality`，特殊值 0xFE/0xFF 标记 `ABNORMAL/INVALID` 且 `derived=null`。
3. **逐目标投递**：`delivery_key = messageId:targetId:kind:resendTaskId` 唯一键防重复初始化；`acked=1/ack_time`
   仅在协议定义的有效成功确认（0x01）时写入；内部发送成功/无确认仅 `SENT`/`UNKNOWN`，不写 `acked=1`。
4. **补报**：任务状态机 PENDING/RUNNING/COMPLETED/PARTIAL_SUCCESS/FAILED/NO_RESENDABLE；`success_count` 仅统计
   `ACKED`；`sent_count` 统计 `SENT/UNKNOWN`；`not_resendable_count` + 明细 `not_resendable_reason` 记录超 7d/缺失/
   覆盖/重复/目标不可用原因。调度器按 `status in (PENDING,FAILED,UNKNOWN) + next_retry_time` 退避重试并刷新任务。
5. **报警与监测**：报警事件与处理记录分表；`handled/handled_time` 仅为人工处理标记，不改变 `status/occurred_time/
   cleared_time/before_data_json/after_data_json/delivery_status/ack_*`；监测窗口/样本独立保存下高压 1h 与 3/4 级报警
   时序数据，保留原始报文引用。
6. **凭据**：`rsms_platform_credential.cipher_text` 为 AES-GCM 密文（主密钥来自环境/配置，不落库、不落日志），
   `masked_value` 仅末 4 位掩码；平台接口只返回 `credentialConfigured/credentialMasked`。
7. **历史与版本**：平台配置更新使用 `row_version` 乐观锁；车辆准入/目标变更追加 `rsms_vehicle_access_history` 快照；
   `rsms_message.protocol_version` + 解析 JSON 保留原版本字段解释，平台配置切换协议版本不影响历史报文。
8. **静态检查**：测试 `SchemaAndMapperStaticTest` 校验 SQL 表/列/索引/唯一键、PO `@TableName` 与字段映射（camel→snake）、
   Mapper 继承 `BaseMapper`、配置文件与文档存在性（不依赖真实 MySQL）。
