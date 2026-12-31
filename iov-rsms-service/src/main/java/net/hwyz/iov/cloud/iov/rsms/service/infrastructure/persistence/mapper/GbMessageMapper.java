package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.persistence.po.GbMessagePo;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface GbMessageMapper extends BaseMapper<GbMessagePo> {
}
