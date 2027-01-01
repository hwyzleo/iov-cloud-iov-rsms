package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.cache;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.RegionCatalogCache;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 行政区划目录 Redis 缓存实现（key: iov:rsms:region:catalog）。
 * Redis 读写异常仅记录告警并降级，不影响主流程。
 *
 * @author hwyz_leo
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisRegionCatalogCache implements RegionCatalogCache {

    public static final String CACHE_KEY = "iov:rsms:region:catalog";

    private static final Duration MIN_TTL = Duration.ofSeconds(1);

    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public String readRaw() {
        try {
            return stringRedisTemplate.opsForValue().get(CACHE_KEY);
        } catch (Exception e) {
            log.warn("读取区划目录缓存失败，视为未命中：{}", e.getMessage());
            return null;
        }
    }

    @Override
    public void writeRaw(String payload, Duration ttl) {
        if (payload == null) {
            return;
        }
        try {
            Duration effective = ttl == null || ttl.compareTo(MIN_TTL) < 0 ? MIN_TTL : ttl;
            stringRedisTemplate.opsForValue().set(CACHE_KEY, payload, effective);
        } catch (Exception e) {
            log.warn("写入区划目录缓存失败（不影响本次返回）：{}", e.getMessage());
        }
    }

    @Override
    public void evict() {
        try {
            stringRedisTemplate.delete(CACHE_KEY);
        } catch (Exception e) {
            log.warn("清除区划目录缓存失败：{}", e.getMessage());
        }
    }
}
