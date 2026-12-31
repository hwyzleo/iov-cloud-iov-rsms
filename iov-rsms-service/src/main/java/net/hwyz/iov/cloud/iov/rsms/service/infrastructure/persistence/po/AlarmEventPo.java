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
 * 持久化对象 AlarmEventPo（表 rsms_alarm_event）。
 */
@Data
@TableName("rsms_alarm_event")
public class AlarmEventPo implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String alarmId;
    private String vin;
    private String alarmType;
    private Integer level;
    private Long generalFlags;
    private String faultyBits;
    private String faultCodes;
    private String status;
    @TableField(value = "occurred_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant occurredTime;
    @TableField(value = "cleared_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant clearedTime;
    @TableField(value = "last_seen_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastSeenTime;
    private String beforeDataJson;
    private String afterDataJson;
    private String messageId;
    private String relatedMessageIds;
    private String deliveryStatus;
    private String ackStatus;
    @TableField(value = "ack_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant ackTime;
    private Boolean handled;
    @TableField(value = "handled_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant handledTime;
    private String rawAlarmJson;
    private String traceId;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
}
