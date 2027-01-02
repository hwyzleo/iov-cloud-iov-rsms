# IOV-RSMS 后台管理 API 说明（/api/mpt/rsms/v1，V2 语义纠正）

统一前缀 `/api/mpt/rsms/v1`，供 EDD-MPT / MPT-UI 调用。响应信封沿用云服务 `ApiResponse`
`{ code, message, data, traceId, timestamp }`；错误码 `610xxx`；分页 `data` 为 `PageView`
`{ total, pageNum, pageSize, records }`；时间 UTC ISO-8601。

> **Long 型 ID 统一字符串约定**：管理 API（`/api/mpt/rsms/v1/**`）响应中所有 Long 型 ID 一律输出为 JSON string
> （如 19 位雪花 ID `"2138628737221005313"`），包括单值 `id`、`serverPlatformId`、`clientPlatformId`、
> `targetId`、`targetIds`、`clientPlatformIds`、`vehicleId`、`messageId`、`messageIds`、`sourceMessageId`、
> `triggeredByMessageId`、`lastMessageId`、`resendTaskId`、`taskId`、`deliveryId`、`relatedMessageIds`、
> `alarmEventId`、`reportId`、`alarmId`、`objectId`、`commandId`，以及列表/分页/详情/导出/options/status
> 与模拟器代理 `frames`/`export` 中的 `id`；数组/集合中的 ID 逐项字符串化。前端请始终按字符串使用 ID，
> 不要用 JS Number 解析或回传；路径参数直接使用字符串 ID 即可（服务端正确绑定为 Long）。
> 普通数值字段不受影响、仍为 JSON number：`PageView.total`、`totalReceived` 等统计计数、`port`、
> `rowVersion`、`accountCount`、`connectionCount`、`delayMs`、`rateLimitMaxPerWindow`、`rateLimitWindowMs`、
> `retentionDays`、`timestamp`（`ApiResponse` 毫秒时间）等；`Integer`/`Short`/`BigDecimal`/`Double`
> 与时间 ISO 字符串保持原类型。
>
> 示例：`{"code":"000000","data":{"id":"2138628737221005313","port":32960,"connectionCount":2,"rowVersion":1,"total":11}}`。

> 语义（CR-001 修订 + CR-002）：**服务端平台** = 国标/地标/企标监管平台配置（数据接收方）；
> **客户端平台** = 企业侧接入客户端实例（数据发送方），每个实例绑定一个 `server_platform_code`，
> 拥有 `unique_code`、账号、登录历史、会话状态与命令。车辆目标关联改为客户端平台实例 numeric id。
> 权限点保持 31 个不变；凭据/密码/密钥只写不读、响应脱敏。

## 1. 服务端平台 `/server-platforms`
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/server-platforms` | `iov:rsms:serverPlatform:list` | 分页：`pageNum,pageSize,keyword,type,enabled,accessStatus` |
| GET | `/server-platforms/options` | `iov:rsms:serverPlatform:list` | 启用/未删除下拉：`{id,code,name,type,url,port,protocol,enabled}` |
| GET | `/server-platforms/{id}` | `iov:rsms:serverPlatform:query` | 详情 |
| POST | `/server-platforms` | `iov:rsms:serverPlatform:add` | 新增；body: `code,name,type(1 国标/2 地标/3 企标，别名 NATIONAL/LOCAL/ENTERPRISE),url,port,protocol,readWriteSync,heartbeat,description,enabled,accessStatus,credentialRef?,credentialValue?,connectionParams?,networkParams?,securityParams?,certExpireTime?,rowVersion?` |
| PUT | `/server-platforms/{id}` | `iov:rsms:serverPlatform:edit` | 修改（`rowVersion` 乐观锁，冲突 610003） |
| DELETE | `/server-platforms/{id}` | `iov:rsms:serverPlatform:delete` | 逻辑删除 `row_valid=0` |
| POST | `/server-platforms/{id}/action/test` | `iov:rsms:serverPlatform:test` | TCP 连通性测试，回写 `lastTest*`，返回 `{success,message,testedAt}` |
| GET | `/server-platforms/{id}/status` | `iov:rsms:serverPlatform:query` | `{id,code,name,runState,connectionCount,lastConnectedTime,lastTestTime,lastTestSuccess,lastTestMessage,diagnostics}` |

`ServerPlatformView`：`id,code,name,type,typeName,url,port,protocol,readWriteSync,heartbeat,description,enabled,accessStatus,runState,connectionCount,lastTestTime,lastTestSuccess,lastTestMessage,lastConnectedTime,diagnostics,certExpireTime,credentialRef,credentialConfigured,credentialMasked,connectionParams,networkParams,securityParams,rowVersion,createTime,updateTime`。
`credentialValue` 仅写不读，绝不出现在响应/审计明文。

**运行状态派生规则（列表/详情/status/options 统一）**：服务端平台是数据接收方，`runState/connectionCount/lastConnectedTime/diagnostics` 不读取也不回写
`tb_server_platform` 中从未更新的运行列，而是由该服务端平台 `code` 绑定的客户端平台实例（`row_valid=1`，`tb_client_platform`）实时派生，
逻辑由 `ServerPlatformRuntimeResolver` 统一提供，`/ops/overview` 的 `serverPlatforms[]` 复用同一规则：
- **eligible（启用且合格实例）**：`enable=true` 且 `accessStatus` 为空或 `APPROVED`（忽略大小写）；`SUSPENDED`/`REVOKED`/停用等仅计入绑定总数，不参与在线/异常/最近连接计算。
- `connectionCount` = eligible 中 `tb_client_platform_state.state=LOGGED_IN` 的实例数。
- `runState`：eligible 为空 → `UNKNOWN`；任一 eligible `LOGGED_IN` → `ONLINE`；否则任一 eligible `state=FAILED`，或无 state 且（`lastTestSuccess=false` 或该实例最近一条登录历史 `loginResult=0`）→ `DISCONNECTED`；否则 → `OFFLINE`（等待连接/登录）。
- `lastConnectedTime` = eligible 中 `state.connectedAt` 与 `client.lastConnectedTime` 所有非空值的最大值，无则 `null`。
- `lastError`：优先非空 `state.lastError`，否则取 `loginResult=0` 的最近登录失败历史 `description`（按 `loginTime`/`id` 最大）；错误文本经 `SensitiveDataMasker.sanitizeText` 脱敏并截断 ≤200 字符，不泄露口令/token/密钥。
- `diagnostics` 摘要包含稳定片段：`runState=<值>, 绑定实例数=<boundTotal>, 启用实例数=<eligibleCount>, 在线数=<onlineCount>, 异常数=<failedCount>, 最近错误=<脱敏 lastError 或 无>`；
  eligible 为空时附 `未绑定启用客户端实例`，否则附 `最近连接时间=<ISO 或 无>`；存在 `lastTestMessage` 时附脱敏截断后的 `最近测试=<...>`。
- 派生值仅在返回对象上覆盖（`create/update/list/detail/options/status` 返回值与 `OpsAppService.overview`），`update`/`testConnectivity` 仍只回写原有列（`lastTest*` 等），乐观锁与审计行为不变。

## 2. 客户端平台 `/client-platforms`
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/client-platforms` | `iov:rsms:clientPlatform:list` | 分页：`pageNum,pageSize,keyword,serverPlatformCode,uniqueCode,enable,accessStatus` |
| GET | `/client-platforms/{id}` | `iov:rsms:clientPlatform:query` | 详情 |
| POST | `/client-platforms` | `iov:rsms:clientPlatform:add` | body: `serverPlatformCode(必须存在且启用/可用),uniqueCode,collectFrequency,reportFrequency,encryptType(1~5),encryptKey?(只写),enable,hostname,description,vehicleScope?,messageMapping?,accessStatus?,rowVersion?` |
| PUT | `/client-platforms/{id}` | `iov:rsms:clientPlatform:edit` | 修改；`encryptKey` 为空保持原值；乐观锁 |
| DELETE | `/client-platforms/{id}` | `iov:rsms:clientPlatform:delete` | 逻辑删除 |
| POST | `/client-platforms/{id}/action/test` | `iov:rsms:clientPlatform:test` | 适配器测试（TCP 真实连通/平台登入测试；SIMULATED 模拟模式），回写 `lastTest*` |
| POST | `/client-platforms/{id}/action/enable` | `iov:rsms:clientPlatform:edit` | 启用并审计，返回详情 |
| POST | `/client-platforms/{id}/action/disable` | `iov:rsms:clientPlatform:edit` | 停用并审计，返回详情 |
| GET | `/client-platforms/{id}/accounts` | `iov:rsms:clientPlatform:query` | 账号列表（仅 `passwordConfigured`） |
| POST | `/client-platforms/{id}/accounts` | `iov:rsms:clientPlatform:edit` | body `{username,password(只写加密),useLimit,enable,sort,description}` |
| PUT | `/client-platforms/{id}/accounts/{accountId}` | `iov:rsms:clientPlatform:edit` | 修改；`password` 为空保持原值 |
| DELETE | `/client-platforms/{id}/accounts/{accountId}` | `iov:rsms:clientPlatform:edit` | 逻辑删除 |
| GET | `/client-platforms/{id}/login-history` | `iov:rsms:clientPlatform:query` | 分页 `pageNum,pageSize` |
| GET | `/client-platforms/{id}/session` | `iov:rsms:clientPlatform:query` | `{clientPlatformId,state,sessionId,remoteAddress,connectedAt,lastHeartbeatAt,lastLoginSn,failureCount,nextRetryAt,lastError,commands[]}` |
| GET | `/client-platforms/{id}/commands` | `iov:rsms:clientPlatform:query` | 分页 `pageNum,pageSize,status?,cmdType?` |
| POST | `/client-platforms/{id}/commands` | `iov:rsms:clientPlatform:edit` | body `{cmdType,payload?,traceId?}`；LOGIN/LOGOUT/HEARTBEAT 会即时经 TCP 执行并记录应答，其余入队 PENDING |

`ClientPlatformView`：`id,serverPlatformCode,serverPlatformName,uniqueCode,collectFrequency,reportFrequency,encryptType,encryptTypeName,encryptKeyConfigured,encryptKeyMasked,enable,hostname,description,vehicleScope,messageMapping,accessStatus,lastTestTime,lastTestSuccess,lastTestMessage,lastConnectedTime,certExpireTime,sessionState,session,accountCount,rowVersion,createTime,updateTime`。
`AccountView`：`id,clientPlatformId,username,passwordConfigured,useLimit,enable,sort,description,rowVersion,createTime,updateTime`（无 password 字段）。
`LoginHistoryView`：`id,clientPlatformId,username,hostname,loginTime,loginSn,loginResult,failureReason,failureCount,logoutTime,description`。
`CommandView`：`id,commandId,clientPlatformId,cmdType,payload,status,sentAt,ackAt,retryCount,error,traceId,createTime`。
`messageMapping.adapter` 支持 `TCP`（默认/生产）、`SIMULATED`（测试模拟）、`HTTP`（可选联调）；`TCP` 下 `encryptionRule` 可覆盖平台登入表29加密规则。
`vehicleScope`/`messageMapping` JSON 约定同 V1（`mode:ALL`、vins/regions/enterprises、messageTypes/commandFlags/excludeMessageTypes、simulate*）。

## 3. 上报车辆 `/vehicles`
| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/vehicles` | `iov:rsms:vehicle:list` | 分页过滤同 V1 |
| GET | `/vehicles/{vin}` | `iov:rsms:vehicle:query` | 详情：基础/准入/`session`/`targets`（新客户端平台字段）/`targetIds`/`clientPlatformIds`/`history` |
| GET | `/vehicles/{vin}/history` | `iov:rsms:vehicle:query` | 准入/目标关联历史快照 |
| POST | `/vehicles` | `iov:rsms:vehicle:add` | body 支持 `clientPlatformIds`（客户端平台实例 id 数组，兼容数字或字符串，响应统一为字符串数组）并兼容 `targetIds` 别名 |
| PUT | `/vehicles/{vin}` | `iov:rsms:vehicle:edit` | 维护准入/目标关联/协议版本/生效时间（乐观锁/历史保留） |
| GET | `/vehicles/export` | `iov:rsms:vehicle:export` | 过滤导出 JSON（审计） |
| GET | `/vehicles/{vin}/latest-state` | `iov:rsms:vehicle:query` | RS-C04 最新状态：按采样时间选择最新（不按接收顺序覆盖），返回 `rawFields/derivedFields/rawVsDerived/parsedFields/protocolVersion/samplingTime/receiveTime/messageId` |
| GET | `/vehicles/{vin}/trajectory` | `iov:rsms:vehicle:query` | RS-C04 时间范围轨迹：`startTime,endTime`（ISO-8601/毫秒）；返回位置原始/衍生字段、协议版本、采样时间 |
| GET | `/vehicles/{vin}/energy` | `iov:rsms:vehicle:query` | RS-C04 时间范围能源数据：总压/总流/SOC/电池最小并联单元电压与温度原始/衍生字段、协议版本、采样时间 |
| POST | `/vehicles/{vin}/commands` | `iov:rsms:vehicle:edit` | P0 车辆下行命令：body `{cmdType:QUERY/SETTING/CONTROL/ACTIVATION_ACK/KEY_EXCHANGE,protocolVersion?,parameterIds?,settings?[{parameterId,valueHex}],controlCommandId?,controlParametersHex?,activationStatus?,activationInfo?,keyType?,keyHex?,keyEnableTime?,keyExpireTime?,traceId?}`，生成真实 GB/T 下行帧并经 Kafka `iov.rsms.downlink` 下发，返回 CommandView |

车辆 `targets[]` 字段：`clientPlatformId,clientPlatformCode,uniqueCode,serverPlatformCode,serverPlatformName,protocolVersion,accessStatus,active,enabled,effectiveFrom,effectiveTo,targetId`（`clientPlatformId`/`targetId` 响应均为 string；`targetId` 仍为 numeric id 字符串兼容，前端按字符串使用）。
`target_id` 新语义 = `String.valueOf(tb_client_platform.id)`；旧数据迁移见 `docs/database.md`。

## 4. 消息/补报/报警/报告/运维
- `/messages`、`/resend-tasks`、`/alarms` 既有路径保留；`deliveryRecords/jumps` 增加 `clientPlatformId/clientPlatformCode/uniqueCode/serverPlatformCode/serverPlatformName`，`targetId` 保持 string 兼容。
- `/messages` 列表/导出/详情新增目标与投递摘要（列表与导出通过批量装配回填，避免逐条目标回查；详情复用同一装配逻辑）：
  - `targets[]`：按目标去重（`clientPlatformId` 非空用 `client:<id>`，否则 `targetId`；同一目标多次补发/重试合并为 1 项），字段 `targetId,clientPlatformId,clientPlatformCode,uniqueCode,serverPlatformCode,serverPlatformName,targetName,deliveryStatus,status,acked,ackCode,deliveryCount,lastSentTime,lastAckTime,errorMessage`。状态/确认字段取该目标最新一条投递（按 `createTime`、`id` 升序最后一条），`errorMessage` 取最近非空错误，`lastSentTime = max(sentTime,lastAttemptTime,ackTime)`，`lastAckTime = max(ackTime)`，`deliveryCount` 为该目标投递条数；`targetId`/`clientPlatformId` 均为字符串（`targetId` 非 numeric 保持原字符串）。
  - `deliveries[]`：精简投递摘要，包含 `deliveryId,messageId,resendTaskId,targetId,targetName,clientPlatformId,clientPlatformCode,uniqueCode,serverPlatformCode,serverPlatformName,deliveryKind,status,errorCode,errorMessage,retryCount,maxRetry,acked,ackCode,sentTime,ackTime,lastAttemptTime,createTime,updateTime`，不含原始报文大字段。
  - `deliveryStatus`：整条消息投递聚合状态：无投递为 `null`；全部 `ACKED` → `ACKED`；否则按 `FAILED` > `REJECTED` > `SENT` > `SENDING` > `PENDING` 优先级取首个命中；均未命中 → `UNKNOWN`。
  - 无投递（例如 `INVALID` 未转发）时 `targets=[]`、`deliveries=[]`、`deliveryStatus=null`，顶层不出现伪造目标。`targets` 非空时，首个目标的目标标识/平台字段与 `deliveryStatus` 同步写入消息顶层（不覆盖已有非空字段）以兼容旧前端/导出；`messageDetailView` 的 `deliveryRecords/jumps` 保持原样并新增同一组摘要字段。
- `/resend-tasks`：`targetIds` 为客户端平台实例 numeric id 字符串；`successCount` 仅统计协议有效确认 `ACKED`；无确认只记 `SENT/UNKNOWN`。
- `/alarms` 列表/导出/详情字段：`id`（数据库数字 id 字符串）、`alarmId`（业务报警 ID，`ALM...`）、`vin`、`alarmType`、`level`、`status`、`occurredTime`、`clearedTime`、`lastSeenTime`、`deliveryStatus`、`ackStatus`、`ackTime`、`handled`、`handledTime`、`messageId`、`relatedMessageIds`、`targets[]`、`traceId`、`createTime`、`updateTime`。
  - `targets[]`：由报警 `messageId` + `relatedMessageIds` 关联消息的投递批量装配而来（列表/导出一次批量查询 + 一次客户端平台回填 + 一次服务端平台字典查询，无 N+1）；字段与 `/messages` 的 `targets[]` 完全一致：`targetId,clientPlatformId,clientPlatformCode,uniqueCode,serverPlatformCode,serverPlatformName,targetName,deliveryStatus,status,acked,ackCode,deliveryCount,lastSentTime,lastAckTime,errorMessage`，按目标去重，状态/确认字段取该目标最新一条投递；无投递时 `targets=[]`。
  - `deliveryStatus/ackStatus/ackTime` 优先返回报警已有非空值；为空时在视图层由投递推导（`deliveryStatus` 按消息聚合规则回退，`ackStatus` 存在任一 `acked=true` 回退 `ACKED` 否则回退 `deliveryStatus`，`ackTime` 取投递 `ackTime` 最大值），不修改存储字段。
  - `/alarms/{id}` 详情额外返回：`beforeData/afterData/beforeDataJson/afterDataJson`（前数据来自历史时间窗 `occurredTime-30s ~ occurredTime` 的 `rsms_message`，非最近一条 derivedJson）、`relatedMessages`、`handlingRecords/handlings`、`monitoringWindows`、`deliveries`（完整投递字段，含 `acked/ackCode/errorCode/errorMessage/sentTime/ackTime` 等，与 `targets` 基于同一批投递装配）。
  - `/alarms/{id}` 与 `/alarms/{id}/action/handle` 的路径参数 `id` 支持业务 `alarmId`（如 `ALM...`）或数据库数字 `id`（如 `8`）；响应与处理记录/审计统一使用业务 `alarmId`。`handle` 响应为更新后的详情视图，`handled/handledTime` 更新但原始报警事实与监管回执字段保持不变。
- `/reports` 详情/新增/修改支持 `items` 数组：`itemCategory,itemType,itemCode,totalDataCount,errorDataCount,totalVehicleCount,errorVehicleCount,description`，写入 `rsms_inspection_report_item`；列表返回 `itemCount`，详情返回 `items`。
- `/reports/{id}`（`GET`/`PUT`/`DELETE`）路径参数支持业务 `reportId`（如 `RPT...`）或数据库数字 `id`（如 `4`）；响应、审计（`REPORT_UPDATE`/`REPORT_DELETE` 的 `objectId`）与 `items` 的子项 `reportId` 统一使用业务 `reportId`。列表/详情响应字段 `id` 仍为数据库数字 id 字符串、`reportId` 为业务编号；不存在的数字/非数字 key 返回 `610002`。`/reports/generate` 行为与返回 `reportId` 不变。
- `/reports/generate`（IOV-RSMS CR-006，从已有数据生成报告）：
  - `POST /api/mpt/rsms/v1/reports/generate`，权限复用 `iov:rsms:report:add`（不新增权限/菜单/DDL）。
  - 入参 `ReportGenerateCommand`：`vin?`、`modelCode?`、`protocolVersion?`、`timeRange?{from,to}`、`includeSimulator?`（默认 `true`）、`standardVersion?`（默认 `GB/T 32960.4-2025`）。`from/to` 支持 ISO-8601 或毫秒时间戳，含端点；`timeRange` 缺失时默认 `end=now`、`start=end-7天`；非法时间或 `from>to` 返回 HTTP 400 `610001`。`vin/modelCode/protocolVersion` 先 trim；`vin` 比较忽略大小写且精确匹配（非 `like`），`scope.vin` 保存 trim 后原样值。
  - 出参：`{reportId, result, summary}`；`summary` 含 `reportId,result,standardVersion,testObject,messageCount,anomalyCount,alarmCount,deliveryCount,caseStatus{PASS,PARTIAL,INSUFFICIENT},simulatorAvailable,simulatorMessage,generatedAt`；明细复用 `GET /reports/{id}`。
  - 聚合口径（全部只读，不修改/删除原始业务数据）：
    - 数据质量：消息按 `(sampling_time 落入范围) OR (sampling_time IS NULL AND receive_time 落入范围)` 查询，再按 `vin`/`modelCode`（`VehicleRepository.listVehicles` 解析车型 VIN 集合并与 vin 求交集；车型无车辆则消息为空）/`protocolVersion` 过滤；统计消息总数、按消息类型/协议版本/校验状态分布、VALID/WARNING/INVALID 占比、乱序/迟到/重复数；异常按范围内消息 ID 一次批量查询，按 `anomalyType/fieldName` 聚合 Top20（不输出原始明细/报文），统计异常数、异常值帧（distinct messageId）、异常车辆；空值/无效值率基于异常类型保守估算并标注 `rateBasis=ANOMALY_TYPE`。
    - 平台联调/转发：登录历史按 `login_time` 范围统计成功(`loginResult=1`)/失败(`loginResult=0`)；客户端平台状态快照统计当前在线(`LOGGED_IN`)数；范围内消息 ID 一次批量查询投递（消息为空不查），统计 `PENDING/SENDING/SENT/ACKED/REJECTED/FAILED/UNKNOWN` 分布、ACK 率、失败/拒绝数；补报任务取 `listAllTasks()` 后按 `createdAt/startTime/createTime` 任一落入范围（全空纳入）及 scope VIN 过滤，统计任务数、总/成功/失败/已发送/超期不可补数、成功率。
    - 监管事件覆盖：报警按 `occurred_time` 范围与 scope VIN 查询，统计报警总数、3/4 级报警数、已确认数（`ackStatus=ACKED` 或 `deliveryStatus=ACKED`）、前后数据均非空覆盖数、未确认/缺前后数据数；监测窗口取 `listAllWindows()` 后过滤与 `[from,to]` 有交集（`startTime<=to` 且 `endTime` 为空或 `>=from`）及 scope VIN，统计窗口数、kind 分布、required/actual 采样合计、coverage 满足数/覆盖率；0x03 补发数 = 范围内 `messageType=RESEND` 消息数。
    - 模拟器自验证（`includeSimulator=true` 时）：经既有 `SimulatorGateway` 调用 `/stats` 与 `/frames`（带 `vin?/startTime/endTime/pageSize=5`）；离线/404/4xx/非法/异常均不阻塞，`evidence.simulator={included:true,available:false,message:"模拟器数据未获取"}`；在线有数据仅保留安全统计摘要（不输出 token/原始报文/敏感字段）；`includeSimulator=false` 时 `evidence.simulator={included:false,available:false,message:"未启用模拟平台自验证"}` 且不产生模拟器 case/item。
  - 一致性 cases（写入 `cases` JSON 与 item，`itemCategory=CONSISTENCY,itemType=CASE,itemCode=<caseCode>`）：
    - `VEHICLE_LOGIN_LOGOUT`：LOGIN>0 且 LOGOUT>0→PASS；任一>0→PARTIAL；均 0→INSUFFICIENT。
    - `REALTIME_REPORT`：REALTIME>0 且 invalid=0 且异常帧=0→PASS；REALTIME>0→PARTIAL；0→INSUFFICIENT。
    - `DATA_RESEND`：RESEND>0 且 RESEND invalid=0 且无失败/未完成补报任务→PASS；RESEND>0 或补报任务>0→PARTIAL；均 0→INSUFFICIENT。
    - `FAULT_ALARM`：3/4 级报警>0 且 3/4 级前后数据覆盖数==3/4 级报警数→PASS；>0 否则→PARTIAL；0→INSUFFICIENT。
    - `ALARM_RESEND`：报警>0 且已确认数==报警数→PASS；>0 否则→PARTIAL；0→INSUFFICIENT。
    - `POWER_DOWN_MONITORING`：窗口>0 且全部有效覆盖满足（`coverageSatisfied=true` 且 actual>=required 若两者非空）→PASS；>0 否则→PARTIAL；0→INSUFFICIENT。
    - `PLATFORM_LOGIN_LOGOUT`：成功>0 且失败=0→PASS；成功>0→PARTIAL；成功=0→INSUFFICIENT。
    - `PLATFORM_FORWARD`：投递>0 且全部 ACKED→PASS；投递>0 否则→PARTIAL；0→INSUFFICIENT。
    - `SIMULATOR_SELF_CHECK`（仅 `includeSimulator=true`）：不可用/无数据→INSUFFICIENT（`message`/description 含「模拟器数据未获取」）；在线有数据且 invalid=0 且 warning=0→PASS；在线有数据否则→PARTIAL。
  - 报告 `result`：任一 case `INSUFFICIENT`→`PENDING`；否则任一 case `PARTIAL` 或存在 INVALID/WARNING 消息、异常帧/异常、乱序/迟到/重复、失败/拒绝投递、失败登录、失败/未完成补报任务、模拟器 warning/invalid→`PARTIAL`；否则全部 PASS 且无异常→`PASS`。无数据范围仍生成报告：适用 cases 全部 `INSUFFICIENT`、`result=PENDING`、items 计数为 0 并标注证据不足，不伪造。
  - 落库字段：`standardVersion` 入参 trim 或默认值；`testObject` 优先 vin，其次 `"车型 "+modelCode`，否则 `"全部车辆"`；`modelCode` 入参或 vin 对应车辆 `modelCode`；`reportType` 恒 `INTERNAL`；`reportFile=null`；`environment/cases/evidence/defects` 均为合法 JSON 字符串（defects 为 `{code,message,caseCode?}` 数组）；items 覆盖 `DATA_QUALITY(MESSAGE_TOTAL/FIELD_ANOMALY/ORDERING)`、`PLATFORM_JOINT(FORWARD_DELIVERY/PLATFORM_LOGIN/RESEND_TASK)`、`ALARM_MONITOR(ALARM_EVENT/MONITORING)`、`SIMULATOR(SELF_CHECK)`、`CONSISTENCY(CASE)`。
  - 审计：写入报告与 items 后记录 `REPORT_GENERATE`（`objectType=REPORT`、`objectId=reportId`、`afterValue` 含 `reportId/result/scope/params(vin,modelCode,protocolVersion,includeSimulator,timeRange)/messageCount/anomalyCount/itemCount`，不含敏感字段）。
- `/ops/overview`：新增 `serverPlatforms`、`vehicleSessions`；`platformConnectionStatus.platforms` 为客户端平台实例会话状态列表；`serverPlatforms[]` 的 `runState/connectionCount/lastConnectedTime/diagnostics` 与 `/server-platforms` 同源派生。
- `/messages` messageType 取值沿用：`LOGIN/REALTIME/RESEND/LOGOUT/PLATFORM_LOGIN/PLATFORM_LOGOUT/HEARTBEAT/TIME_SYNC/ACTIVATION/ACTIVATION_ACK/KEY_EXCHANGE/QUERY/SETTING/CONTROL/CUSTOM/UNKNOWN`。

## 5. 错误码 `RsmsErrorCode`（610xxx）
| 错误码 | 枚举 | HTTP | 说明 |
|---|---|---|---|
| 610001 | INVALID_ARGUMENT | 400 | 参数/格式/枚举/时间范围非法 |
| 610002 | NOT_FOUND | 404 | 资源不存在 |
| 610003 | CONFLICT | 409 | 编码/unique_code/乐观锁冲突 |
| 610004 | DEPENDENCY_UNAVAILABLE | 503 | 依赖暂不可用 |
| 610005 | CREDENTIAL_INVALID | 400 | 凭据/密钥无效/主密钥缺失/解密失败 |
| 610006 | PERMISSION_DENIED | 403 | 无权限 |
| 610007 | VERSION_UNSUPPORTED | 400 | 协议版本/加密方式不支持 |
| 610008 | DUPLICATE | 409 | 重复数据 |
| 610009 | RESEND_NOT_ALLOWED | 400 | 不允许补报 |
| 610010 | INTERNAL_ERROR | 500 | 内部错误 |
| 610011 | PLATFORM_BINDING_INVALID | 400 | 客户端平台绑定的服务端平台不存在或不可用 |
| 610012 | CRYPTO_UNSUPPORTED | 400 | 加密/签名算法不支持或密钥未配置 |
| 610013 | DOWNLINK_UNSUPPORTED | 400 | 下行命令/协议版本不支持 |
| 610014 | TCP_CONNECTION_FAILED | 400 | 平台间 TCP 连接/登入失败 |

## 6. Kafka / VAGW 契约
- 上行 `vagw.rsms.uplink`（Key=VIN，Value=`VehicleMessageEnvelope` bytes，payload_type=rsms.uplink）；
- 下行 `iov.rsms.downlink`（Key=VIN，Value=Envelope bytes，payload_type=rsms.downlink）；DLQ `vagw.rsms.dlq.up` / `vagw.rsms.dlq.down`；
- 平台侧收到车辆上行（登入/心跳/校时/激活/密钥交换/实时/补发）按协议生成应答帧（0x01 成功/错误码）经 `iov.rsms.downlink` 返回；下行车辆命令（0x80/0x81/0x82/0x0A/0x0B）上行应答按应答标志匹配后 ACKED。
- Envelope 校验沿用 service/protocol_version/payload_type/非空/大小/过期/message_id/Key=VIN 一致性。

## 7. 模拟器代理 `/simulator`（IOV-RSMS CR-004）
IOV-RSMS 后端以内网 HTTP 代理模拟器查询/配置 API（默认 `rsms.simulator.base-url=http://iov-rsms-simulator:18089`，实际路径 `/api/rsms-sim/v1/**`），
通过 Nacos/环境变量配置地址、`rsms.simulator.api-token`（仅经请求头 `X-Simulator-Token` 发送，不暴露前端、不落日志/响应/异常消息）与连接/读取超时
（`connect-timeout-ms` 2000 / `read-timeout-ms` 3000）。所有接口沿用统一 `ApiResponse` 信封（`data` 为 Map，HTTP 200 业务态）。

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/simulator/status` | `iov:rsms:simulator:list` | 在线 `{online:true,config:{...脱敏},stats:{...},checkedAt}`；离线 `{online:false,message:"模拟器未运行或不可达",config:null,stats:null,checkedAt}` |
| GET | `/simulator/config` | `iov:rsms:simulator:query` | 在线 `{online:true,config:{...脱敏}}`；离线 `{online:false,message,config:null}` |
| PUT | `/simulator/config` | `iov:rsms:simulator:config` | 修改 `policy`（SUCCESS/ERROR/VIN_DUPLICATE/NO_RESPONSE/INVALID_ACK/DELAY/REJECT/RATE_LIMIT/DISCONNECT/IGNORE）、`delayMs(>=0)`、`rateLimitMaxPerWindow(>=0)`、`rateLimitWindowMs(>=1)`、`invalidFrameAction(IGNORE/DISCONNECT)`；非法参数返回 610001 |
| GET | `/simulator/stats` | `iov:rsms:simulator:query` | 在线 `{online:true,stats:{...},checkedAt}`；离线 `{online:false,message,stats:null}` |
| GET | `/simulator/frames` | `iov:rsms:simulator:query` | 参数 `pageNum,pageSize,vin,messageType,protocolVersion,validationStatus,sourceIp,startTime,endTime`（时间 ISO-8601）；在线 `{online:true,records,total,pageNum,pageSize}`；离线空列表 |
| GET | `/simulator/frames/{id}` | `iov:rsms:simulator:query` | 在线 `{online:true,frame:{...}}`；不存在/4xx `{online:true,frame:null,notFound:true,message}`；离线 `{online:false,message,frame:null}` |
| GET | `/simulator/check-results` | `iov:rsms:simulator:query` | 参数 `vin,validationStatus,messageType`（映射模拟器 `/validation`）；在线 `{online:true,records}`；离线空列表 |
| GET | `/simulator/sessions` | `iov:rsms:simulator:query` | 在线 `{online:true,records}`（`username` 服务端兜底脱敏）；离线空列表 |
| GET | `/simulator/export` | `iov:rsms:simulator:query` | 参数 `vin,messageType,validationStatus,protocolVersion,sourceIp,startTime,endTime`；模拟器仅接收前三项，后端按 `protocolVersion/sourceIp/receivedAt` 做内存过滤；在线 `{online:true,records}`；离线空列表 |

- **离线契约**：模拟器未部署、连接拒绝、超时、5xx、非 JSON、信封缺 `data` 均返回 HTTP 200 且 `online=false`（消息 `模拟器未运行或不可达`），不抛 500、不影响其他接口；4xx（404/400）按 `notFound/invalid` 返回在线业务态。
- **ID 规范化**：模拟器侧 `frame.id` 为 Long，代理响应 `frames.records[].id`、`frames/{id}.frame.id`、`check-results.records[].id`、`export.records[].id` 统一输出为 JSON string（19 位雪花 ID 不丢精度）；`sessionId`/`vin` 等保持字符串，`total/pageNum/pageSize/responseAckCode/delayMs/port` 等普通数值保持 number。
- **脱敏**：`config` 仅返回白名单字段（`policy,delayMs,rateLimitMaxPerWindow,rateLimitWindowMs,invalidFrameAction,host,port,protocolVersion,expectedUniqueCodes,expectedUsername,expectedPasswordConfigured,persistenceEnabled,tablePrefix,retentionDays`）；`expectedUniqueCodes` 逗号逐项首尾脱敏、`expectedUsername` 保留首尾（长度<=2 为 `***`、未配置为 `未配置`）；`apiToken/api_token/password/expectedPassword` 等字段直接删除/不返回，会话 `username` 兜底脱敏。
- **审计**：`PUT /simulator/config` 在线成功时调用 `AuditService.success(operator,"SIMULATOR_CONFIG_UPDATE","SIMULATOR","default",before,after)` 写入 `rsms_audit_log`，`before/after` 仅含上述 5 个可编辑字段（脱敏快照），`operator` 取自 `OperatorResolver.currentOperator()`；同时保留 `@Log(title="模拟器配置", businessType=UPDATE, excludeParamNames={"token","apiToken","password","expectedPassword"})`。离线不写成功审计。

## 8. 行政区划选项 `/regions/options`（IOV-RSMS CR-005）

| 方法 | 路径 | 权限点 | 说明 |
|---|---|---|---|
| GET | `/regions/options` | 登录态 + 以下任一：`iov:rsms:vehicle:list`、`iov:rsms:serverPlatform:list`、`iov:rsms:clientPlatform:list` | 行政区划下拉选项（省/市/县），按 `code` 升序；**不新增权限点** |

**请求参数**（query）：

| 参数 | 必填 | 说明 |
|---|---|---|
| `level` | 是 | 层级：`PROVINCE`/`CITY`/`COUNTY`（trim + 忽略大小写）；缺失/非法返回 HTTP 400 `610001` |
| `parentCode` | 否 | 6 位上级区划码：`CITY` 传省码（如 `440000`），`COUNTY` 传市码（如 `440300`）；`PROVINCE` 忽略该参数；`CITY`/`COUNTY` 为空/空白返回空数组 `[]`；非空但非 6 位数字返回 HTTP 400 `610001` |
| `keyword` | 否 | 关键字，trim 后大小写不敏感模糊匹配 `code`/`name`/`fullName`；空/空白不过滤 |
| `limit` | 否 | 默认 20；`<=0` 按 20；`>50` 截断为 50 |

**权限语义**：使用框架 `@RequiresPermissions(value={三个列表权限}, logical=Logical.OR)`（由 `PreAuthorizeAspect` 切面校验），与契约 `hasAnyAuthority` 语义等价；未登录或无任一权限返回 HTTP 403 + `610006`。

**响应**：`ApiResponse<List<RegionOption>>`，HTTP 200；元素字段：

`code`(6 位)、`name`、`fullName`、`level`、`parentCode`(6 位，省级为 null)、`provinceCode`(6 位)、`cityCode`(6 位，省级为 null)、`provinceName`、`cityName`(省级为 null)。

- 数据源：Feign 调用 EDD-DICT `DictionaryService#getDictionary("province"/"city"/"county")` 组装；不调用 IOV-ES。
- 代码统一 6 位：省 `2 位码+"0000"`（`11`→`110000`），市 `4 位码+"00"`（`4403`→`440300`），县 6 位原样（`440305`→`440305`）；字典 items 中的 String/Number 字段安全转字符串。
- `fullName` 规则：省为名称；市为 `省 市`；县为 `省 市 县`；市名为 `市辖区`/`县`/`省直辖县级行政区划`/`自治区直辖县级行政区划` 或与省同名时省略市段（如北京市 `市辖区` 的 `fullName=北京市`，南山区 `fullName=广东省 深圳市 南山区`）。
- 虚拟县级节点：无真实县级子节点的地级市合成 `level=COUNTY`、`code=4 位市码+"00"`（如东莞市 `441900`）、`parentCode=对应 6 位市码`、`name/fullName=市级名称/fullName`，保证前端选到区县不空。
- `CITY` 过滤匹配 `parentCode` 前 2 位（6 位省码 `44xxxx` → 市级 `44xx` 区划）；`COUNTY` 过滤匹配 `parentCode` 前 4 位（6 位市码 `4403xx` → 县级 `4403xx`）。

示例：`GET /regions/options?level=COUNTY&parentCode=440300&keyword=南山&limit=20`

```json
{"code":"000000","message":"成功","data":[{"code":"440305","name":"南山区","fullName":"广东省 深圳市 南山区","level":"COUNTY","parentCode":"440300","provinceCode":"440000","cityCode":"440300","provinceName":"广东省","cityName":"深圳市"}],"traceId":null,"timestamp":1735689600000}
```

**缓存与降级**：
- 缓存分层：本地内存目录快照 TTL 10min → Redis `iov:rsms:region:catalog` 完整快照 JSON（含 `version`/`loadedAt`/`nodes`，物理及逻辑 TTL 1h）→ EDD-DICT 三字典。本地命中不读 Redis/不打 Feign；本地过期后 Redis 有效则回填本地；Redis 无/过期才调用 EDD-DICT 并写 Redis(1h)+本地(10min)。Redis 读写异常降级不影响主流程。
- 负缓存 30s：EDD-DICT 异常/超时/任一字典为 null 或 items 缺失/为空/无法组装时记录负缓存 30s；期间再次请求直接返回 `610004` 且不再调用 Feign；30s 后允许重试。
- **降级语义（本接口特例）**：依赖不可用时返回 **HTTP 200** + 业务错误信封 `{"code":"610004","message":"行政区划字典服务暂不可用"}`（不使用 503/500）；其他接口 `610004` 仍沿用 HTTP 503。
- 缓存 TTL 可通过 `rsms.region.cache-ttl`（Redis 默认 1h）、`rsms.region.local-cache-ttl`（本地默认 10min）、`rsms.region.negative-cache-ttl`（负缓存默认 30s）配置，默认值即满足 CR 要求。
