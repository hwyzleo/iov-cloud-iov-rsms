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

`ServerPlatformView`：`id,code,name,type,typeName,url,port,protocol,readWriteSync,heartbeat,description,enabled,accessStatus,runState,connectionCount,lastTestTime,lastTestSuccess,lastTestMessage,lastConnectedTime,certExpireTime,credentialRef,credentialConfigured,credentialMasked,connectionParams,networkParams,securityParams,rowVersion,createTime,updateTime`。
`credentialValue` 仅写不读，绝不出现在响应/审计明文。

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
- `/resend-tasks`：`targetIds` 为客户端平台实例 numeric id 字符串；`successCount` 仅统计协议有效确认 `ACKED`；无确认只记 `SENT/UNKNOWN`。
- `/alarms/{id}`：报警前数据 `beforeData/beforeDataJson` 来自历史时间窗 `occurredTime-30s ~ occurredTime` 的 `rsms_message`（非最近一条 derivedJson）。
- `/reports` 详情/新增/修改支持 `items` 数组：`itemCategory,itemType,itemCode,totalDataCount,errorDataCount,totalVehicleCount,errorVehicleCount,description`，写入 `rsms_inspection_report_item`；列表返回 `itemCount`，详情返回 `items`。
- `/ops/overview`：新增 `serverPlatforms`、`vehicleSessions`；`platformConnectionStatus.platforms` 为客户端平台实例会话状态列表。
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
