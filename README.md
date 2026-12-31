# iov-cloud-iov-rsms

电动汽车远程服务与管理系统（GB/T 32960）云端监管服务（IOV-RSMS CR-001 修订 + CR-002 + CR-003 模拟器）。

- 模块：
  - `iov-rsms-api`：契约（错误码 610001~610014 / 分页视图）
  - `iov-rsms-protocol`：GB/T 32960 帧编解码/解析/模型/下行命令编码共享库（主服务与模拟器共用）
  - `iov-rsms-service`：DDD 服务实现（服务端平台/客户端平台、平台间 TCP 客户端适配器、P0 下行/会话、P1 加解密签名）
  - `iov-rsms-simulator`：国标监管平台模拟服务（Spring Boot + Netty 独立可运行，默认非生产本地监听；见 `iov-rsms-simulator/README.md`）
- 语义：**服务端平台** = 国标/地标/企标监管平台配置（数据接收方）；**客户端平台** = 企业侧接入客户端实例（数据发送方，绑定 `server_platform_code`），车辆目标关联客户端平台实例 numeric id。
- 协议：GB/T 32960.3-2025 主 + 2016 兼容；平台间 TCP 客户端（平台登入 0x05/登出 0x06/心跳/实时与补发转发/应答）；车辆下行命令 0x80/0x81/0x82/0x0A/0x0B 经 Kafka `iov.rsms.downlink`。
- 数据：MySQL + Flyway（`V1__init_rsms_schema.sql` 保留不改 + `V2__platform_semantics_v2.sql` 新表/幂等迁移）+ MyBatis-Plus。
- 集成：VAGW Kafka（`vagw.rsms.uplink` 消费 / `iov.rsms.downlink` 生产 / DLQ）；Nacos；Redis；MPT 权限 31 点与审计。
- 文档：`docs/api.md`、`docs/database.md`、`docs/gb32960-field-matrix.md`、`docs/tcp-client.md`、`docs/security.md`、`iov-rsms-simulator/README.md`。

## 构建与测试
```bash
mvn -o clean test                 # 离线测试（服务 82 + 模拟器 9，0 skipped；不依赖真实 Nacos/Kafka/MySQL/外网）
mvn -o clean package -DskipTests  # 含独立模拟器 Spring Boot jar
```
生产配置需注入 `RSMS_CREDENTIAL_KEY`（Base64 16/24/32 字节 AES 主密钥）与 Nacos shared configs
（`application.yaml`/`mysql.yaml`/`redis.yaml`/`kafka.yaml`）；无 `Dockerfile`，由 Jenkins 外部 `ServiceDockerfile` 构建。
模拟器独立运行：`java -jar iov-rsms-simulator/target/iov-rsms-simulator-0.0.1-SNAPSHOT.jar`（独立数据源默认本地 H2，生产 MySQL 可配 `RSMS_SIM_DB_URL` 指向独立库 `db_rsms_sim`）。
