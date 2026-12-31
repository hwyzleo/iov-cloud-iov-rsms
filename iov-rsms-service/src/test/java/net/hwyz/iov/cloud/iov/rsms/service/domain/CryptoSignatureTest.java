package net.hwyz.iov.cloud.iov.rsms.service.domain;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.HexUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.GbPacket;
import net.hwyz.iov.cloud.iov.rsms.service.domain.protocol.SignatureInfo;
import net.hwyz.iov.cloud.iov.rsms.service.domain.security.GbCryptoService;
import net.hwyz.iov.cloud.iov.rsms.service.domain.security.SignatureVerifyService;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RsmsSecurityProperties;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.ASN1Sequence;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.gm.GMNamedCurves;
import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithID;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.crypto.signers.SM2Signer;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("P1 数据单元加密 0x01~0x05 与签名验签 SM2/RSA/ECC：可实现实现+未配置/不支持明确报错")
class CryptoSignatureTest {

    private RsmsSecurityProperties props;
    private GbCryptoService crypto;
    private SignatureVerifyService verifier;
    private KeyPair rsa;
    private KeyPair ec;
    private byte[] sm2Priv;
    private byte[] sm2PubRaw;

    static {
        if (Security.getProvider("BC") == null) Security.addProvider(new BouncyCastleProvider());
    }

    @BeforeEach
    void setUp() throws Exception {
        props = new RsmsSecurityProperties();
        // AES 128 / SM4 key
        props.setAesKey(Base64.getEncoder().encodeToString("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));
        props.setSm4Key(HexUtils.toHex("0123456789abcdef".getBytes(StandardCharsets.UTF_8)));
        props.setAesTransformation("AES/ECB/PKCS5Padding");
        props.setSm4Transformation("SM4/ECB/PKCS5Padding");
        KeyPairGenerator rsaGen = KeyPairGenerator.getInstance("RSA");
        rsaGen.initialize(2048);
        rsa = rsaGen.generateKeyPair();
        props.setRsaPrivateKey(Base64.getEncoder().encodeToString(rsa.getPrivate().getEncoded()));
        props.setRsaPublicKey(Base64.getEncoder().encodeToString(rsa.getPublic().getEncoded()));
        KeyPairGenerator ecGen = KeyPairGenerator.getInstance("EC");
        ecGen.initialize(new ECGenParameterSpec("secp256r1"));
        ec = ecGen.generateKeyPair();
        props.setEcdsaPublicKey(Base64.getEncoder().encodeToString(ec.getPublic().getEncoded()));

        // SM2 key pair (GM/T 0003 sm2p256v1) via BC named curve params
        X9ECParameters x9 = GMNamedCurves.getByName("sm2p256v1");
        BigInteger d = new BigInteger("3945208F7B2144B13F36E38AC6D39F95889393692860B51A42FB81EF4DF7C5B8", 16);
        byte[] privBytes = toFixed32(d);
        ECPointHolder pub = pointOf(x9, d);
        sm2Priv = privBytes;
        sm2PubRaw = pub.encoded;
        props.setSm2PrivateKey(HexUtils.toHex(privBytes));
        props.setSm2PublicKey(HexUtils.toHex(sm2PubRaw));
        crypto = new GbCryptoService(props);
        verifier = new SignatureVerifyService(props);
    }

    private byte[] toFixed32(BigInteger v) {
        byte[] b = v.toByteArray();
        if (b.length == 32) return b;
        byte[] out = new byte[32];
        if (b.length > 32) System.arraycopy(b, b.length - 32, out, 0, 32);
        else System.arraycopy(b, 0, out, 32 - b.length, b.length);
        return out;
    }

    private record ECPointHolder(byte[] encoded) {}
    private ECPointHolder pointOf(X9ECParameters x9, BigInteger d) {
        return new ECPointHolder(x9.getG().multiply(d).normalize().getEncoded(false));
    }

    @Test
    @DisplayName("加密方式 0x01 不加密/0x03 AES/0x05 SM4/0x02 RSA/0x04 SM2 加解密往返")
    void encryptDecryptRoundTrip() {
        byte[] plain = "hello-32960-data-unit".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(plain, crypto.encrypt(0x01, plain));
        assertArrayEquals(plain, crypto.decrypt(0x01, crypto.encrypt(0x01, plain)));
        for (int method : new int[]{0x02, 0x03, 0x04, 0x05}) {
            byte[] cipher = crypto.encrypt(method, plain);
            assertFalse(java.util.Arrays.equals(plain, cipher), "method 0x" + Integer.toHexString(method));
            assertArrayEquals(plain, crypto.decrypt(method, cipher), "method 0x" + Integer.toHexString(method));
        }
        crypto.validateMethod(0x01);
        crypto.validateMethod(0x05);
    }

    @Test
    @DisplayName("加密方式未配置密钥/0xFE/0xFF/未知 明确报错（不假实现）")
    void unsupportedAndMissingKey() {
        assertTrue(assertThrows(RsmsException.class, () -> crypto.encrypt(0xFE, new byte[]{1})).getErrorCode()
                == RsmsErrorCode.VERSION_UNSUPPORTED);
        assertTrue(assertThrows(RsmsException.class, () -> crypto.decrypt(0xFF, new byte[]{1})).getErrorCode()
                == RsmsErrorCode.VERSION_UNSUPPORTED);
        assertEquals(RsmsErrorCode.VERSION_UNSUPPORTED,
                assertThrows(RsmsException.class, () -> crypto.encrypt(0x06, new byte[]{1})).getErrorCode());
        RsmsSecurityProperties empty = new RsmsSecurityProperties();
        GbCryptoService missing = new GbCryptoService(empty);
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.encrypt(0x03, new byte[]{1})).getErrorCode());
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.encrypt(0x02, new byte[]{1})).getErrorCode());
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.encrypt(0x04, new byte[]{1})).getErrorCode());
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.encrypt(0x05, new byte[]{1})).getErrorCode());
    }

    @Test
    @DisplayName("签名验签：RSA(SHA256withRSA)/ECC(SHA256withECDSA)/SM2(BC SM2Signer)，错误数据/类型/缺密钥")
    void signatureVerify() throws Exception {
        byte[] data = "32960-signed-content".getBytes(StandardCharsets.UTF_8);
        // RSA
        Signature rsaSigner = Signature.getInstance("SHA256withRSA");
        rsaSigner.initSign(rsa.getPrivate());
        rsaSigner.update(data);
        byte[] rsaSig = rsaSigner.sign();
        int half = rsaSig.length / 2;
        byte[] r = java.util.Arrays.copyOfRange(rsaSig, 0, half);
        byte[] s = java.util.Arrays.copyOfRange(rsaSig, half, rsaSig.length);
        assertTrue(verifier.verify(0x02, data, r, s));
        assertFalse(verifier.verify(0x02, "tampered".getBytes(StandardCharsets.UTF_8), r, s));

        // ECDSA
        Signature ecSigner = Signature.getInstance("SHA256withECDSA");
        ecSigner.initSign(ec.getPrivate());
        ecSigner.update(data);
        byte[] derSig = ecSigner.sign();
        ASN1Sequence seq = ASN1Sequence.getInstance(derSig);
        byte[] er = ((ASN1Integer) seq.getObjectAt(0)).getValue().toByteArray();
        byte[] es = ((ASN1Integer) seq.getObjectAt(1)).getValue().toByteArray();
        assertTrue(verifier.verify(0x03, data, er, es));
        assertFalse(verifier.verify(0x03, "bad".getBytes(StandardCharsets.UTF_8), er, es));

        // SM2：与服务内部一致的私钥/公钥签名
        X9ECParameters x9 = GMNamedCurves.getByName("sm2p256v1");
        ECDomainParameters domain = new ECDomainParameters(x9.getCurve(), x9.getG(), x9.getN(), x9.getH());
        BigInteger d = new BigInteger(1, sm2Priv);
        ECPrivateKeyParameters priv = new ECPrivateKeyParameters(d, domain);
        ECPublicKeyParameters pub = new ECPublicKeyParameters(x9.getCurve().decodePoint(sm2PubRaw), domain);
        SM2Signer signer = new SM2Signer();
        byte[] userId = "1234567812345678".getBytes(StandardCharsets.UTF_8);
        signer.init(true, new ParametersWithID(new ParametersWithRandom(priv, new SecureRandom()), userId));
        signer.update(data, 0, data.length);
        byte[] sm2Der = signer.generateSignature();
        ASN1Sequence sm2Seq = ASN1Sequence.getInstance(sm2Der);
        byte[] sr = ((ASN1Integer) sm2Seq.getObjectAt(0)).getValue().toByteArray();
        byte[] ss = ((ASN1Integer) sm2Seq.getObjectAt(1)).getValue().toByteArray();
        assertTrue(verifier.verify(0x01, data, sr, ss));
        assertFalse(verifier.verify(0x01, "bad".getBytes(StandardCharsets.UTF_8), sr, ss));

        // 未知签名类型/缺公钥明确报错
        assertEquals(RsmsErrorCode.VERSION_UNSUPPORTED,
                assertThrows(RsmsException.class, () -> verifier.verify(0x09, data, "01", "02")).getErrorCode());
        RsmsSecurityProperties empty = new RsmsSecurityProperties();
        SignatureVerifyService missing = new SignatureVerifyService(empty);
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.verify(0x01, data, "01", "02")).getErrorCode());
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.verify(0x02, data, "01", "02")).getErrorCode());
        assertEquals(RsmsErrorCode.CREDENTIAL_INVALID,
                assertThrows(RsmsException.class, () -> missing.verify(0x03, data, "01", "02")).getErrorCode());
    }

    @Test
    @DisplayName("报文签名范围（表7/表9 签名开始标识）：verifyPacketSignature 验证数据单元时间..签名前")
    void verifyPacketSignatureRange() throws Exception {
        byte[] data = "realtime-data-with-signature".getBytes(StandardCharsets.UTF_8);
        Signature rsaSigner = Signature.getInstance("SHA256withRSA");
        rsaSigner.initSign(rsa.getPrivate());
        rsaSigner.update(data);
        byte[] rsaSig = rsaSigner.sign();
        int half = rsaSig.length / 2;
        byte[] r = java.util.Arrays.copyOfRange(rsaSig, 0, half);
        byte[] s = java.util.Arrays.copyOfRange(rsaSig, half, rsaSig.length);
        byte[] dataUnit = new byte[data.length + 1 + 1 + 2 + r.length + 2 + s.length];
        int pos = 0;
        System.arraycopy(data, 0, dataUnit, pos, data.length);
        pos += data.length;
        dataUnit[pos++] = (byte) 0xFF; // 表9 签名数据开始标识（位于数据与签名之间，不属于被签名范围）
        dataUnit[pos++] = 0x02; // RSA
        dataUnit[pos++] = (byte) (r.length >> 8);
        dataUnit[pos++] = (byte) r.length;
        System.arraycopy(r, 0, dataUnit, pos, r.length);
        pos += r.length;
        dataUnit[pos++] = (byte) (s.length >> 8);
        dataUnit[pos++] = (byte) s.length;
        System.arraycopy(s, 0, dataUnit, pos, s.length);
        GbPacket packet = new GbPacket();
        packet.setDataUnit(dataUnit);
        SignatureInfo info = new SignatureInfo();
        info.setPresent(true);
        info.setSignatureType(0x02);
        info.setRLength(r.length);
        info.setRHex(HexUtils.toHex(r));
        info.setSLength(s.length);
        info.setSHex(HexUtils.toHex(s));
        packet.setSignature(info);
        assertTrue(verifier.verifyPacketSignature(packet));

        dataUnit[5] ^= 0x01; // 篡改被签名数据
        GbPacket tampered = new GbPacket();
        tampered.setDataUnit(dataUnit);
        tampered.setSignature(info);
        assertFalse(verifier.verifyPacketSignature(tampered));
        GbPacket noSig = new GbPacket();
        assertEquals(RsmsErrorCode.INVALID_ARGUMENT,
                assertThrows(RsmsException.class, () -> verifier.verifyPacketSignature(noSig)).getErrorCode());
    }
}
