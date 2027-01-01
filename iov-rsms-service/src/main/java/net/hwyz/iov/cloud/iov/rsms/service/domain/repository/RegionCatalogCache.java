package net.hwyz.iov.cloud.iov.rsms.service.domain.repository;

import java.time.Duration;

/**
 * 行政区划目录缓存端口（Redis 等实现可降级）。
 *
 * @author hwyz_leo
 */
public interface RegionCatalogCache {

    /**
     * 读取目录快照原始 JSON；缓存异常或未命中返回 null。
     *
     * @return 快照 JSON 或 null
     */
    String readRaw();

    /**
     * 写入目录快照原始 JSON（带物理 TTL）；写入异常不影响主流程。
     *
     * @param payload 快照 JSON
     * @param ttl     物理过期时间
     */
    void writeRaw(String payload, Duration ttl);

    /**
     * 清除目录快照缓存。
     */
    void evict();
}
