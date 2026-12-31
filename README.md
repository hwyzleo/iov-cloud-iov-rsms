# iov-cloud-iov-rsms

电动汽车远程服务与管理系统（GB/T 32960）云端监管服务（IOV-RSMS-CR-001）。

- 模块：`iov-rsms-api`（契约：错误码/分页视图）、`iov-rsms-service`（DDD 服务实现）
- 协议：GB/T 32960.3-2025 主 + 2016 兼容（按起始符/车辆/平台/时间隔离版本）
- 数据：MySQL + Flyway（`V1__init_rsms_schema.sql`）+ MyBatis-Plus
- 集成：VAGW Kafka（`vagw.rsms.uplink` 消费 / `iov.rsms.downlink` 生产 / DLQ）；Nacos；Redis；MPT 权限与审计
- 文档：
  - `docs/gb32960-field-matrix.md`：字段级覆盖矩阵（含 2016 兼容差异、原文表号、待地方平台契约核验项）
  - `docs/api.md`：`/api/mpt/rsms/v1` 后台管理 API 与权限点/错误码
  - `docs/database.md`：表结构/索引/状态机与去重/审计说明

## 构建与测试

```bash
mvn -o clean test          # 离线单测（66 用例，不依赖真实 Nacos/MySQL/Kafka）
mvn -o clean package -DskipTests
```

生产配置需注入 `RSMS_CREDENTIAL_KEY`（Base64 16/24/32 字节 AES 主密钥）与 Nacos shared configs
（`application.yaml`/`mysql.yaml`/`redis.yaml`/`kafka.yaml`）；无 `Dockerfile`，由 Jenkins 外部 `ServiceDockerfile` 构建。
