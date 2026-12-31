package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 平台凭据 AES-GCM 加解密（主密钥来自 rsms.security.credential-key / RSMS_CREDENTIAL_KEY）。
 */
@Component
public class CredentialCipher {

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;

    private final byte[] key;

    public CredentialCipher(@Value("${rsms.security.credential-key:}") String base64Key) {
        this.key = parseKey(base64Key);
    }

    public static CredentialCipher withKey(String base64Key) {
        return new CredentialCipher(base64Key);
    }

    public boolean isConfigured() {
        return key != null && key.length > 0;
    }

    public String encrypt(String plaintext) {
        if (!isConfigured()) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "凭据加密主密钥未配置(RSMS_CREDENTIAL_KEY)");
        }
        if (plaintext == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            new SecureRandom().nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.INTERNAL_ERROR, "凭据加密失败");
        }
    }

    public String decrypt(String cipherText) {
        if (!isConfigured()) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "凭据加密主密钥未配置(RSMS_CREDENTIAL_KEY)");
        }
        if (!StringUtils.hasText(cipherText)) {
            return null;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(cipherText);
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(combined, IV_LENGTH, combined.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new RsmsException(RsmsErrorCode.CREDENTIAL_INVALID, "凭据解密失败");
        }
    }

    private byte[] parseKey(String base64Key) {
        if (!StringUtils.hasText(base64Key)) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(base64Key.trim());
            return decoded.length == 16 || decoded.length == 24 || decoded.length == 32 ? decoded : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
