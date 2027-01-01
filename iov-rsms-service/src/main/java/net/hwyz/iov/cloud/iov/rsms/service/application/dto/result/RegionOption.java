package net.hwyz.iov.cloud.iov.rsms.service.application.dto.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.RegionNode;

/**
 * 行政区划选项视图（对外代码统一为 6 位）。
 *
 * @author hwyz_leo
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegionOption {

    private String code;
    private String name;
    private String fullName;
    private String level;
    private String parentCode;
    private String provinceCode;
    private String cityCode;
    private String provinceName;
    private String cityName;

    public static RegionOption from(RegionNode node) {
        return RegionOption.builder()
                .code(node.getCode())
                .name(node.getName())
                .fullName(node.getFullName())
                .level(node.getLevel() == null ? null : node.getLevel().name())
                .parentCode(node.getParentCode())
                .provinceCode(node.getProvinceCode())
                .cityCode(node.getCityCode())
                .provinceName(node.getProvinceName())
                .cityName(node.getCityName())
                .build();
    }
}
