# 平台间 GB/T 32960.3 TCP 客户端适配器（TcpPlatformClientAdapter）

## 1. 角色与语义
- **服务端平台（数据接收方）**：`tb_server_platform`（国标/地标/企标监管平台配置，含 `url/port/protocol/credentialRef`）。
- **客户端平台（数据发送方）**：`tb_client_platform`（企业侧接入客户端实例，绑定 `server_platform_code`，拥有 `unique_code`/账号/登录历史/会话状态/命令）。
- 每个启用的客户端平台实例在投递消息或执行命令时主动 TCP 连接其绑定服务端平台；逐目标（客户端平台实例）独立会话与状态机，单目标失败隔离。

## 2. 帧与流式编解码（GB/T 32960.3-2025 6.2 表2；2016 6.2 表2）
`起始符(2) + 命令标识(1) + 应答标志(1) + 唯一识别码(17) + 加密方式(1) + 数据单元长度(2 大端) + 数据单元(N) + BCC(1)`；
- 2025 起始符 `$$`(0x24 0x24)，2016 `##`(0x23 0x23)；版本按起始符识别并严格隔离。
- BCC：从命令标识首字节异或到校验码前一字节（6.2 表2）；加密时先加密后校验、先校验后解密。
- `GbTcpFrameDecoder`（`iov-rsms-protocol`）处理粘包/分包/非法长度重同步；`TcpPlatformClient` 使用阻塞 Socket + 流式解码，按命令匹配应答帧，BCC 非法应答忽略。
- 平台识别码：平台登入/登出/心跳帧使用 `unique_code` 截断/补齐 17 位 ASCII；车辆数据转发保留原 VIN 帧。

## 3. 平台登入/登出/心跳（表29/表30/7.4/7.5）
- 平台登入 `0x05`：数据单元 `平台登入时间(6) + 登入流水号(2) + 平台用户名(12) + 平台密码(20) + 加密规则(1)` = 41 字节（2025 表29 / 2016 表21）。
  - 用户名/密码取客户端平台启用账号按 `sort` 升序首条；密码经 `CredentialCipher` AES-GCM 解密后用于登入报文（不落日志/明文响应）。
  - 流水号每登入 +1（1~65531 循环，表29）；`encryptionRule` 取 `messageMapping.encryptionRule` 或 `encryptType`（1~5）。
  - 仅当收到应答帧且应答标志 = 0x01 成功时判定登入成功；超时/错误应答记录 `tb_client_platform_login_history`（login_result=0/failure_reason/failure_count）与 `tb_client_platform_state`（FAILED/last_error/next_retry_at）。
- 平台登出 `0x06`：`登出时间(6) + 登出流水号(2，与当次登入一致)`（表30/2016 表22）。
- 平台心跳 `0x07`：数据单元为空（沿用 2025 表B.2/B.3.5.10 心跳定义；标准未单列平台心跳命令码，待平台契约确认时可通过 `messageMapping` 扩展）。
- 重连策略（2025 5.1 / 2016 5.1）：未收到应答每 3min 重发登入；连续 3 次无应答间隔 30min 再连（`rsms.tcp.login-retry-interval-ms`/`max-consecutive-failures`/`long-retry-interval-ms` 可配置）。`PlatformReconnectPolicy` + 持久状态 `nextRetryAt` 实现。

## 4. 实时/补发转发与逐目标应答（5.2.1/5.2.2/5.4）
- 客户端平台登入成功后转发实时 `0x02` / 补发 `0x03` 原始 GB/T 帧（不修改 payload）；等待服务端同命令应答帧。
- 仅有效成功应答 0x01 → `ACKED`（`ack_time` 写入）；错误应答（0x02~0x07）→ `REJECTED`；无应答/超时 → 仅 `SENT`（绝不伪造 ACKED）；写失败/连接失败 → `FAILED` 可重试（退避 1min/3 次基线见 `DeliveryRetryPolicy`）。
- 补报窗口 7d（5.4）；`ResendService` 7d 内可补、超期 `EXCEED_7_DAYS`。
- 逐目标隔离：每个客户端平台实例独立 SessionHolder/Socket；单个失败不影响其它目标；`DeliveryService` 逐目标捕获异常。
- 记录 `tb_client_platform_state`、`tb_client_platform_login_history`、`tb_client_platform_cmd`（LOGIN/LOGOUT/HEARTBEAT 命令及车辆下行命令）。

## 5. 适配器选择与测试
- `PlatformAdapterRegistry` 按客户端平台 `messageMapping.adapter` 选择：`TCP`（缺省/生产）、`SIMULATED`（测试模拟 `SENT/ACKED/FAILED/UNKNOWN/REJECTED/INVALID_ACK` 及 test 成功/失败）、`HTTP`（可选联调，`X-RSMS-Ack-Code` 显式应答码才算确认）。
- 测试（不依赖网络/真实平台）：`TcpPlatformClientAdapterTest` 使用 loopback `ServerSocket` fake TCP server 验证平台登入/登出/转发/应答/粘包分包/BCC/重连退避/部分失败隔离；`SimulatedPlatformAdapter` 验证测试模式。

## 6. 安全（GB/T 40855-2021 5.3）
- 平台间通信安全要求见 `docs/security.md`：已提供 `securityParams` 配置位、证书到期时间跟踪、凭据密钥 AES-GCM 加密与审计；**TLS/双向证书与密钥轮换仅预留接口/配置位，未实现真实 TLS，禁止假实现**（详见 security.md 未实现项）。
- 当前数据单元加密方式 0x02~0x05 在 `GbCryptoService` 提供可配置实现（AES/RSA/SM2/SM4），签名验签在 `SignatureVerifyService`（SM2/RSA/ECC）；参数不确定性/未配置密钥明确报错（610012）。

## 7. 配置项（application.yml）
```yaml
rsms:
  tcp:
    connect-timeout-ms: 3000
    ack-timeout-ms: 5000
    login-retry-interval-ms: 180000      # 5.1 每 3min
    max-consecutive-failures: 3          # 连续 3 次
    long-retry-interval-ms: 1800000      # 30min
    heartbeat-interval-ms: 30000
    vehicle-command-retry-interval-ms: 60000
    vehicle-command-max-retries: 3       # 查询/设置/控制 3 次终止
```
