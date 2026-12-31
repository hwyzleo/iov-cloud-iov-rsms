package net.hwyz.iov.cloud.iov.rsms.service.common.enums;

/**
 * 字段质量标识：正常/异常(0xFE..)/无效(0xFF..)/超范围。
 */
public enum FieldQuality {
    VALID,
    ABNORMAL,
    INVALID,
    OUT_OF_RANGE
}
