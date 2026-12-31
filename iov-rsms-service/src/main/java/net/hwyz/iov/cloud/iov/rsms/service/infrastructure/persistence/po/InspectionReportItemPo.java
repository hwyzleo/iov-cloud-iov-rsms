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

/** 持久化对象 InspectionReportItemPo（表 rsms_inspection_report_item）。 */
@Data
@TableName("rsms_inspection_report_item")
public class InspectionReportItemPo implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String reportId;
    private String itemCategory;
    private String itemType;
    private String itemCode;
    private Integer totalDataCount;
    private Integer errorDataCount;
    private Integer totalVehicleCount;
    private Integer errorVehicleCount;
    private String description;
    private Integer rowVersion;
    @TableField(value = "create_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant createTime;
    @TableField(value = "update_time", jdbcType = JdbcType.TIMESTAMP, typeHandler = UtcInstantTypeHandler.class)
    private Instant updateTime;
    private String createBy;
    private String updateBy;
    private Boolean rowValid;
}
