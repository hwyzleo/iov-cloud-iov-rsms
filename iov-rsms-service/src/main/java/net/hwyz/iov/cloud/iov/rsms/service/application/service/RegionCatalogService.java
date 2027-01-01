package net.hwyz.iov.cloud.iov.rsms.service.application.service;

import lombok.extern.slf4j.Slf4j;
import net.hwyz.iov.cloud.edd.dict.api.service.DictionaryService;
import net.hwyz.iov.cloud.edd.dict.api.vo.response.DictionaryResponse;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.RegionOption;
import net.hwyz.iov.cloud.iov.rsms.service.common.enums.RegionLevel;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.common.util.JsonUtils;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.RegionCatalogSnapshot;
import net.hwyz.iov.cloud.iov.rsms.service.domain.model.RegionNode;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.RegionCatalogCache;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RegionCatalogProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 行政区划目录应用服务（IOV-RSMS CR-005）：
 * 调用 EDD-DICT 的 province/city/county 三字典组装省市区目录（对外统一 6 位码），
 * Redis 1h + 本地 10min 缓存 + 30s 负缓存；依赖失败返回 610004 语义。
 *
 * @author hwyz_leo
 */
@Slf4j
@Service
public class RegionCatalogService {

    public static final String DICT_PROVINCE = "province";
    public static final String DICT_CITY = "city";
    public static final String DICT_COUNTY = "county";

    public static final int DEFAULT_LIMIT = 20;
    public static final int MAX_LIMIT = 50;

    public static final String DEPENDENCY_UNAVAILABLE_MESSAGE = "行政区划字典服务暂不可用";

    /**
     * 省略市段判定集合：市级名称为占位或与省级同名时不拼市段。
     */
    private static final Set<String> OMIT_CITY_SEGMENT_NAMES = Set.of(
            "市辖区", "县", "省直辖县级行政区划", "自治区直辖县级行政区划");

    private final DictionaryService dictionaryService;
    private final RegionCatalogCache regionCatalogCache;
    private final RegionCatalogProperties properties;
    private final Clock clock;

    /**
     * 并发刷新保护锁（单实例 single-flight）。
     */
    private final Object refreshLock = new Object();

    private volatile LocalCacheEntry localEntry;
    private volatile long negativeCacheUntil;

    @Autowired
    public RegionCatalogService(DictionaryService dictionaryService,
                                RegionCatalogCache regionCatalogCache,
                                RegionCatalogProperties properties) {
        this(dictionaryService, regionCatalogCache, properties, Clock.systemUTC());
    }

    public RegionCatalogService(DictionaryService dictionaryService,
                                RegionCatalogCache regionCatalogCache,
                                RegionCatalogProperties properties,
                                Clock clock) {
        this.dictionaryService = dictionaryService;
        this.regionCatalogCache = regionCatalogCache;
        this.properties = properties == null ? new RegionCatalogProperties() : properties;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    /**
     * 查询行政区划选项。
     *
     * @param levelText  层级（必填：PROVINCE/CITY/COUNTY，trim + 忽略大小写）
     * @param parentCode 上级 6 位代码（CITY 传省级代码，COUNTY 传市级代码；PROVINCE 忽略）
     * @param keyword    关键字（code/name/fullName 模糊匹配，大小写不敏感，trim；空不过滤）
     * @param limit      条数限制（默认 20，≤0 用默认 20，>50 截断为 50）
     * @return 按 code 升序的行政区划选项列表
     */
    public List<RegionOption> listOptions(String levelText, String parentCode, String keyword, Integer limit) {
        RegionLevel level = RegionLevel.parse(levelText);
        if (level == null) {
            throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "level 非法或缺失: " + levelText);
        }
        String parent = parentCode == null ? "" : parentCode.trim();
        if (level != RegionLevel.PROVINCE) {
            if (parent.isEmpty()) {
                return List.of();
            }
            if (!parent.matches("\\d{6}")) {
                throw new RsmsException(RsmsErrorCode.INVALID_ARGUMENT, "parentCode 必须为 6 位数字");
            }
        }
        List<RegionNode> nodes = currentCatalog();
        if (nodes == null || nodes.isEmpty()) {
            return List.of();
        }
        int effectiveLimit = normalizeLimit(limit);
        String lowerKeyword = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String parentPrefix2 = level == RegionLevel.CITY ? parent.substring(0, 2) : null;
        String parentPrefix4 = level == RegionLevel.COUNTY ? parent.substring(0, 4) : null;
        return nodes.stream()
                .filter(node -> node != null && node.getLevel() == level)
                .filter(node -> matchesParent(node, level, parentPrefix2, parentPrefix4))
                .filter(node -> lowerKeyword.isEmpty() || matchesKeyword(node, lowerKeyword))
                .sorted(Comparator.comparing(node -> nullSafe(node.getCode())))
                .limit(effectiveLimit)
                .map(RegionOption::from)
                .toList();
    }

    /**
     * limit 归一化：null/≤0 使用默认 20，>50 截断为 50。
     *
     * @param limit 原始 limit
     * @return 生效 limit
     */
    public static int normalizeLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private static boolean matchesParent(RegionNode node, RegionLevel level,
                                         String parentPrefix2, String parentPrefix4) {
        if (level == RegionLevel.PROVINCE) {
            return true;
        }
        if (level == RegionLevel.CITY) {
            String provinceCode = node.getProvinceCode();
            return provinceCode != null && provinceCode.length() >= 2
                    && provinceCode.substring(0, 2).equals(parentPrefix2);
        }
        String cityCode = node.getCityCode();
        return cityCode != null && cityCode.length() >= 4
                && cityCode.substring(0, 4).equals(parentPrefix4);
    }

    private static boolean matchesKeyword(RegionNode node, String lowerKeyword) {
        return contains(node.getCode(), lowerKeyword)
                || contains(node.getName(), lowerKeyword)
                || contains(node.getFullName(), lowerKeyword);
    }

    private static boolean contains(String text, String lowerKeyword) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(lowerKeyword);
    }

    // ================= 缓存与加载 =================

    private List<RegionNode> currentCatalog() {
        long now = clock.millis();
        LocalCacheEntry entry = localEntry;
        if (isLocalFresh(entry, now)) {
            return entry.snapshot().getNodes();
        }
        if (isNegativeCached(now)) {
            throw dependencyUnavailable();
        }
        synchronized (refreshLock) {
            now = clock.millis();
            entry = localEntry;
            if (isLocalFresh(entry, now)) {
                return entry.snapshot().getNodes();
            }
            if (isNegativeCached(now)) {
                throw dependencyUnavailable();
            }
            RegionCatalogSnapshot redisSnapshot = readRedisSnapshot();
            if (isRedisSnapshotFresh(redisSnapshot, now)) {
                localEntry = new LocalCacheEntry(redisSnapshot, now);
                return redisSnapshot.getNodes();
            }
            List<RegionNode> loaded = loadFromDictionary();
            if (loaded == null || loaded.isEmpty()) {
                negativeCacheUntil = clock.millis() + ms(properties.getNegativeCacheTtl(),
                        RegionCatalogPropertiesDefaults.NEGATIVE_CACHE_TTL);
                log.warn("行政区划字典加载失败，返回 610004 并记录 {}ms 负缓存",
                        ms(properties.getNegativeCacheTtl(), RegionCatalogPropertiesDefaults.NEGATIVE_CACHE_TTL));
                throw dependencyUnavailable();
            }
            long loadedAt = clock.millis();
            RegionCatalogSnapshot fresh = RegionCatalogSnapshot.builder()
                    .version(RegionCatalogSnapshot.CURRENT_VERSION)
                    .loadedAt(loadedAt)
                    .nodes(loaded)
                    .build();
            writeRedisSnapshot(fresh);
            localEntry = new LocalCacheEntry(fresh, loadedAt);
            negativeCacheUntil = 0L;
            return loaded;
        }
    }

    private RsmsException dependencyUnavailable() {
        return new RsmsException(RsmsErrorCode.DEPENDENCY_UNAVAILABLE, DEPENDENCY_UNAVAILABLE_MESSAGE);
    }

    private boolean isNegativeCached(long now) {
        return now < negativeCacheUntil;
    }

    private boolean isLocalFresh(LocalCacheEntry entry, long now) {
        if (entry == null || entry.snapshot() == null || !isUsableSnapshot(entry.snapshot())) {
            return false;
        }
        long ttl = ms(properties.getLocalCacheTtl(), RegionCatalogPropertiesDefaults.LOCAL_CACHE_TTL);
        long age = now - entry.storedAt();
        return age >= 0 && age < ttl;
    }

    private boolean isRedisSnapshotFresh(RegionCatalogSnapshot snapshot, long now) {
        if (!isUsableSnapshot(snapshot)) {
            return false;
        }
        long ttl = ms(properties.getCacheTtl(), RegionCatalogPropertiesDefaults.REDIS_CACHE_TTL);
        long age = now - snapshot.getLoadedAt();
        return age >= 0 && age < ttl;
    }

    private static boolean isUsableSnapshot(RegionCatalogSnapshot snapshot) {
        return snapshot != null
                && snapshot.getVersion() == RegionCatalogSnapshot.CURRENT_VERSION
                && snapshot.getNodes() != null
                && !snapshot.getNodes().isEmpty();
    }

    private RegionCatalogSnapshot readRedisSnapshot() {
        String raw;
        try {
            raw = regionCatalogCache.readRaw();
        } catch (Exception e) {
            log.warn("读取区划目录缓存异常，视为未命中：{}", e.getMessage());
            return null;
        }
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            RegionCatalogSnapshot snapshot = JsonUtils.fromJson(raw, RegionCatalogSnapshot.class);
            if (!isUsableSnapshot(snapshot)) {
                log.warn("区划目录缓存无效或版本不兼容，视为未命中");
                return null;
            }
            return snapshot;
        } catch (Exception e) {
            log.warn("区划目录缓存反序列化失败，视为未命中：{}", e.getMessage());
            return null;
        }
    }

    private void writeRedisSnapshot(RegionCatalogSnapshot snapshot) {
        try {
            String raw = JsonUtils.toJson(snapshot);
            regionCatalogCache.writeRaw(raw, properties.getCacheTtl() == null
                    ? RegionCatalogPropertiesDefaults.REDIS_CACHE_TTL : properties.getCacheTtl());
        } catch (Exception e) {
            log.warn("写入区划目录缓存失败（不影响本次返回）：{}", e.getMessage());
        }
    }

    private long ms(Duration duration, Duration fallback) {
        Duration effective = duration == null ? fallback : duration;
        return effective.toMillis();
    }

    private List<RegionNode> loadFromDictionary() {
        DictionaryResponse province = fetchDictionary(DICT_PROVINCE);
        DictionaryResponse city = fetchDictionary(DICT_CITY);
        DictionaryResponse county = fetchDictionary(DICT_COUNTY);
        if (isUnavailable(province) || isUnavailable(city) || isUnavailable(county)) {
            log.warn("行政区划字典拉取不完整或为空 province={} city={} county={}",
                    province != null, city != null, county != null);
            return null;
        }
        List<RegionNode> assembled = assemble(province, city, county);
        if (assembled == null) {
            log.warn("行政区划字典内容无法组装为有效目录");
            return null;
        }
        return assembled;
    }

    private DictionaryResponse fetchDictionary(String code) {
        try {
            return dictionaryService.getDictionary(code);
        } catch (Exception e) {
            log.warn("调用 EDD-DICT 获取区划字典[{}]失败：{}", code, e.getMessage());
            return null;
        }
    }

    private static boolean isUnavailable(DictionaryResponse response) {
        return response == null || response.getItems() == null || response.getItems().isEmpty();
    }

    // ================= 目录组装 =================

    /**
     * 将 EDD-DICT 三字典组装为对外 6 位码目录；内容无法形成有效省/市/县节点时返回 null。
     */
    private List<RegionNode> assemble(DictionaryResponse provinceResponse,
                                      DictionaryResponse cityResponse,
                                      DictionaryResponse countyResponse) {
        Map<String, RegionNode> provinceMap = new LinkedHashMap<>();
        for (Map<String, Object> item : items(provinceResponse)) {
            if (item == null) {
                continue;
            }
            String rawCode = firstValue(item, "code", "province_code");
            String name = value(item.get("name"));
            String code = toSixDigitCode(rawCode);
            if (code == null || isBlank(name)) {
                continue;
            }
            provinceMap.put(code, RegionNode.builder()
                    .code(code)
                    .name(name)
                    .level(RegionLevel.PROVINCE)
                    .parentCode(null)
                    .provinceCode(code)
                    .cityCode(null)
                    .provinceName(name)
                    .cityName(null)
                    .fullName(name)
                    .build());
        }

        Map<String, RegionNode> cityMap = new LinkedHashMap<>();
        for (Map<String, Object> item : items(cityResponse)) {
            if (item == null) {
                continue;
            }
            String name = value(item.get("name"));
            String rawCityCode = firstValue(item, "city_code", "code");
            String code = toSixDigitCode(rawCityCode);
            if (code == null || isBlank(name)) {
                continue;
            }
            String rawProvinceCode = value(item.get("province_code"));
            String provinceCode = toSixDigitCode(rawProvinceCode);
            if (provinceCode == null) {
                provinceCode = code.substring(0, 2) + "0000";
            }
            RegionNode province = provinceMap.get(provinceCode);
            String provinceName = province == null ? null : province.getName();
            String fullName = buildFullName(RegionLevel.CITY, provinceName, name, name);
            cityMap.put(code, RegionNode.builder()
                    .code(code)
                    .name(name)
                    .level(RegionLevel.CITY)
                    .parentCode(provinceCode)
                    .provinceCode(provinceCode)
                    .cityCode(code)
                    .provinceName(provinceName)
                    .cityName(name)
                    .fullName(fullName)
                    .build());
        }

        Map<String, RegionNode> catalog = new LinkedHashMap<>();
        provinceMap.values().forEach(node -> catalog.putIfAbsent(nodeKey(node), node));
        cityMap.values().forEach(node -> catalog.putIfAbsent(nodeKey(node), node));

        Set<String> citiesWithCounties = new HashSet<>();
        int realCountyCount = 0;
        for (Map<String, Object> item : items(countyResponse)) {
            if (item == null) {
                continue;
            }
            String name = value(item.get("name"));
            String rawCode = firstValue(item, "code", "county_code");
            String code = toSixDigitCode(rawCode);
            if (code == null || isBlank(name)) {
                continue;
            }
            String rawCityCode = value(item.get("city_code"));
            String cityCode = toSixDigitCode(rawCityCode);
            if (cityCode == null) {
                cityCode = code.substring(0, 4) + "00";
            }
            citiesWithCounties.add(cityCode);
            RegionNode city = cityMap.get(cityCode);
            String provinceCode = city != null ? city.getProvinceCode() : cityCode.substring(0, 2) + "0000";
            String provinceName = city != null ? city.getProvinceName() : null;
            if (provinceName == null) {
                RegionNode province = provinceMap.get(provinceCode);
                provinceName = province == null ? null : province.getName();
            }
            String cityName = city != null ? city.getName() : null;
            String fullName = buildFullName(RegionLevel.COUNTY, provinceName, cityName, name);
            RegionNode node = RegionNode.builder()
                    .code(code)
                    .name(name)
                    .level(RegionLevel.COUNTY)
                    .parentCode(cityCode)
                    .provinceCode(provinceCode)
                    .cityCode(cityCode)
                    .provinceName(provinceName)
                    .cityName(cityName)
                    .fullName(fullName)
                    .build();
            if (catalog.putIfAbsent(nodeKey(node), node) == null) {
                realCountyCount++;
            }
        }

        if (provinceMap.isEmpty() || cityMap.isEmpty() || realCountyCount == 0) {
            return null;
        }

        // 无真实县级子节点的地级市合成虚拟 COUNTY 节点（code = 4 位市码 + "00"）
        for (RegionNode city : cityMap.values()) {
            if (citiesWithCounties.contains(city.getCode())) {
                continue;
            }
            if (city.getCode() == null || city.getCode().length() != 6) {
                log.warn("地级市代码[{}]不是 6 位，跳过虚拟县级节点合成", city.getCode());
                continue;
            }
            RegionNode virtualCounty = RegionNode.builder()
                    .code(city.getCode())
                    .name(city.getName())
                    .level(RegionLevel.COUNTY)
                    .parentCode(city.getCode())
                    .provinceCode(city.getProvinceCode())
                    .cityCode(city.getCode())
                    .provinceName(city.getProvinceName())
                    .cityName(city.getName())
                    .fullName(city.getFullName())
                    .build();
            catalog.putIfAbsent(nodeKey(virtualCounty), virtualCounty);
        }
        return new ArrayList<>(catalog.values());
    }

    private static String nodeKey(RegionNode node) {
        return node.getLevel().name() + ":" + node.getCode();
    }

    private static List<Map<String, Object>> items(DictionaryResponse response) {
        if (response == null || response.getItems() == null) {
            return List.of();
        }
        return response.getItems();
    }

    private static String firstValue(Map<String, Object> item, String... keys) {
        for (String key : keys) {
            String candidate = value(item.get(key));
            if (!isBlank(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static String value(Object raw) {
        if (raw == null) {
            return null;
        }
        String text;
        if (raw instanceof Number number) {
            try {
                text = new BigDecimal(number.toString()).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException e) {
                text = number.toString();
            }
        } else {
            text = String.valueOf(raw);
        }
        text = text.trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * 将 2/4/6 位行政区划代码统一右补零为 6 位（2 位省码、4 位市码、6 位县码）。
     */
    private static String toSixDigitCode(String raw) {
        if (raw == null) {
            return null;
        }
        String text = raw.trim();
        if (text.matches("\\d+\\.0+")) {
            text = text.substring(0, text.indexOf('.'));
        }
        if (!text.matches("\\d{1,6}")) {
            return null;
        }
        StringBuilder sb = new StringBuilder(text);
        while (sb.length() < 6) {
            sb.append('0');
        }
        return sb.toString();
    }

    private static boolean isBlank(String text) {
        return text == null || text.trim().isEmpty();
    }

    // ================= fullName 规则 =================

    private static String buildFullName(RegionLevel level, String provinceName, String cityName, String name) {
        if (level == RegionLevel.PROVINCE) {
            return name;
        }
        boolean omitCity = omitCitySegment(provinceName, cityName);
        if (level == RegionLevel.CITY) {
            if (omitCity) {
                return firstNonBlank(provinceName, name);
            }
            return joinParts(provinceName, cityName);
        }
        if (omitCity || (name != null && name.equals(cityName))) {
            return joinParts(provinceName, name);
        }
        return joinParts(provinceName, cityName, name);
    }

    private static boolean omitCitySegment(String provinceName, String cityName) {
        if (isBlank(cityName)) {
            return true;
        }
        if (cityName.equals(provinceName)) {
            return true;
        }
        return OMIT_CITY_SEGMENT_NAMES.contains(cityName.trim());
    }

    private static String joinParts(String... parts) {
        List<String> values = new ArrayList<>();
        for (String part : parts) {
            if (!isBlank(part)) {
                values.add(part.trim());
            }
        }
        return String.join(" ", values);
    }

    private static String firstNonBlank(String first, String second) {
        if (!isBlank(first)) {
            return first.trim();
        }
        return isBlank(second) ? null : second.trim();
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private record LocalCacheEntry(RegionCatalogSnapshot snapshot, long storedAt) {
    }

    private static final class RegionCatalogPropertiesDefaults {
        private static final Duration REDIS_CACHE_TTL = Duration.ofHours(1);
        private static final Duration LOCAL_CACHE_TTL = Duration.ofMinutes(10);
        private static final Duration NEGATIVE_CACHE_TTL = Duration.ofSeconds(30);
    }
}
