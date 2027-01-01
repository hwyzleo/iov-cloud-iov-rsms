package net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 行政区划目录缓存配置（默认按 CR-005：Redis 1h / 本地 10min / 负缓存 30s）。
 *
 * @author hwyz_leo
 */
@Data
@Component
@ConfigurationProperties(prefix = "rsms.region")
public class RegionCatalogProperties {

    /** Redis 缓存物理/逻辑 TTL（默认 1h） */
    private Duration cacheTtl = Duration.ofHours(1);

    /** 本地内存缓存 TTL（默认 10min） */
    private Duration localCacheTtl = Duration.ofMinutes(10);

    /** EDD-DICT 失败负缓存 TTL（默认 30s） */
    private Duration negativeCacheTtl = Duration.ofSeconds(30);
}
