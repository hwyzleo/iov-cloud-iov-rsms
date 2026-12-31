package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import lombok.Data;

/**
 * 2025 车端签名信息（表8）：签名类型 0x01 SM2 / 0x02 RSA / 0x03 ECC，R/S 长度与原始值。
 */
@Data
public class SignatureInfo {
    private int signatureType;
    private String signatureTypeName;
    private int rLength;
    private String rHex;
    private int sLength;
    private String sHex;
    private boolean present;
}
