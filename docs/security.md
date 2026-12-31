# IOV-RSMS 安全与加解密/签名验签说明

依据：GB/T 32960.3-2025 6.2 表2/7.2.1 表8/7.4 表29/7.6 表31，2016 6.2/7.4；GB/T 40855-2021 5.3（平台间通信安全）/5.4（车载终端与平台通信安全）；
GB/T 32960.1-2025 5.3.4（公共平台与企业平台数据传输应加密处理）。

## 1. 数据单元加密方式（6.2 表2 / 7.6 表31）
SPI：`GbCryptoService`（`iov-rsms-service` `domain/security`），支持 `encrypt(method, plaintext)` / `decrypt(method, ciphertext)`：
| 方式 | 定义 | 实现状态 | 参数/说明 |
|---|---|---|---|
| 0x01 | 不加密 | 已实现 | 原样返回；解析器仅直接解析 0x01，其余保留原始密文并记 `UNSUPPORTED_ENCRYPTION` |
| 0x02 | RSA | 已实现（JDK） | 私钥 `rsms.security.rsa-private-key`（PKCS8 Base64/PEM）；填充/模式可配置，默认 `RSA/ECB/PKCS1Padding`（表2 未规定填充，**待平台契约确认**） |
| 0x03 | AES（2016 为 AES128） | 已实现（JDK） | 密钥 `rsms.security.aes-key`（Base64/hex）；模式填充可配置，默认 `AES/ECB/PKCS5Padding`（原文未规定模式/IV/填充，**待平台契约确认**）；2016 应配置 16 字节密钥 |
| 0x04 | SM2 | 已实现（BouncyCastle 1.78.1） | 私钥 `rsms.security.sm2-private-key`（hex/base64）；密文顺序默认 `C1C3C2`，可配 `C1C2C3`（**待平台契约确认**） |
| 0x05 | SM4 | 已实现（BouncyCastle） | 密钥 `rsms.security.sm4-key`（16B）；转换默认 `SM4/ECB/PKCS5Padding`（**待平台契约确认**） |
| 0xFE/0xFF/预留 | 异常/无效/预留 | 明确报错 | 抛出 `RsmsException(610007/610012)`，不做假实现 |

未配置密钥时调用对应方式抛出 `610005/610012` 明确失败；不静默回退明文。

## 2. 车端签名验签（7.2.1 表7/表8、附录B B.3.5.5 激活）
`SignatureVerifyService`：
| 签名类型 | 定义 | 实现状态 | 说明 |
|---|---|---|---|
| 0x01 | SM2 | 已实现（BC SM2Signer） | 公钥 `rsms.security.sm2-public-key`（04||X||Y hex/base64），默认用户 ID `1234567812345678`（可配）；R/S 由表8分段，验签还原 DER SEQUENCE(r,s) |
| 0x02 | RSA | 已实现（JDK） | 公钥 `rsms.security.rsa-public-key`；默认 `SHA256withRSA`；R||S 拼接为签名值（表8 分段编码**待平台契约确认**） |
| 0x03 | ECC | 已实现（JDK） | 公钥 `rsms.security.ecdsa-public-key`；默认 `SHA256withECDSA`；R/S 转 DER |
| 其他 | 预留 | 明确报错 610007 | — |

`verifyPacketSignature(GbPacket)`：签名范围按 2025 表7/激活 B.3.5.5 为数据单元起始至签名信息前一字节（若存在表9 `0xFF` 签名开始标识则排除该标识）；签名 R/S/类型结构由解析器完整保留。验签失败应答 0x05（验签错误）。
**未实现/待契约**：平台尚未接入真实证书/公钥下发与轮换流程；实际车端签名验签联调需配置车端公钥后启用（当前解析保留，验签接口可用、未配置公钥明确报错）。

## 3. 平台登入凭据与账号（表29 表21）
- 平台用户名 12B + 密码 20B + 加密规则 1B（0x01~0x05）；TCP 适配器使用客户端平台启用账号按 sort 首选；密码在库中 AES-GCM 密文存储（`CredentialCipher`，主密钥 `RSMS_CREDENTIAL_KEY`），响应仅 `passwordConfigured`/`encryptKeyConfigured/encryptKeyMasked`，日志/审计脱敏。
- `credentialValue`、客户端平台 `encryptKey` 只写不读；主密钥缺失时写入/解密明确失败 610005。

## 4. GB/T 40855-2021 5.3 平台间安全 / 5.4 车端-平台安全
| 要求 | 当前实现 | 状态 |
|---|---|---|
| 平台间数据传输加密/完整性（5.3） | `securityParams` 配置位、证书到期时间 `certExpireTime` 监控、数据单元加密 SPI、凭据加密/审计 | **部分实现** |
| TLS/双向证书认证 | 未接入真实 TLS（Socket 明文 TCP 承载 GB 帧） | **未实现，禁止假实现；预留 `securityParams`/证书到期字段与扩展点** |
| 密钥轮换（7.6 密钥交换 0x0B） | 解析/下行编码与命令状态已实现；平台级密钥自动轮换与证书生命周期管理未实现 | **待平台契约/运维** |
| 车端-平台安全（5.4，终端与平台） | 车端签名结构解析保留、验签 SPI、凭据脱敏、审计 | 解析/验签接口已实现；证书/密钥管理未实现 |
| 审计与追踪 | 平台/账号/启停/测试/车辆/补报/报警处理/导出/会话踢旧/凭据配置审计，trace 贯穿 | 已实现 |

## 5. 配置项
```yaml
rsms:
  security:
    credential-key: ${RSMS_CREDENTIAL_KEY:}     # AES-GCM 主密钥 Base64(16/24/32B)
    aes-key: ${RSMS_AES_KEY:}
    aes-transformation: AES/ECB/PKCS5Padding
    sm4-key: ${RSMS_SM4_KEY:}
    sm4-transformation: SM4/ECB/PKCS5Padding
    rsa-private-key: ${RSMS_RSA_PRIVATE_KEY:}
    rsa-public-key: ${RSMS_RSA_PUBLIC_KEY:}
    rsa-transformation: RSA/ECB/PKCS1Padding
    rsa-signature-algorithm: SHA256withRSA
    sm2-private-key: ${RSMS_SM2_PRIVATE_KEY:}
    sm2-public-key: ${RSMS_SM2_PUBLIC_KEY:}
    sm2-mode: C1C3C2
    sm2-sign-user-id: 1234567812345678
    ecdsa-public-key: ${RSMS_ECDSA_PUBLIC_KEY:}
    ecdsa-signature-algorithm: SHA256withECDSA
```
