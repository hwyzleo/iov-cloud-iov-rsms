package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import net.hwyz.iov.cloud.framework.mysql.typehandler.UtcInstantTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.io.Serializable;
import java.time.Instant;

/**
 * 持久化对象 GbMessagePo（表 rsms_message）。
 */
@Data
@TableName("rsms_message")
public class GbMessagePo implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String messageId;
    private String vin;
    private String protocolVersion;
    private Integer commandFlag;
    private String messageType;
    private Integer ackFlag;
    private Integer encryptionMethod;
    @TableField(value = "sampling_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant samplingTime;
    @TableField(value = "receive_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant receiveTime;
    private byte[] rawPayload;
    private String rawHex;
    private Integer payloadLength;
    private String parsedJson;
    private String rawFieldsJson;
    private String derivedFieldsJson;
    private String rawVsDerivedJson;
    private String validationStatus;
    private String errorCode;
    private String errorMessage;
    private Boolean duplicateFlag;
    private Boolean outOfOrderFlag;
    private Boolean lateFlag;
    private String traceId;
    private String sourceMessageId;
    private String externalMessageId;
    private String deviceId;
    private String dedupKey;
    private String sampleKey;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
}
