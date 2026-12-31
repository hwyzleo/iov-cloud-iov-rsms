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
 * 持久化对象 VehicleAccessPo（表 rsms_vehicle_access）。
 */
@Data
@TableName("rsms_vehicle_access")
public class VehicleAccessPo implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String vin;
    private String modelCode;
    private String powerType;
    private String terminalId;
    private String enterpriseCode;
    private String regionCode;
    private String protocolVersion;
    private String accessStatus;
    @TableField(value = "effective_from", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant effectiveFrom;
    @TableField(value = "effective_to", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant effectiveTo;
    private String lastReportStatus;
    @TableField(value = "last_sampling_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastSamplingTime;
    @TableField(value = "last_receive_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastReceiveTime;
    private String lastMessageId;
    @TableField(value = "last_forward_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastForwardTime;
    @TableField(value = "last_ack_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastAckTime;
    private String abnormalReason;
    private Integer rowVersion;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean deleted;
}
