package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 实时信息上报中的一个信息体（TLV 项）。
 */
@Data
public class InfoItem {
    private int typeCode;
    private String typeName;
    private int index;
    private String rawHex;
    private Map<String, Object> rawFields = new LinkedHashMap<>();
    private Map<String, Object> derivedFields = new LinkedHashMap<>();
    private Map<String, FieldValue> fieldValues = new LinkedHashMap<>();
}
