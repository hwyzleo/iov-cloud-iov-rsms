package net.hwyz.iov.cloud.iov.rsms.service.domain.security;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSecurityProperties;
import org.bouncycastle.asn1.gm.GMNamedCurves;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.engines.SM2Engine;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.util.encoders.Base64;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

/**
 * 数据单元加密方式 SPI/实现（GB/T 32960.3-2025 6.2 表2、7.4 表29、7.6 表31；2016 6.2/7.4）：
 * 0x01 不加密、0x02 RSA、0x03 AES（2016 为 AES128）、0x04 SM2（仅 2025）、0x05 SM4（仅 2025）。
 * 参数（AES/SM4 模式填充、RSA 填充、SM2 密文顺序）原文未明确，均由配置项显式指定或使用标注的默认值；
 * 未配置密钥/算法不可用/非法方式明确抛出异常，不做假实现。
 */
@Service
public class GbCryptoService {

    public static final int METHOD_NONE = 0x01;
    public static final int METHOD_RSA = 0x02;
    public static final int METHOD_AES = 0x03;
    public static final int METHOD_SM2 = 0x04;
    public static final int METHOD_SM4 = 0x05;

    private final RsmsSecurityProperties properties;

    static {
        if (Security.getProvider("BC") == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public GbCryptoService(RsmsSecurityProperties properties) {
        this.properties = properties == null ? new RsmsSecurityProperties() : properties;
    }

    public byte[] encrypt(int encryptionMethod, byte[] plaintext) {
        if (encryptionMethod == METHOD_NONE) {
            return plaintext == null ? new byte[0] : plaintext.clone();
        }
        try {
            return switch (encryptionMethod) {
                case METHOD_RSA -> doCipher(Cipher.ENCRYPT_MODE, "RSA", properties.getRsaTransformation(),
                        decodeKeyMaterial(properties.getRsaPublicKey(), false), null, plaintext);
                case METHOD_AES -> doCipher(Cipher.ENCRYPT_MODE, "AES", properties.getAesTransformation(),
                        decodeRawKey(properties.getAesKey(), null), null, plaintext);
                case METHOD_SM2 -> sm2(plaintext, true);
                case METHOD_SM4 -> doCipher(Cipher.ENCRYPT_MODE, "SM4", properties.getSm4Transformation(),
                        decodeRawKey(properties.getSm4Key(), null), "BC", plaintext);
                default -> throw unsupportedMethod(encryptionMethod);
            };
        } catch (RsmsException e) {
            throw e;
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.INTERNAL_ERROR, "数据单元加密失败(method=0x"
                    + String.format("%02x", encryptionMethod) + "): " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " - " + e.getMessage()));
        }
    }

    public byte[] decrypt(int encryptionMethod, byte[] ciphertext) {
        if (encryptionMethod == METHOD_NONE) {
            return ciphertext == null ? new byte[0] : ciphertext.clone();
        }
        try {
            return switch (encryptionMethod) {
                case METHOD_RSA -> doCipher(Cipher.DECRYPT_MODE, "RSA", properties.getRsaTransformation(),
                        decodeKeyMaterial(properties.getRsaPrivateKey(), true), null, ciphertext);
                case METHOD_AES -> doCipher(Cipher.DECRYPT_MODE, "AES", properties.getAesTransformation(),
                        decodeRawKey(properties.getAesKey(), null), null, ciphertext);
                case METHOD_SM2 -> sm2(ciphertext, false);
                case METHOD_SM4 -> doCipher(Cipher.DECRYPT_MODE, "SM4", properties.getSm4Transformation(),
                        decodeRawKey(properties.getSm4Key(), null), "BC", ciphertext);
                default -> throw unsupportedMethod(encryptionMethod);
            };
        } catch (RsmsException e) {
            throw e;
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "数据单元解密失败(method=0x"
                    + String.format("%02x", encryptionMethod) + "): " + e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "" : " - " + e.getMessage()));
        }
    }

    public void validateMethod(int encryptionMethod) {
        if (encryptionMethod >= METHOD_NONE && encryptionMethod <= METHOD_SM4) return;
        throw unsupportedMethod(encryptionMethod);
    }

    private RsmsException unsupportedMethod(int method) {
        String detail = method == 0xFE ? "加密方式异常(0xFE)" : method == 0xFF ? "加密方式无效(0xFF)"
                : "不支持的加密方式: 0x" + String.format("%02x", method);
        return new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED, detail);
    }

    private byte[] doCipher(int mode, String algorithm, String transformation, Object key, String provider,
                            byte[] input) throws Exception {
        if (key == null) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID,
                    algorithm + " 密钥未配置（rsms.security." + algorithm.toLowerCase() + "-key / -private-key）");
        }
        Cipher cipher = provider == null ? Cipher.getInstance(transformation)
                : Cipher.getInstance(transformation, provider);
        if (key instanceof SecretKeySpec secret) {
            cipher.init(mode, secret);
        } else if (key instanceof byte[] rawKey) {
            cipher.init(mode, new SecretKeySpec(rawKey, algorithm));
        } else if (key instanceof PrivateKey privateKey) {
            cipher.init(mode, privateKey);
        } else if (key instanceof PublicKey publicKey) {
            cipher.init(mode, publicKey);
        } else {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, algorithm + " 密钥类型不支持");
        }
        return cipher.doFinal(input == null ? new byte[0] : input);
    }

    private byte[] sm2(byte[] input, boolean encrypt) {
        if (!StringUtils.hasText(properties.getSm2PrivateKey())) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "SM2 密钥未配置（rsms.security.sm2-private-key）");
        }
        try {
            byte[] privBytes = decodeRawKey(properties.getSm2PrivateKey(), null);
            X9ECParameters x9 = GMNamedCurves.getByName("sm2p256v1");
            ECDomainParameters domain = new ECDomainParameters(x9.getCurve(), x9.getG(), x9.getN(), x9.getH());
            ECPoint g = x9.getG().multiply(new BigInteger(1, privBytes));
            ECPublicKeyParameters pub = new ECPublicKeyParameters(g.normalize(), domain);
            ECPrivateKeyParameters priv = new ECPrivateKeyParameters(new BigInteger(1, privBytes), domain);
            SM2Engine.Mode mode = "C1C2C3".equalsIgnoreCase(properties.getSm2Mode())
                    ? SM2Engine.Mode.C1C2C3 : SM2Engine.Mode.C1C3C2;
            SM2Engine engine = new SM2Engine(mode);
            if (encrypt) {
                engine.init(true, new ParametersWithRandom(pub, new SecureRandom()));
            } else {
                engine.init(false, priv);
            }
            return engine.processBlock(input == null ? new byte[0] : input, 0,
                    input == null ? 0 : input.length);
        } catch (Exception e) {
            if (e instanceof RsmsException re) throw re;
            throw new RsmsException(RsmsErrorCode.INTERNAL_ERROR,
                    "SM2 运算失败: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " - " + e.getMessage()));
        }
    }

    private byte[] decodeRawKey(String value, String unused) {
        if (!StringUtils.hasText(value)) return null;
        String v = value.trim();
        if (v.startsWith("hex:")) return HexUtils.fromHex(v.substring(4));
        if (v.startsWith("base64:")) return Base64.decode(v.substring(7));
        if (v.matches("[0-9a-fA-F]+") && (v.length() == 32 || v.length() == 64 || v.length() == 96
                || v.length() == 128 || v.length() == 130)) {
            return HexUtils.fromHex(v);
        }
        try {
            byte[] decoded = java.util.Base64.getDecoder().decode(v);
            return decoded;
        } catch (IllegalArgumentException e) {
            return HexUtils.fromHex(v);
        }
    }

    private Object decodeKeyMaterial(String value, boolean privateKey) {
        if (!StringUtils.hasText(value)) return null;
        try {
            String cleaned = value.replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replace("-----BEGIN PUBLIC KEY-----", "")
                    .replace("-----END PUBLIC KEY-----", "")
                    .replaceAll("\\s+", "");
            byte[] der = Base64.decode(cleaned);
            KeyFactory factory = KeyFactory.getInstance("RSA");
            return privateKey ? factory.generatePrivate(new PKCS8EncodedKeySpec(der))
                    : factory.generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "RSA 密钥解析失败: " + e.getMessage());
        }
    }

    /** 测试/文档辅助：生成密钥参数所需编码。 */
    public static String base64(byte[] bytes) {
        return java.util.Base64.getEncoder().encodeToString(bytes);
    }

    public static String utf8(String s) {
        return new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }
}
