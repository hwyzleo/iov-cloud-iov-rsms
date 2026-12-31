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

/** 持久化对象 ServerPlatformPo（表 tb_server_platform）。 */
@Data
@TableName("tb_server_platform")
public class ServerPlatformPo implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String code;
    private String name;
    private Integer type;
    private String url;
    private Integer port;
    private String protocol;
    private Boolean readWriteSync;
    private Boolean heartbeat;
    private String description;
    private Boolean enabled;
    private String accessStatus;
    private String runState;
    private Integer connectionCount;
    @TableField(value = "last_test_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastTestTime;
    private Boolean lastTestSuccess;
    private String lastTestMessage;
    @TableField(value = "last_connected_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastConnectedTime;
    @TableField(value = "cert_expire_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant certExpireTime;
    private String credentialRef;
    private String connectionParams;
    private String networkParams;
    private String securityParams;
    private Integer rowVersion;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
