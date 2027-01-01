package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.RegionLevel;

/**
 * 行政区划目录节点（对外代码统一为 6 位）。
 *
 * @author hwyz_leo
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegionNode {

    /** 6 位行政区划代码 */
    private String code;

    /** 名称 */
    private String name;

    /** 完整名称（省/省+市/省+市+县，按规则省略占位市段） */
    private String fullName;

    /** 层级 */
    private RegionLevel level;

    /** 6 位上级代码（省级为 null） */
    private String parentCode;

    /** 6 位省级代码 */
    private String provinceCode;

    /** 6 位市级代码（省级为 null） */
    private String cityCode;

    /** 省级名称 */
    private String provinceName;

    /** 市级名称（省级为 null） */
    private String cityName;
}
