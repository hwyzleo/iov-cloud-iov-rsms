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
 * 持久化对象 PlatformTargetPo（表 rsms_platform_target）。
 */
@Data
@TableName("rsms_platform_target")
public class PlatformTargetPo implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String targetId;
    private String platformRole;
    private String platformType;
    private String name;
    private String code;
    private String regionCode;
    private String protocolVersion;
    private String endpointUrl;
    private String connectionParams;
    private String networkParams;
    private String securityParams;
    private String credentialRef;
    private String username;
    private String vehicleScope;
    private String messageMapping;
    private String accessStatus;
    private Boolean enabled;
    @TableField(value = "last_test_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastTestTime;
    private Boolean lastTestSuccess;
    private String lastTestMessage;
    @TableField(value = "last_connected_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant lastConnectedTime;
    @TableField(value = "cert_expire_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant certExpireTime;
    private Integer rowVersion;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean deleted;
}
