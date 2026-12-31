package net.hwyz.iov.cloud.iov.rsms.service.domain.protocol;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.AckFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.CommandFlag;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.ProtocolVersion;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GB/T 32960 数据包解析结果（2025/2016 版本隔离）。
 */
@Data
public class GbPacket {
    private ProtocolVersion version;
    private boolean versionDetected;
    private int commandFlag;
    private String commandName;
    private String messageType;
    private int ackFlag;
    private String ackName;
    private String vin;
    private int encryptionMethod;
    private int dataLength;
    private byte[] rawPacket;
    private byte[] dataUnit;
    private int checksum;
    private Integer expectedChecksum;
    private boolean checksumValid;
    private Instant samplingTime;
    private boolean parseSuccess;
    private String errorCode;
    private String errorMessage;

    private Map<String, Object> commandFields = new LinkedHashMap<>();
    private Map<String, Object> rawFields = new LinkedHashMap<>();
    private Map<String, Object> derivedFields = new LinkedHashMap<>();
    private Map<String, FieldValue> fieldValues = new LinkedHashMap<>();
    private List<InfoItem> infoItems = new ArrayList<>();
    private SignatureInfo signature;
    private List<ValidationIssue> issues = new ArrayList<>();

    @JsonIgnore
    public boolean hasIssue(String type) {
        return issues.stream().anyMatch(i -> type.equals(i.getType()));
    }

    public InfoItem firstItemOfType(int typeCode) {
        return infoItems.stream().filter(i -> i.getTypeCode() == typeCode).findFirst().orElse(null);
    }
}
