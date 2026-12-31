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
 * 持久化对象 MessageAnomalyPo（表 rsms_message_anomaly）。
 */
@Data
@TableName("rsms_message_anomaly")
public class MessageAnomalyPo implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String anomalyId;
    private String messageId;
    private String vin;
    private String protocolVersion;
    private String anomalyType;
    private String severity;
    private String errorCode;
    private String fieldName;
    private String rawValue;
    private String detail;
    private byte[] rawPayload;
    private String rawHex;
    private String traceId;
    private String handlingStatus;
    @TableField(value = "receive_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant receiveTime;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
}
