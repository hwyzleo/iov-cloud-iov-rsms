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

/** 持久化对象 ClientPlatformStatePo（表 tb_client_platform_state）。 */
@Data
@TableName("tb_client_platform_state")
public class ClientPlatformStatePo implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private Long clientPlatformId;
    private String state;
    private String sessionId;
    private String remoteAddress;
    @TableField(value = "connected_at", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant connectedAt;
    @TableField(value = "last_heartbeat_at", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastHeartbeatAt;
    private Integer lastLoginSn;
    private Integer failureCount;
    @TableField(value = "next_retry_at", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant nextRetryAt;
    private String lastError;
    private Integer rowVersion;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
