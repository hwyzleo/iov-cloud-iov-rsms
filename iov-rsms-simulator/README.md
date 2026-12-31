# iov-rsms-simulator（GB/T 32960 国标监管平台模拟服务，CR-003）

服务端平台模拟器（数据接收方），用于自验证「IOV-RSMS 客户端平台实例 → 服务端平台（监管平台）」链路。
**独立模块/独立进程/独立端口/独立数据源**，默认仅监听 `127.0.0.1`，非生产、不暴露公网；不影响主服务 `iov-rsms-service` 构建与 Jenkins 流水线。
复用 `iov-rsms-protocol` 的 32960 帧编解码/解析/模型（不重复协议实现）。

## 构建与运行
```bash
# 全仓库构建（含协议库/主服务/模拟器）
mvn -o clean test
mvn -o clean package -DskipTests
# 独立运行模拟器（独立 Spring Boot 应用，不加载 Nacos/生产配置）
java -jar iov-rsms-simulator/target/iov-rsms-simulator-0.0.1-SNAPSHOT.jar \
  --rsms.simulator.host=127.0.0.1 --rsms.simulator.port=13296 \
  --server.address=127.0.0.1 --server.port=18089
```
Docker 独立化：可按标准 Spring Boot jar 构建 `ServiceDockerfile` 指定 `iov-rsms-simulator/target/iov-rsms-simulator-0.0.1-SNAPSHOT.jar`，默认非生产端口与凭据隔离。

## 配置项（环境变量 / application.yml）
| 配置 | 环境变量 | 默认 | 说明 |
|---|---|---|---|
| `rsms.simulator.host` | `RSMS_SIM_TCP_HOST` | `127.0.0.1` | TCP 监听地址（默认仅本地） |
| `rsms.simulator.port` | `RSMS_SIM_TCP_PORT` | `13296` | TCP 监听端口 |
| `rsms.simulator.tcp-enabled` | `RSMS_SIM_TCP_ENABLED` | `true` | 是否启动 Netty TCP 监听 |
| `rsms.simulator.protocol-version` | `RSMS_SIM_PROTOCOL_VERSION` | `2025` | 期望协议版本（`$$` 2025 / `##` 2016） |
| `rsms.simulator.expected-unique-codes` | `RSMS_SIM_EXPECTED_UNIQUE_CODES` | 空 | 期望企业唯一识别码（逗号分隔，空=不校验） |
| `rsms.simulator.expected-username` | `RSMS_SIM_EXPECTED_USERNAME` | 空 | 期望平台登入用户名 |
| `rsms.simulator.expected-password` | `RSMS_SIM_EXPECTED_PASSWORD` | 空 | 期望平台登入密码（仅服务端比对，不落库/响应脱敏） |
| `rsms.simulator.response-policy` | `RSMS_SIM_RESPONSE_POLICY` | `SUCCESS` | 应答策略：`SUCCESS/ERROR/VIN_DUPLICATE/NO_RESPONSE/INVALID_ACK/DELAY/REJECT/RATE_LIMIT/DISCONNECT/IGNORE` |
| `rsms.simulator.response-delay-ms` | `RSMS_SIM_RESPONSE_DELAY_MS` | `0` | `DELAY` 策略延迟毫秒 |
| `rsms.simulator.rate-limit-max-per-window` | `RSMS_SIM_RATE_LIMIT_MAX` | `0` | 限流：窗口内最大帧数（0=不限） |
| `rsms.simulator.rate-limit-window-ms` | `RSMS_SIM_RATE_LIMIT_WINDOW_MS` | `1000` | 限流窗口 |
| `rsms.simulator.invalid-frame-action` | `RSMS_SIM_INVALID_FRAME_ACTION` | `IGNORE` | 非法帧：`IGNORE` / `DISCONNECT`（仍落库留痕） |
| `rsms.simulator.persistence-enabled` | `RSMS_SIM_PERSISTENCE_ENABLED` | `true` | 落库开关；false 使用内存存储 |
| `rsms.simulator.table-prefix` | `RSMS_SIM_TABLE_PREFIX` | `tb_rsms_sim_` | 独立表前缀（不污染 rsms 业务表） |
| `rsms.simulator.retention-days` | `RSMS_SIM_RETENTION_DAYS` | `30` | 数据保留天数（定时清理） |
| `rsms.simulator.api-token` | `RSMS_SIM_API_TOKEN` | 空 | 查询 API 令牌（非空时要求 `X-Simulator-Token`） |
| `rsms.simulator.expect-battery-monitoring` | `RSMS_SIM_EXPECT_BATTERY_MONITORING` | `false` | 下高压电池数据完整性校验（原文无显式下高压字段，按配置/3-4级报警触发） |
| `spring.datasource.url` | `RSMS_SIM_DB_URL` | `jdbc:h2:file:./data/rsms-sim;MODE=MySQL;AUTO_SERVER=TRUE` | 独立数据源：默认本地 H2 文件；生产 MySQL 可配 `jdbc:mysql://<host>:3306/db_rsms_sim` + `RSMS_SIM_DB_DRIVER=com.mysql.cj.jdbc.Driver` |
| `spring.datasource.*` | `RSMS_SIM_DB_USER/PASSWORD` | `sa`/空 | 独立库账号密码 |

## 协议与校验
- 监听：平台登入 0x05（表29/表21，时间6+流水号2+用户名12+密码20+加密规则1）、平台登出 0x06（表30/表22）、实时 0x02、补发 0x03、平台心跳 0x07（数据单元为空，表B.2/B.3.5.10）。
- 应答：成功 0x01 / 错误 0x02 / VIN 重复 0x03；按 6.3.2 应答构造（变更应答标志、保留报文时间、删除其余内容、重算 BCC）。
- 帧级：起始符 `$$`/`##`、大端长度、BCC、粘包/分包、加密标记 0x01~0x05（非 0x01 标记并记录不支持直接解析）；非法帧按配置断开/忽略并留痕。
- 字段级校验：必填/长度/范围/特殊值 0xFE/0xFF/BCC/时间/采样周期（同上 VIN 间隔 >30s、重复、乱序）/3-4 级报警完整性（5.2.5 要求整车/位置/动力电池数据、采样≤1s）/下高压电池监测完整性（配置/3-4 级报警触发，原文无显式下高压信号字段，不猜测 vehicleStatus/chargingStatus）。
- 应答策略/错误注入（运行时可通过 `PUT /api/rsms-sim/v1/config` 调整）：`SUCCESS` 成功；`ERROR/REJECT` 0x02；`VIN_DUPLICATE` 0x03；`NO_RESPONSE` 不回应；`INVALID_ACK` 返回校验被破坏的无效应答；`DELAY` 延迟应答（`delayMs`）；`RATE_LIMIT` 超过窗口阈值不回应；`DISCONNECT` 断开连接；`IGNORE` 忽略。

## 查询 API（默认本地，权限/脱敏）
- `GET /api/rsms-sim/v1/frames?pageNum&pageSize&vin&messageType&protocolVersion&validationStatus&sourceIp&startTime&endTime`：分页留痕列表
- `GET /api/rsms-sim/v1/frames/{id}`：详情（原始 Hex/Base64、解析字段、字段级校验问题、应答策略/应答码）
- `GET /api/rsms-sim/v1/validation`：字段级校验结果列表
- `GET /api/rsms-sim/v1/stats`：总量/类型分布/版本分布/异常率/空值率/异常值帧/采样周期问题/会话重登/每 VIN 最新状态
- `GET /api/rsms-sim/v1/export`：导出 JSON
- `GET /api/rsms-sim/v1/sessions`：会话列表（用户名脱敏）
- `GET/PUT /api/rsms-sim/v1/config`：配置与运行时应答策略/错误注入调整（密码仅返回 `expectedPasswordConfigured`）
- 鉴权：`rsms.simulator.api-token` 非空时请求头需 `X-Simulator-Token`；解析字段/响应中对 password/secret/credential 等脱敏。

## 示例报文（2025 平台登入 + 实时，hex 构造）
```text
# 平台登入 0x05（identifier=唯一识别码 17B 补齐，用户名 "user" 密码 "pass" 加密规则 0x01）
时间(2026-01-01 10:00:00 北京时间)=1A 01 01 0A 00 00；流水号=00 01；
用户名=75 73 65 72+8*00；密码=70 61 73 73+16*00；加密规则=01
```
```bash
# 启动模拟器后可用 nc 发送十六进制帧（帧 = $$ + cmd + FE + id17 + 01 + len2 + data + BCC）
printf '\x24\x24\x05\xfe...' | nc 127.0.0.1 13296
```

## 端到端自验证（协调者发布后统一执行）
1. 配置服务端平台 `url=127.0.0.1, port=13296, protocol=2025`，客户端平台绑定该服务端平台、配置企业唯一识别码/账号（密码加密存储），车辆关联该客户端平台实例。
2. 启动模拟器（默认 `SUCCESS` 验证登入→实时→补发→登出全链路 ACKED）；注入 VAGW 上行报文（登入→实时→补发→登出、3/4 级报警/异常值/特殊值）→ IOV-RSMS 解析入库→平台间 TCP 转发→模拟器校验落库→应答→逐目标 ACKED。
3. 异常场景：`PUT /api/rsms-sim/v1/config` 切换 `NO_RESPONSE/INVALID_ACK/DELAY/DISCONNECT/ERROR/VIN_DUPLICATE` 验证超时重试/补报/部分失败隔离/重启断连恢复。
4. 查询 `GET /api/rsms-sim/v1/stats`、`/frames`、`/validation` 输出证据与报告。

## 测试
`mvn -o clean test` 覆盖：协议接收/应答/错误注入/字段校验/内存与 JDBC(H2)落库/查询 API/loopback TCP 集成（模拟器测试不依赖生产 MySQL/Nacos/网络）。

## 字符集与测试夹具写入规范（2026-12-31）
- 所有测试夹具/初始化数据必须通过 IOV-RSMS 管理 API 或使用 `mysql --default-character-set=utf8mb4`（JDBC `characterEncoding=UTF-8`/`connectionCollation=utf8mb4_0900_ai_ci`）写入；**禁止**使用默认 latin1 的 mysql 客户端/未指定编码的连接写中文，否则会出现 UTF-8→latin1→UTF-8 双重编码乱码。
- 连接建立后建议先执行 `SET NAMES utf8mb4;`；写入后可用 `HEX(col)` 校验（正常中文如“国”= `E59BBD`，双重编码会出现 `C3A5...` 特征）。
- E2E 夹具仅用于测试验证；生产宿主不常驻模拟器容器/数据，需要复验时按本 README 重新启动，验证结束清理容器、H2 数据与测试夹具，保留代码模块。
- 模拟器查询 API 返回/落库统一 UTF-8；管理 API 写入中文由 IOV-RSMS JDBC(UTF-8)+Jackson(UTF-8) 链路处理，已验证正常。

## Jenkins 独立发布任务（IOV-RSMS-DSN-CR-003 §8）
- 任务名：`iov-cloud-iov-rsms-simulator`（独立于生产 `iov-cloud-iov-rsms`，**手动触发**，无自动触发器）。
- 流水线：仓库根 `Jenkinsfile-simulator`；镜像：`iov-rsms-simulator/Dockerfile`（多阶段构建，基础镜像 `eclipse-temurin:17-jdk/jre`，JVM 参数/时区与 `ServiceDockerfile` 一致，含 `/api/rsms-sim/v1/stats` healthcheck，`/app/data` 数据卷）。
- 参数：`ACTION`（`DEPLOY` 默认 / `STOP_CLEAN`）、`SIM_PORT`（默认 13296，仅容器内网，不映射宿主机）、`SIM_HTTP_PORT`（默认 18089，仅绑定宿主机 `127.0.0.1`）、`PROTOCOL_VERSION`（2025/2016）、`EXPECTED_UNIQUE_CODES`、`EXPECTED_USERNAME`、`EXPECTED_PASSWORD`（masked）、`ANSWER_POLICY`、`RESPONSE_DELAY_MS`、`RATE_LIMIT_MAX`、`RATE_LIMIT_WINDOW_MS`、`INVALID_FRAME_ACTION`、`PERSISTENCE_ENABLED`、`RETENTION_DAYS`、`API_TOKEN`（masked）、`RESET_DATA`、`DOCKER_NO_CACHE`、`APP_MEMORY_LIMIT`（默认 512m）。
- 部署行为：构建/测试 `iov-rsms-simulator` 模块 → 推送 TCR `ccr.ccs.tencentyun.com/openiov/iov-rsms-simulator:${BUILD_NUMBER}` 与 `:latest` → 停止旧容器 → 启动 `iov-rsms-simulator`（`openiov-management` 网络、`--restart unless-stopped`、`--memory` 上限、数据卷 `/mnt/datadisk0/openiov/rsms-sim/data:/app/data`、HTTP `127.0.0.1:${SIM_HTTP_PORT}:18089`、无 13296 宿主机映射）→ 等待 Docker healthcheck + 容器内 stats 校验 → 失败自动回滚旧容器并输出最后 200 行日志。
- 清理：手动触发任务并选择 `ACTION=STOP_CLEAN`，会停止/删除 `iov-rsms-simulator`（及回滚残留）、清理 `/mnt/datadisk0/openiov/rsms-sim`（含 H2 数据），并校验容器/端口已释放；验证结束建议执行一次，避免测试设施常驻。
- 首次创建任务：Jenkins 新建 Pipeline 任务 `iov-cloud-iov-rsms-simulator`，SCM 指向本仓库 `main`，Script Path=`Jenkinsfile-simulator`（`Jenkinsfile-simulator` 内含全部参数定义；也可由 CI 管理员通过 Jenkins API 按 `Jenkinsfile-simulator` 创建）。凭据 `tencent-tcr` 复用现有 TCR 推送凭据。
- 访问方式：仅内网容器 DNS `iov-rsms-simulator:${SIM_PORT}` 供 IOV-RSMS 连接；查询 API 仅宿主机回环 `http://127.0.0.1:${SIM_HTTP_PORT}/api/rsms-sim/v1/*`（带 `X-Simulator-Token`）。
- 使用 UTF-8 写入测试数据（见上节），验证结束清理数据与容器；不修改生产 `iov-cloud-iov-rsms` 流水线。
