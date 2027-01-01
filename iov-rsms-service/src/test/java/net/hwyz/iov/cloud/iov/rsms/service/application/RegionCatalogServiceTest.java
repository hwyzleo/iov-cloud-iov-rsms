package net.hwyz.iov.cloud.iov.rsms.service.application;

import net.hwyz.iov.cloud.edd.dict.api.service.DictionaryService;
import net.hwyz.iov.cloud.edd.dict.api.vo.response.DictionaryResponse;
import net.hwyz.iov.cloud.iov.rsms.api.error.RsmsErrorCode;
import net.hwyz.iov.cloud.iov.rsms.service.application.dto.result.RegionOption;
import net.hwyz.iov.cloud.iov.rsms.service.application.service.RegionCatalogService;
import net.hwyz.iov.cloud.iov.rsms.service.common.exception.RsmsException;
import net.hwyz.iov.cloud.iov.rsms.service.domain.repository.RegionCatalogCache;
import net.hwyz.iov.cloud.iov.rsms.service.infrastructure.config.RegionCatalogProperties;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DisplayName("行政区划目录服务：EDD-DICT 组装/过滤/缓存/负缓存/降级")
class RegionCatalogServiceTest {

    private DictionaryService dictionaryService;
    private FakeRegionCache cache;
    private MutableClock clock;
    private RegionCatalogProperties properties;
    private RegionCatalogService service;

    @BeforeEach
    void setUp() {
        dictionaryService = mock(DictionaryService.class);
        cache = new FakeRegionCache();
        clock = new MutableClock(1_700_000_000_000L);
        properties = new RegionCatalogProperties();
        stubValidDictionaries(dictionaryService);
        service = new RegionCatalogService(dictionaryService, cache, properties, clock);
    }

    // ================= 组装 =================

    @Test
    @DisplayName("组装：省/市/县统一 6 位码、字段完整、虚拟县级节点与 fullName 省略规则")
    void assemblesSixDigitCatalogWithVirtualCountyAndFullNameRules() {
        List<RegionOption> provinces = service.listOptions("PROVINCE", null, null, 50);
        assertThat(provinces).extracting(RegionOption::getCode)
                .containsExactly("110000", "310000", "440000");
        RegionOption beijing = option(provinces, "110000");
        assertThat(beijing.getLevel()).isEqualTo("PROVINCE");
        assertThat(beijing.getName()).isEqualTo("北京市");
        assertThat(beijing.getFullName()).isEqualTo("北京市");
        assertThat(beijing.getParentCode()).isNull();
        assertThat(beijing.getProvinceCode()).isEqualTo("110000");
        assertThat(beijing.getProvinceName()).isEqualTo("北京市");
        assertThat(beijing.getCityCode()).isNull();
        assertThat(beijing.getCityName()).isNull();

        RegionOption guangdong = option(provinces, "440000");
        assertThat(guangdong.getName()).isEqualTo("广东省");
        assertThat(guangdong.getProvinceCode()).isEqualTo("440000");

        List<RegionOption> shenzhenCities = service.listOptions("CITY", "440000", null, 50);
        assertThat(shenzhenCities).extracting(RegionOption::getCode)
                .containsExactly("440100", "440300", "441900");
        RegionOption shenzhen = option(shenzhenCities, "440300");
        assertThat(shenzhen.getLevel()).isEqualTo("CITY");
        assertThat(shenzhen.getName()).isEqualTo("深圳市");
        assertThat(shenzhen.getFullName()).isEqualTo("广东省 深圳市");
        assertThat(shenzhen.getParentCode()).isEqualTo("440000");
        assertThat(shenzhen.getProvinceCode()).isEqualTo("440000");
        assertThat(shenzhen.getProvinceName()).isEqualTo("广东省");
        assertThat(shenzhen.getCityCode()).isEqualTo("440300");
        assertThat(shenzhen.getCityName()).isEqualTo("深圳市");

        // 直辖市：市名“市辖区”省略市段
        List<RegionOption> beijingCities = service.listOptions("CITY", "110000", null, 50);
        assertThat(beijingCities).extracting(RegionOption::getCode).containsExactly("110100");
        RegionOption beijingCity = beijingCities.get(0);
        assertThat(beijingCity.getName()).isEqualTo("市辖区");
        assertThat(beijingCity.getParentCode()).isEqualTo("110000");
        assertThat(beijingCity.getCityCode()).isEqualTo("110100");
        assertThat(beijingCity.getFullName()).isEqualTo("北京市");

        // 直辖市：市级名与省级名同名时省略市段
        List<RegionOption> shanghaiCities = service.listOptions("CITY", "310000", null, 50);
        assertThat(shanghaiCities).extracting(RegionOption::getCode).containsExactly("310100");
        assertThat(shanghaiCities.get(0).getFullName()).isEqualTo("上海市");

        // 县：省+市+县；数字型 items 字段也能安全转换
        List<RegionOption> shenzhenCounties = service.listOptions("COUNTY", "440300", null, 50);
        assertThat(shenzhenCounties).extracting(RegionOption::getCode)
                .containsExactly("440305", "440306");
        RegionOption nanshan = option(shenzhenCounties, "440305");
        assertThat(nanshan.getLevel()).isEqualTo("COUNTY");
        assertThat(nanshan.getName()).isEqualTo("南山区");
        assertThat(nanshan.getFullName()).isEqualTo("广东省 深圳市 南山区");
        assertThat(nanshan.getParentCode()).isEqualTo("440300");
        assertThat(nanshan.getProvinceCode()).isEqualTo("440000");
        assertThat(nanshan.getCityCode()).isEqualTo("440300");
        assertThat(nanshan.getProvinceName()).isEqualTo("广东省");
        assertThat(nanshan.getCityName()).isEqualTo("深圳市");
        assertThat(option(shenzhenCounties, "440306").getName()).isEqualTo("宝安区");

        // 县：直辖市省略市段
        List<RegionOption> beijingCounties = service.listOptions("COUNTY", "110100", null, 50);
        assertThat(beijingCounties).extracting(RegionOption::getCode).containsExactly("110101");
        assertThat(beijingCounties.get(0).getFullName()).isEqualTo("北京市 东城区");
        assertThat(beijingCounties.get(0).getParentCode()).isEqualTo("110100");

        List<RegionOption> shanghaiCounties = service.listOptions("COUNTY", "310100", null, 50);
        assertThat(shanghaiCounties).extracting(RegionOption::getCode).containsExactly("310101");
        assertThat(shanghaiCounties.get(0).getFullName()).isEqualTo("上海市 黄浦区");

        // 无真实县级子节点的地级市：合成虚拟县级节点（code=4 位市码+"00"）
        List<RegionOption> dongguanCounties = service.listOptions("COUNTY", "441900", null, 50);
        assertThat(dongguanCounties).extracting(RegionOption::getCode).containsExactly("441900");
        RegionOption virtualDongguan = dongguanCounties.get(0);
        assertThat(virtualDongguan.getLevel()).isEqualTo("COUNTY");
        assertThat(virtualDongguan.getCode()).isEqualTo("441900");
        assertThat(virtualDongguan.getName()).isEqualTo("东莞市");
        assertThat(virtualDongguan.getFullName()).isEqualTo("广东省 东莞市");
        assertThat(virtualDongguan.getParentCode()).isEqualTo("441900");
        assertThat(virtualDongguan.getProvinceCode()).isEqualTo("440000");
        assertThat(virtualDongguan.getCityCode()).isEqualTo("441900");
        assertThat(virtualDongguan.getProvinceName()).isEqualTo("广东省");
        assertThat(virtualDongguan.getCityName()).isEqualTo("东莞市");

        List<RegionOption> guangzhouCounties = service.listOptions("COUNTY", "440100", null, 50);
        assertThat(guangzhouCounties).extracting(RegionOption::getCode).containsExactly("440100");
        assertThat(guangzhouCounties.get(0).getName()).isEqualTo("广州市");
        assertThat(guangzhouCounties.get(0).getFullName()).isEqualTo("广东省 广州市");

        // 整个流程仅首次加载一次字典
        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");
    }

    // ================= 查询过滤/排序/limit/参数校验 =================

    @Test
    @DisplayName("查询：parentCode 前 2/前 4 匹配、keyword 名称/码/fullName、trim、排序")
    void filtersByLevelParentKeywordAndSortsByCode() {
        assertThat(service.listOptions("PROVINCE", null, "  广东  ", 20))
                .extracting(RegionOption::getCode).containsExactly("440000");
        assertThat(service.listOptions("PROVINCE", null, "44", 20))
                .extracting(RegionOption::getCode).containsExactly("440000");
        assertThat(service.listOptions("PROVINCE", null, "   ", 20))
                .hasSize(3);

        // CITY 匹配 parentCode 前 2 位（440000 -> 44）
        assertThat(service.listOptions("CITY", "440000", "深圳", 20))
                .extracting(RegionOption::getCode).containsExactly("440300");
        assertThat(service.listOptions("CITY", "449999", null, 20))
                .extracting(RegionOption::getCode).containsExactly("440100", "440300", "441900");
        // COUNTY 匹配 parentCode 前 4 位（440300 -> 4403）
        assertThat(service.listOptions("COUNTY", "440300", "南山区", 20))
                .extracting(RegionOption::getCode).containsExactly("440305");
        assertThat(service.listOptions("COUNTY", "440300", "广东省 深圳市 南山", 20))
                .extracting(RegionOption::getCode).containsExactly("440305");
        // PROVINCE 忽略 parentCode（即使格式非法）
        assertThat(service.listOptions("proVince", "not-a-code", null, 1))
                .extracting(RegionOption::getCode).containsExactly("110000");
    }

    @Test
    @DisplayName("查询：keyword 大小写不敏感匹配 code/name/fullName")
    void keywordIsCaseInsensitive() {
        stubDictionaries(dictionaryService,
                new DictionaryResponse("province", "province", List.of(
                        item("code", "91", "name", "TestProvince"))),
                new DictionaryResponse("city", "city", List.of(
                        item("province_code", "91", "city_code", "9101", "code", "9101", "name", "AlphaCity"))),
                new DictionaryResponse("county", "county", List.of(
                        item("province_code", "91", "city_code", "9101", "code", "910101", "name", "BetaCounty"))));
        RegionCatalogService fresh = new RegionCatalogService(dictionaryService, new FakeRegionCache(), properties, clock);

        assertThat(fresh.listOptions("PROVINCE", null, "testprovince", 20))
                .extracting(RegionOption::getCode).containsExactly("910000");
        assertThat(fresh.listOptions("PROVINCE", null, "9100", 20))
                .extracting(RegionOption::getCode).containsExactly("910000");
        assertThat(fresh.listOptions("CITY", "910000", "alphacity", 20))
                .extracting(RegionOption::getCode).containsExactly("910100");
        assertThat(fresh.listOptions("CITY", "910000", "TESTPROVINCE", 20))
                .extracting(RegionOption::getCode).containsExactly("910100");
        assertThat(fresh.listOptions("COUNTY", "910100", "betacounty", 20))
                .extracting(RegionOption::getCode).containsExactly("910101");
    }

    @Test
    @DisplayName("查询：limit 默认 20、≤0 用默认、>50 截断 50，结果按 code 升序")
    void limitDefaultsAndCapsAt50() {
        List<Map<String, Object>> provinceItems = new ArrayList<>();
        for (int i = 1; i <= 60; i++) {
            String code = String.format("%02d", i);
            provinceItems.add(item("code", code, "name", "省" + i));
        }
        stubDictionaries(dictionaryService,
                new DictionaryResponse("province", "province", provinceItems),
                new DictionaryResponse("city", "city", List.of(
                        item("province_code", "01", "city_code", "0101", "name", "市"))),
                new DictionaryResponse("county", "county", List.of(
                        item("province_code", "01", "city_code", "0101", "code", "010101", "name", "区"))));
        RegionCatalogService fresh = new RegionCatalogService(dictionaryService, new FakeRegionCache(), properties, clock);

        assertThat(fresh.listOptions("PROVINCE", null, null, null)).hasSize(20);
        assertThat(fresh.listOptions("PROVINCE", null, null, 0)).hasSize(20);
        assertThat(fresh.listOptions("PROVINCE", null, null, -5)).hasSize(20);
        assertThat(fresh.listOptions("PROVINCE", null, null, 5)).hasSize(5);
        List<RegionOption> capped = fresh.listOptions("PROVINCE", null, null, 100);
        assertThat(capped).hasSize(50);
        assertThat(capped.get(0).getCode()).isEqualTo("010000");
        assertThat(capped.get(49).getCode()).isEqualTo("500000");
        assertThat(capped).extracting(RegionOption::getCode).isSorted();
        assertThat(fresh.listOptions("PROVINCE", null, null, 51)).hasSize(50);
        assertThat(RegionCatalogService.normalizeLimit(null)).isEqualTo(20);
        assertThat(RegionCatalogService.normalizeLimit(0)).isEqualTo(20);
        assertThat(RegionCatalogService.normalizeLimit(100)).isEqualTo(50);
    }

    @Test
    @DisplayName("查询：CITY/COUNTY 缺 parentCode 返回空列表且不触发依赖调用")
    void missingParentCodeReturnsEmptyWithoutDictionaryCall() {
        assertThat(service.listOptions("CITY", null, null, 20)).isEmpty();
        assertThat(service.listOptions("CITY", "   ", null, 20)).isEmpty();
        assertThat(service.listOptions("COUNTY", null, null, 20)).isEmpty();
        assertThat(service.listOptions("COUNTY", " \t ", null, 20)).isEmpty();
        verifyNoInteractions(dictionaryService);
        assertThat(cache.reads).isZero();
    }

    @Test
    @DisplayName("查询：非法 level/parentCode 抛 INVALID_ARGUMENT(610001)")
    void invalidLevelOrParentCodeThrowsInvalidArgument() {
        assertInvalidArgument(() -> service.listOptions(null, null, null, 20));
        assertInvalidArgument(() -> service.listOptions("", null, null, 20));
        assertInvalidArgument(() -> service.listOptions("TOWN", null, null, 20));
        assertInvalidArgument(() -> service.listOptions("CITY", "44000", null, 20));
        assertInvalidArgument(() -> service.listOptions("CITY", "abcdef", null, 20));
        assertInvalidArgument(() -> service.listOptions("CITY", "4403001", null, 20));
        assertInvalidArgument(() -> service.listOptions("COUNTY", "44030", null, 20));
        verifyNoInteractions(dictionaryService);
    }

    // ================= 缓存 =================

    @Test
    @DisplayName("缓存：本地命中连续请求只调一次 EDD-DICT，且不再读 Redis")
    void localCacheHitAvoidsRedisAndDictionary() {
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        assertThat(cache.reads).isEqualTo(1);
        assertThat(cache.writes).isEqualTo(1);
        assertThat(cache.lastTtl).isEqualTo(Duration.ofHours(1));

        assertThat(service.listOptions("CITY", "440000", null, 20)).hasSize(3);
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);

        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");
        assertThat(cache.reads).isEqualTo(1);
        assertThat(cache.writes).isEqualTo(1);
    }

    @Test
    @DisplayName("缓存：本地 10min 过期后 Redis 1h 内命中，回填本地且不再调 EDD-DICT")
    void expiredLocalReadsValidRedisWithoutCallingDictionary() {
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        assertThat(cache.reads).isEqualTo(1);

        clock.advance(Duration.ofMinutes(10).plusMillis(1));
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        assertThat(cache.reads).isEqualTo(2);
        assertThat(cache.writes).isEqualTo(1);

        // 已回填本地：再过 5 分钟仍本地命中，不读 Redis
        clock.advance(Duration.ofMinutes(5));
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        assertThat(cache.reads).isEqualTo(2);
        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");
    }

    @Test
    @DisplayName("缓存：Redis 1h 过期后重新拉取 EDD-DICT 并写回 Redis/本地")
    void expiredRedisReloadsDictionaryAndWritesBack() {
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        assertThat(cache.writes).isEqualTo(1);

        clock.advance(Duration.ofHours(1).plusMillis(1));
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);

        verify(dictionaryService, times(2)).getDictionary("province");
        verify(dictionaryService, times(2)).getDictionary("city");
        verify(dictionaryService, times(2)).getDictionary("county");
        assertThat(cache.writes).isEqualTo(2);
        assertThat(cache.lastTtl).isEqualTo(Duration.ofHours(1));

        // 重新写入的本地缓存生效
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        verify(dictionaryService, times(2)).getDictionary("province");
    }

    @Test
    @DisplayName("缓存：Redis 读写异常不影响返回，降级回源 EDD-DICT 并本地缓存")
    void redisFailureDegradesToDictionary() {
        cache.failRead = true;
        cache.failWrite = true;
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        verify(dictionaryService, times(1)).getDictionary("province");
        assertThat(cache.reads).isEqualTo(1);
        assertThat(cache.writes).isEqualTo(1);

        clock.advance(Duration.ofMinutes(10).plusMillis(1));
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        verify(dictionaryService, times(2)).getDictionary("province");
        assertThat(cache.reads).isEqualTo(2);
        assertThat(cache.writes).isEqualTo(2);
    }

    // ================= 负缓存与降级 =================

    @Test
    @DisplayName("负缓存：EDD-DICT 异常 → 610004；30s 内不再打 Feign；30s 后可重试成功")
    void negativeCacheOnExceptionAndRetryAfter30s() {
        when(dictionaryService.getDictionary("province")).thenThrow(new RuntimeException("EDD-DICT timeout"));

        assertDependencyUnavailable(() -> service.listOptions("PROVINCE", null, null, 20));
        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");
        assertThat(cache.writes).isZero();

        clock.advance(Duration.ofSeconds(10));
        assertDependencyUnavailable(() -> service.listOptions("PROVINCE", null, null, 20));
        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");

        clock.advance(Duration.ofSeconds(19).plusMillis(999));
        assertDependencyUnavailable(() -> service.listOptions("PROVINCE", null, null, 20));
        verify(dictionaryService, times(1)).getDictionary("province");

        // 30s 后恢复：重新拉取并返回数据，负缓存清除
        clock.advance(Duration.ofMillis(1));
        stubValidDictionaries(dictionaryService);
        assertThat(service.listOptions("PROVINCE", null, null, 20)).hasSize(3);
        verify(dictionaryService, times(2)).getDictionary("province");
        verify(dictionaryService, times(2)).getDictionary("city");
        verify(dictionaryService, times(2)).getDictionary("county");
        assertThat(cache.writes).isEqualTo(1);
    }

    @Test
    @DisplayName("负缓存：任一字典返回 null → 610004；30s 内不再打 Feign；30s 后可重试成功")
    void negativeCacheOnNullDictionary() {
        when(dictionaryService.getDictionary("county")).thenReturn(null);

        assertDependencyUnavailable(() -> service.listOptions("CITY", "440000", null, 20));
        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");

        clock.advance(Duration.ofSeconds(29));
        assertDependencyUnavailable(() -> service.listOptions("CITY", "440000", null, 20));
        verify(dictionaryService, times(1)).getDictionary("county");

        clock.advance(Duration.ofSeconds(1));
        stubValidDictionaries(dictionaryService);
        assertThat(service.listOptions("CITY", "440000", null, 20)).hasSize(3);
        verify(dictionaryService, times(2)).getDictionary("province");
        verify(dictionaryService, times(2)).getDictionary("city");
        verify(dictionaryService, times(2)).getDictionary("county");
    }

    @Test
    @DisplayName("负缓存：字典 items 为空/不完整 → 610004 且 30s 内不再调用")
    void negativeCacheOnEmptyOrIncompleteDictionary() {
        when(dictionaryService.getDictionary("city")).thenReturn(new DictionaryResponse("city", "city", List.of()));

        assertDependencyUnavailable(() -> service.listOptions("PROVINCE", null, null, 20));
        verify(dictionaryService, times(1)).getDictionary("province");
        verify(dictionaryService, times(1)).getDictionary("city");
        verify(dictionaryService, times(1)).getDictionary("county");

        clock.advance(Duration.ofSeconds(15));
        assertDependencyUnavailable(() -> service.listOptions("PROVINCE", null, null, 20));
        verify(dictionaryService, times(1)).getDictionary("city");

        // 非空但全部非法条目，无法组装 → 仍视为不完整
        clock.advance(Duration.ofSeconds(15));
        stubDictionaries(dictionaryService,
                new DictionaryResponse("province", "province", List.of()),
                new DictionaryResponse("city", "city", List.of(item("province_code", "44"))),
                new DictionaryResponse("county", "county", List.of(item("code", "440305", "name", "南山区"))));
        assertDependencyUnavailable(() -> service.listOptions("PROVINCE", null, null, 20));
    }

    // ================= fixtures/helpers =================

    private static void stubValidDictionaries(DictionaryService mockService) {
        stubDictionaries(mockService,
                new DictionaryResponse("province", "province", List.of(
                        item("code", "11", "name", "北京市"),
                        item("code", 44, "name", "广东省"),
                        item("code", "31", "name", "上海市"))),
                new DictionaryResponse("city", "city", List.of(
                        item("province_code", "11", "city_code", "1101", "code", "1101", "name", "市辖区"),
                        item("province_code", 44, "city_code", 4403, "code", "4403", "name", "深圳市"),
                        item("province_code", "44", "code", "4401", "name", "广州市"),
                        item("province_code", "44", "city_code", "4419", "code", "4419", "name", "东莞市"),
                        item("province_code", "31", "city_code", "3101", "code", "3101", "name", "上海市"))),
                new DictionaryResponse("county", "county", List.of(
                        item("province_code", "11", "city_code", "1101", "code", "110101", "name", "东城区"),
                        item("province_code", "44", "city_code", "4403", "code", "440305", "name", "南山区"),
                        item("province_code", 44, "city_code", 4403, "code", 440306, "name", "宝安区"),
                        item("province_code", "31", "city_code", "3101", "code", "310101", "name", "黄浦区"))));
    }

    private static void stubDictionaries(DictionaryService mockService,
                                         DictionaryResponse province,
                                         DictionaryResponse city,
                                         DictionaryResponse county) {
        doReturn(province).when(mockService).getDictionary("province");
        doReturn(city).when(mockService).getDictionary("city");
        doReturn(county).when(mockService).getDictionary("county");
    }

    private static Map<String, Object> item(Object... pairs) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static RegionOption option(List<RegionOption> options, String code) {
        return options.stream().filter(o -> code.equals(o.getCode())).findFirst()
                .orElseThrow(() -> new AssertionError("未找到 code=" + code));
    }

    private static void assertInvalidArgument(ThrowingCallable callable) {
        assertThatThrownBy(callable).isInstanceOf(RsmsException.class)
                .satisfies(ex -> assertThat(((RsmsException) ex).getErrorCode())
                        .isEqualTo(RsmsErrorCode.INVALID_ARGUMENT));
    }

    private static void assertDependencyUnavailable(ThrowingCallable callable) {
        assertThatThrownBy(callable).isInstanceOf(RsmsException.class)
                .satisfies(ex -> {
                    RsmsException rsms = (RsmsException) ex;
                    assertThat(rsms.getErrorCode()).isEqualTo(RsmsErrorCode.DEPENDENCY_UNAVAILABLE);
                    assertThat(rsms.getMessage()).isEqualTo("行政区划字典服务暂不可用");
                });
    }

    private static class FakeRegionCache implements RegionCatalogCache {
        String raw;
        int reads;
        int writes;
        int evicts;
        boolean failRead;
        boolean failWrite;
        Duration lastTtl;

        @Override
        public String readRaw() {
            reads++;
            if (failRead) {
                throw new IllegalStateException("redis read down");
            }
            return raw;
        }

        @Override
        public void writeRaw(String payload, Duration ttl) {
            writes++;
            lastTtl = ttl;
            if (failWrite) {
                throw new IllegalStateException("redis write down");
            }
            raw = payload;
        }

        @Override
        public void evict() {
            evicts++;
            raw = null;
        }
    }

    private static class MutableClock extends Clock {
        private final AtomicLong millis;

        MutableClock(long startMillis) {
            this.millis = new AtomicLong(startMillis);
        }

        void advance(Duration duration) {
            millis.addAndGet(duration.toMillis());
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return Instant.ofEpochMilli(millis.get());
        }

        @Override
        public long millis() {
            return millis.get();
        }
    }
}
