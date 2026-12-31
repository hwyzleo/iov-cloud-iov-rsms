package net.hwyz.iov.cloud.iov.rsms.service.domain.security;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.SignatureInfo;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSecurityProperties;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.gm.GMNamedCurves;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithID;
import org.bouncycastle.crypto.signers.SM2Signer;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.util.encoders.Base64;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

/**
 * 签名验签服务（GB/T 32960.3-2025 7.2.1/7.2.2 表8、附录B B.3.5.5 激活）：
 * 签名类型 0x01 SM2 / 0x02 RSA / 0x03 ECC。R/S 由报文表8分段给出，验签前按算法恢复签名结构：
 * SM2/ECDSA 使用 DER SEQUENCE(r,s)；RSA 使用 R||S 拼接（若平台契约采用其它编码可通过配置/扩展替换）。
 * 未配置公钥/算法不可用时明确抛出异常，不伪造验签通过。
 */
@Service
public class SignatureVerifyService {

    private final RsmsSecurityProperties properties;

    static {
        if (Security.getProvider("BC") == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public SignatureVerifyService(RsmsSecurityProperties properties) {
        this.properties = properties == null ? new RsmsSecurityProperties() : properties;
    }

    public boolean verify(int signatureType, byte[] data, byte[] r, byte[] s) {
        byte[] payload = data == null ? new byte[0] : data;
        return switch (signatureType) {
            case 0x01 -> verifySm2(payload, r, s);
            case 0x02 -> verifyJca("RSA", properties.getRsaPublicKey(), properties.getRsaSignatureAlgorithm(),
                    payload, concat(r, s));
            case 0x03 -> verifyJca("EC", properties.getEcdsaPublicKey(), properties.getEcdsaSignatureAlgorithm(),
                    payload, der(r, s));
            default -> throw new RsmsException(RsmsErrorCode.VERSION_UNSUPPORTED,
                    "不支持的签名类型: 0x" + String.format("%02x", signatureType));
        };
    }

    public boolean verify(int signatureType, byte[] data, String rHex, String sHex) {
        if (!StringUtils.hasText(rHex) || !StringUtils.hasText(sHex)) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "签名 R/S 不能为空");
        }
        return verify(signatureType, data, HexUtils.fromHex(rHex), HexUtils.fromHex(sHex));
    }

    /** 验证报文（实时 0x02/0x03 或激活 0x09）尾部签名；签名范围为数据单元起始至签名信息前一字节（表7/B.3.5.5）。 */
    public boolean verifyPacketSignature(GbPacket packet) {
        if (packet == null || packet.getSignature() == null || !packet.getSignature().isPresent()) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "报文不含签名信息");
        }
        SignatureInfo sig = packet.getSignature();
        int sigLen = 1 + 2 + sig.getRLength() + 2 + sig.getSLength();
        byte[] dataUnit = packet.getDataUnit();
        if (dataUnit == null || dataUnit.length < sigLen) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "报文数据单元长度不足，无法定位签名范围");
        }
        int signedLen = dataUnit.length - sigLen;
        if (signedLen > 0 && (dataUnit[signedLen - 1] & 0xFF) == 0xFF) {
            // 表9：0xFF 为签名数据开始标识，不属于被签名范围
            signedLen -= 1;
        }
        byte[] signed = new byte[Math.max(0, signedLen)];
        System.arraycopy(dataUnit, 0, signed, 0, signed.length);
        return verify(sig.getSignatureType(), signed, sig.getRHex(), sig.getSHex());
    }

    private boolean verifySm2(byte[] data, byte[] r, byte[] s) {
        if (!StringUtils.hasText(properties.getSm2PublicKey())) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID,
                    "SM2 验签公钥未配置（rsms.security.sm2-public-key）");
        }
        try {
            byte[] pubBytes = decodePublicPoint(properties.getSm2PublicKey());
            X9ECParameters x9 = GMNamedCurves.getByName("sm2p256v1");
            ECDomainParameters domain = new ECDomainParameters(x9.getCurve(), x9.getG(), x9.getN(), x9.getH());
            ECPoint point = x9.getCurve().decodePoint(pubBytes);
            ECPublicKeyParameters pub = new ECPublicKeyParameters(point, domain);
            SM2Signer signer = new SM2Signer();
            byte[] userId = properties.getSm2SignUserId().getBytes(StandardCharsets.UTF_8);
            signer.init(false, new ParametersWithID(pub, userId));
            signer.update(data, 0, data.length);
            return signer.verifySignature(der(r, s));
        } catch (RsmsException e) {
            throw e;
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.INTERNAL_ERROR,
                    "SM2 验签失败: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : " - " + e.getMessage()));
        }
    }

    private boolean verifyJca(String keyAlgorithm, String publicKeyMaterial, String signatureAlgorithm,
                              byte[] data, byte[] signatureBytes) {
        if (!StringUtils.hasText(publicKeyMaterial)) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID,
                    keyAlgorithm + " 验签公钥未配置（rsms.security." + keyAlgorithm.toLowerCase() + "-public-key）");
        }
        try {
            String cleaned = publicKeyMaterial.replaceAll("-----BEGIN [A-Z ]+-----", "")
                    .replaceAll("-----END [A-Z ]+-----", "").replaceAll("\\s+", "");
            byte[] derKey = Base64.decode(cleaned);
            PublicKey publicKey = KeyFactory.getInstance(keyAlgorithm)
                    .generatePublic(new X509EncodedKeySpec(derKey));
            Signature verifier = Signature.getInstance(signatureAlgorithm);
            verifier.initVerify(publicKey);
            verifier.update(data);
            return verifier.verify(signatureBytes);
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.INTERNAL_ERROR,
                    keyAlgorithm + " 验签失败: " + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " - " + e.getMessage()));
        }
    }

    private byte[] decodePublicPoint(String value) {
        String v = value.trim();
        if (v.startsWith("hex:")) return HexUtils.fromHex(v.substring(4));
        String compact = v.replaceAll("\\s+", "");
        if (compact.matches("[0-9a-fA-F]+") && (compact.length() == 128 || compact.length() == 130)) {
            byte[] decoded = HexUtils.fromHex(compact);
            if (decoded.length == 64) {
                byte[] out = new byte[65];
                out[0] = 0x04;
                System.arraycopy(decoded, 0, out, 1, 64);
                return out;
            }
            return decoded;
        }
        return java.util.Base64.getDecoder().decode(compact);
    }

    private byte[] der(byte[] r, byte[] s) {
        try {
            ASN1EncodableVector v = new ASN1EncodableVector();
            v.add(new ASN1Integer(new BigInteger(1, r == null ? new byte[0] : r)));
            v.add(new ASN1Integer(new BigInteger(1, s == null ? new byte[0] : s)));
            return new DERSequence(v).getEncoded();
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "签名 R/S DER 编码失败");
        }
    }

    private byte[] concat(byte[] a, byte[] b) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (a != null) out.writeBytes(a);
        if (b != null) out.writeBytes(b);
        return out.toByteArray();
    }
}
