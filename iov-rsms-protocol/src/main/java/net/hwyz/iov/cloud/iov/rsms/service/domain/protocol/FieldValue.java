package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 字段原始值与业务衍生值（分别保留，不把特殊值当正常值）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class FieldValue {
    private Object raw;
    private String rawHex;
    private Object derived;
    private String unit;
    private String quality;
}
