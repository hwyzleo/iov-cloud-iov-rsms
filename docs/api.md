# IOV-RSMS 后台管理 API 说明（/api/mpt/rsms/v1）

统一前缀 `/api/mpt/rsms/v1`，供 EDD-MPT / MPT-UI 调用。统一响应信封沿用云服务 `ApiResponse`：
`{ code, message, data, traceId, timestamp }`（成功 `code` 为平台成功码；业务失败仍为信封 + 错误码 `610xxx`）。
分页响应 `data` 统一为 `PageView`：`{ total, pageNum, pageSize, records }`。时间字段为 UTC ISO-8601。

> 权限点与共享契约（VFR-12-004 §3）完全一致，共 31 个，无新增/缺失；`@RequiresPermissions` 精确标注在每个端点。
> 凭据仅写不读：请求可传 `credentialRef`/`credentialValue`（`credentialValue` 仅写入并加密），响应只返回
> `credentialConfigured` 与 `credentialMasked`，绝不明文回显/落日志。

## 1. 服务端平台 `/server-platforms`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/server-platforms` | `iov:rsms:serverPlatform:list` | 分页列表；query: `pageNum,pageSize,keyword,regionCode,enabled,accessStatus` |
| GET | `/server-platforms/{id}` | `iov:rsms:serverPlatform:query` | 详情（含 `credentialConfigured/credentialMasked`、最近测试/连通时间） |
| POST | `/server-platforms` | `iov:rsms:serverPlatform:add` | 新增；body: `name, code, regionCode, protocolVersion, endpointUrl, credentialRef, credentialValue?, vehicleScope, messageMapping, enabled, accessStatus, connectionParams?, networkParams?, securityParams?, certExpireTime?` |
| PUT | `/server-platforms/{id}` | `iov:rsms:serverPlatform:edit` | 修改（可带 `rowVersion` 乐观锁，冲突返回 610003） |
| DELETE | `/server-platforms/{id}` | `iov:rsms:serverPlatform:delete` | 逻辑删除 |
| POST | `/server-platforms/{id}/action/test` | `iov:rsms:serverPlatform:test` | 连通性测试，返回 `{success, message, testedAt}`；失败返回诊断信息并记录 `lastTest*` |

## 2. 客户端平台 `/client-platforms`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/client-platforms` | `iov:rsms:clientPlatform:list` | 分页列表；参数同服务端并增加 `platformType`（`NATIONAL`/`LOCAL`） |
| GET | `/client-platforms/{id}` | `iov:rsms:clientPlatform:query` | 详情 |
| POST | `/client-platforms` | `iov:rsms:clientPlatform:add` | 新增；body 增加 `platformType`（必填）与 `username` |
| PUT | `/client-platforms/{id}` | `iov:rsms:clientPlatform:edit` | 修改 |
| DELETE | `/client-platforms/{id}` | `iov:rsms:clientPlatform:delete` | 逻辑删除 |
| POST | `/client-platforms/{id}/action/test` | `iov:rsms:clientPlatform:test` | 连通性测试 |

平台对象字段：`id/targetId,name,code,platformRole,platformType,regionCode,protocolVersion,endpointUrl,username,
credentialConfigured,credentialMasked,connectionParams,networkParams,securityParams,vehicleScope,messageMapping,
accessStatus,enabled,lastTestTime,lastTestSuccess,lastTestMessage,lastConnectedTime,certExpireTime,rowVersion,times`。
`vehicleScope` JSON 支持 `{"mode":"ALL"}` 或 `{"vins":[...]}`/`{"regions":[...]}`/`{"enterpriseCodes":[...]}`；
`messageMapping` JSON 支持 `messageTypes`/`commandFlags`/`excludeMessageTypes`/直接类型布尔键，以及平台扩展/模拟配置
（`adapter: SIMULATED|HTTP`、`simulateDelivery: SENT|ACK|ACKED|REJECTED|FAILED|UNKNOWN|INVALID_ACK`、
`simulateTestSuccess`、`simulateTestMessage`）；未取得地方规范时不新增/不猜解任何地方字段。

## 3. 上报车辆 `/vehicles`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/vehicles` | `iov:rsms:vehicle:list` | 分页：`pageNum,pageSize,vin,modelCode,terminalId,regionCode,accessStatus,reportStatus` |
| GET | `/vehicles/{vin}` | `iov:rsms:vehicle:query` | 详情：基础+准入+`targets` 目标关联+最近采样/接收/转发/确认时间+`abnormalReason`+`history` |
| GET | `/vehicles/{vin}/history` | `iov:rsms:vehicle:query` | 准入/目标关联历史（ACCESS/TARGET 快照） |
| POST | `/vehicles` | `iov:rsms:vehicle:add` | 新增/登记准入：`vin,modelCode,powerType,terminalId,enterpriseCode,regionCode,protocolVersion,accessStatus,effectiveFrom,effectiveTo?,targetIds` |
| PUT | `/vehicles/{vin}` | `iov:rsms:vehicle:edit` | 维护准入/目标关系/协议版本/生效时间（保留历史，可切回旧版本；`rowVersion` 乐观锁） |
| GET | `/vehicles/export` | `iov:rsms:vehicle:export` | 按过滤条件返回列表 JSON（供前端生成 CSV），记录导出审计 |

## 4. 国标消息历史 `/messages`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/messages` | `iov:rsms:message:list` | 分页：`pageNum,pageSize,vin,messageType,protocolVersion,samplingTimeStart,samplingTimeEnd,targetId,deliveryStatus,errorCode,keyword` |
| GET | `/messages/{id}` | `iov:rsms:message:query` | 详情：`rawPayloadHex/rawPayloadBase64/rawPayloadLength`、`parsedFields`（rawFields/derivedFields/rawVsDerived）、`rawVsDerivedMarked`、`anomalies`、`deliveryRecords`（=jumps，逐目标状态/应答码/重试/trace）、`resendTasks` |
| GET | `/messages/export` | `iov:rsms:message:export` | 过滤导出列表 JSON（记录导出审计，最大导出行数 `rsms.ops.export-max-rows`） |

`messageType` 取值：`LOGIN/REALTIME/RESEND/LOGOUT/PLATFORM_LOGIN/PLATFORM_LOGOUT/HEARTBEAT/TIME_SYNC/
ACTIVATION/ACTIVATION_ACK/KEY_EXCHANGE/QUERY/SETTING/CONTROL/CUSTOM/UNKNOWN`；`validationStatus`：`VALID/WARNING/INVALID/DUPLICATE`。

## 5. 补报任务 `/resend-tasks`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| POST | `/resend-tasks` | `iov:rsms:message:resend` | 新建补报：body `{vin, messageIds?, startTime, endTime, targetIds?, reason}`；返回任务详情（`items` 逐报文/目标结果 + `unresendableRanges`） |
| GET | `/resend-tasks` | `iov:rsms:message:list` | 分页：`pageNum,pageSize,vin,status,targetId` |
| GET | `/resend-tasks/{id}` | `iov:rsms:message:query` | 任务详情（`items`、成功/失败/内部发送未确认/不可补数量与原因） |

约定：`successCount` 仅统计协议有效确认 `ACKED`；`sentCount` 为 `SENT/UNKNOWN`（内部发送/未知，未获平台确认）；
超 7d、报文缺失、原始报文缺失、已确认/重复覆盖、目标不可用记 `NOT_RESENDABLE` 与 `notResendableReason`
（`EXCEED_7_DAYS/MESSAGE_NOT_FOUND/MISSING_RAW_PAYLOAD/ALREADY_ACKED/DUPLICATE_RESEND/TARGET_UNAVAILABLE/
TARGET_PROTOCOL_MISMATCH/VIN_MISMATCH/NO_TARGET/NO_MESSAGES_IN_RANGE`）。

## 6. 国标报警历史 `/alarms`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/alarms` | `iov:rsms:alarm:list` | 分页：`pageNum,pageSize,vin,level,alarmType,occurStart,occurEnd,clearStart,clearEnd,deliveryStatus,handled` |
| GET | `/alarms/{id}` | `iov:rsms:alarm:query` | 详情：等级/类型/发生解除时间/`beforeData`/`afterData`/`relatedMessages`/`deliveryStatus`/`ackStatus`/`ackTime`/`handlingRecords`(=`handlings`)/`monitoringWindows` |
| POST | `/alarms/{id}/action/handle` | `iov:rsms:alarm:handle` | 标记处理：body `{handled, note}`；仅写入处理记录与 `handled/handledTime`，不改原始报警事实、发生/解除时间、前后数据与监管回执 |
| GET | `/alarms/export` | `iov:rsms:alarm:export` | 过滤导出 JSON（记录审计） |

## 7. 国标检测报告 `/reports`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/reports` | `iov:rsms:report:list` | 分页：`pageNum,pageSize,standardVersion,testObject,modelCode,reportType,result,keyword` |
| GET | `/reports/{id}` | `iov:rsms:report:query` | 详情 |
| POST | `/reports` | `iov:rsms:report:add` | 新增：`standardVersion,testObject,modelCode,environment,cases,result,evidence,defects,reportFile,reportType(INTERNAL/PLATFORM_JOINT/THIRD_PARTY)` |
| PUT | `/reports/{id}` | `iov:rsms:report:edit` | 修改 |
| DELETE | `/reports/{id}` | `iov:rsms:report:delete` | 逻辑删除 |
| GET | `/reports/export` | `iov:rsms:report:export` | 过滤导出 JSON（记录审计） |

## 8. 运维总览 `/ops`

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/ops/overview` | `iov:rsms:vehicle:list`（复用，不新增权限点） | `platformConnectionStatus{total,connected,disconnected,platforms}`、`reportBacklog`、`failureRate`、`totalDeliveries/failedDeliveries`、`offlineVehicleCount/totalVehicles`、`certificateExpiringCount`、`resendTaskStats`、`messageCount/anomalyCount`、阈值 `offlineThresholdMinutes/certificateExpiryDays` |

## 9. 错误码 `RsmsErrorCode`（610xxx）

| 错误码 | 枚举 | HTTP 状态 | 说明 |
|---|---|---|---|
| 610001 | INVALID_ARGUMENT | 400 | 参数/格式/枚举/时间范围非法 |
| 610002 | NOT_FOUND | 404 | 资源不存在 |
| 610003 | CONFLICT | 409 | 编码/VIN/乐观锁冲突 |
| 610004 | DEPENDENCY_UNAVAILABLE | 503 | 依赖暂不可用 |
| 610005 | CREDENTIAL_INVALID | 400 | 凭据无效/主密钥缺失/解密失败 |
| 610006 | PERMISSION_DENIED | 403 | 无权限 |
| 610007 | VERSION_UNSUPPORTED | 400 | 协议版本不支持 |
| 610008 | DUPLICATE | 409 | 重复数据 |
| 610009 | RESEND_NOT_ALLOWED | 400 | 不允许补报 |
| 610010 | INTERNAL_ERROR | 500 | 内部错误 |

## 10. Kafka / VAGW 契约（共享契约 §2）

- 上行消费 `vagw.rsms.uplink`（Key=VIN，Value=`VehicleMessageEnvelope` bytes）；下行生产 `iov.rsms.downlink`（Key=VIN）；
  DLQ：`vagw.rsms.dlq.up` / `vagw.rsms.dlq.down`；消费组默认 `iov-rsms-uplink`（可配置）。
- 校验 `service=vehicle.rsms`、`protocol_version=rsms-v1`、上行 `payload_type=rsms.uplink`（下行 `rsms.downlink`）、
  payload 非空/尺寸、`expire_at_ms` 未过期、`message_id` 非空、Kafka Key(VIN) 与 `Envelope.vin` 一致；payload 原始
  GB/T bytes 不修改；非法 Envelope 记异常队列并转 DLQ；处理异常记异常队列/DLQ 且不阻塞后续消息。
