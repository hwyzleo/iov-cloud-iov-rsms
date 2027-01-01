package net.hwyz.iov.cloud.iov.rsms.service.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 行政区划目录快照（Redis/本地缓存存储结构）。
 *
 * @author hwyz_leo
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegionCatalogSnapshot {

    /** 当前快照结构版本 */
    public static final int CURRENT_VERSION = 1;

    /** 快照版本 */
    private int version;

    /** 加载时间（epoch millis，用于逻辑过期判断） */
    private long loadedAt;

    /** 行政区划节点列表 */
    private List<RegionNode> nodes;
}
