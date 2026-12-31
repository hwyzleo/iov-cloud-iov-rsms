package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 数据单元加密/签名验签参数（GB/T 32960.3-2025 6.2 表2/7.2.1 表8/7.4 表29/7.6 表31）。
 * 原文未明确 AES/SM4 分组模式/填充及 RSA 填充、SM2 密文排列时均提供可配置项并文档标注待平台契约确认。
 */
@Data
@Component
public class RsmsSecurityProperties {
    @Value("${rsms.security.aes-key:}")
    private String aesKey;
    @Value("${rsms.security.aes-transformation:AES/ECB/PKCS5Padding}")
    private String aesTransformation = "AES/ECB/PKCS5Padding";
    @Value("${rsms.security.sm4-key:}")
    private String sm4Key;
    @Value("${rsms.security.sm4-transformation:SM4/ECB/PKCS5Padding}")
    private String sm4Transformation = "SM4/ECB/PKCS5Padding";
    @Value("${rsms.security.rsa-public-key:}")
    private String rsaPublicKey;
    @Value("${rsms.security.rsa-private-key:}")
    private String rsaPrivateKey;
    @Value("${rsms.security.rsa-transformation:RSA/ECB/PKCS1Padding}")
    private String rsaTransformation = "RSA/ECB/PKCS1Padding";
    @Value("${rsms.security.rsa-signature-algorithm:SHA256withRSA}")
    private String rsaSignatureAlgorithm = "SHA256withRSA";
    @Value("${rsms.security.sm2-public-key:}")
    private String sm2PublicKey;
    @Value("${rsms.security.sm2-private-key:}")
    private String sm2PrivateKey;
    @Value("${rsms.security.sm2-mode:C1C3C2}")
    private String sm2Mode = "C1C3C2";
    @Value("${rsms.security.sm2-sign-user-id:1234567812345678}")
    private String sm2SignUserId = "1234567812345678";
    @Value("${rsms.security.ecdsa-public-key:}")
    private String ecdsaPublicKey;
    @Value("${rsms.security.ecdsa-signature-algorithm:SHA256withECDSA}")
    private String ecdsaSignatureAlgorithm = "SHA256withECDSA";
}
