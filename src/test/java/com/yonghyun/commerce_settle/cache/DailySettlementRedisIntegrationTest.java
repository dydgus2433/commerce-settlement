package com.yonghyun.commerce_settle.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.config.CacheConfig;
import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.DailySettlementRecordRepository;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.service.DailySettlementBatchService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 실제 Redis 서버({@code redis} 프로필)와 연동해 키 규칙({@code settlement:daily:{date}}),
 * JSON 직렬화 저장, TTL, 캐시 히트 및 {@code rerun} 무효화를 검증하는 통합 테스트.
 *
 * <p>Docker/외부 Redis가 없는 로컬 환경에서는 {@code REDIS_INTEGRATION_TEST=true}가 설정되지 않아
 * 자동 건너뛰기되며, GitHub Actions CI(Redis 서비스 컨테이너) 또는 로컬 Docker Redis 실행 시 검증된다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("redis")
@EnabledIfEnvironmentVariable(named = "REDIS_INTEGRATION_TEST", matches = "true")
class DailySettlementRedisIntegrationTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CacheManager cacheManager;

	@Autowired
	private StringRedisTemplate stringRedisTemplate;

	@Autowired
	private Clock clock;

	@Autowired
	private DailySettlementBatchService dailySettlementBatchService;

	@MockitoSpyBean
	private DailySettlementRecordRepository dailySettlementRecordRepository;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@BeforeEach
	void setUp() {
		clearRedisCache();
		dailySettlementRecordRepository.deleteAll();
		orderRepository.deleteAll();
		productRepository.deleteAll();
		clearInvocations(dailySettlementRecordRepository);
	}

	@AfterEach
	void tearDown() {
		clearRedisCache();
	}

	@Test
	@DisplayName("실제 Redis 연동: 과거 날짜 조회 시 settlement:daily:{date} 키에 JSON과 TTL이 저장되고, 재조회 히트 및 rerun 무효화가 동작한다")
	void realRedisStoresJsonWithKeyPrefixTtlHitsCacheAndEvictsOnRerun() throws Exception {
		assertThat(cacheManager).isInstanceOf(RedisCacheManager.class);

		LocalDate targetDate = LocalDate.now(clock).minusDays(1);
		String redisKey = CacheConfig.DAILY_SETTLEMENT_CACHE + ":" + targetDate;

		Product keyboard = productRepository.save(new Product("무선 키보드", 110_000L, TaxType.TAXABLE));
		Order order = Order.create(List.of(OrderItem.from(keyboard, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 15, 0));
		order.deliver(kstClock(targetDate, 14, 0));
		Order saved = orderRepository.save(order);

		assertThat(dailySettlementBatchService.runForDate(targetDate).getStatus()).isEqualTo(BatchStatus.COMPLETED);
		clearInvocations(dailySettlementRecordRepository);

		// 1차 조회 → DB 조회 + 실제 Redis에 JSON 저장
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(110_000));

		assertThat(stringRedisTemplate.hasKey(redisKey)).isTrue();
		String storedJson = stringRedisTemplate.opsForValue().get(redisKey);
		assertThat(storedJson)
			.isNotNull()
			.startsWith("{")
			.contains("\"settlementDate\":\"" + targetDate + "\"")
			.contains("\"totalNetSalesAmount\":110000")
			.contains("\"taxType\":\"TAXABLE\"");

		Long ttlSeconds = stringRedisTemplate.getExpire(redisKey, TimeUnit.SECONDS);
		assertThat(ttlSeconds).isNotNull().isPositive().isLessThanOrEqualTo(24L * 3600L);

		// 2차 조회 → Redis 캐시 히트 (DB 재조회 없음)
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(110_000));
		verify(dailySettlementRecordRepository, times(1)).findBySettlementDateOrderByTaxTypeAsc(targetDate);

		// 환불 반영 후 rerun → AFTER_COMMIT 캐시 무효화 + 최신 0원으로 Redis 갱신
		Order reloaded = orderRepository.findById(saved.getId()).orElseThrow();
		reloaded.refund(kstClock(targetDate, 22, 0));
		orderRepository.saveAndFlush(reloaded);

		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(0));

		// 재조회 시 무효화 후 최신 0원 반환
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(0))
			.andExpect(jsonPath("$.totalRefundAmount").value(110_000));

		String updatedJson = stringRedisTemplate.opsForValue().get(redisKey);
		assertThat(updatedJson).contains("\"totalNetSalesAmount\":0").contains("\"totalRefundAmount\":110000");
	}

	@Test
	@DisplayName("실제 Redis 연동: 미집계 날짜(404)는 Redis에 키가 생성되지 않는다")
	void realRedisDoesNotCacheUnaggregated404() throws Exception {
		LocalDate missingDate = LocalDate.now(clock).minusDays(7);
		String redisKey = CacheConfig.DAILY_SETTLEMENT_CACHE + ":" + missingDate;

		mockMvc.perform(get("/api/settlements/daily").param("date", missingDate.toString()))
			.andExpect(status().isNotFound());

		assertThat(stringRedisTemplate.hasKey(redisKey)).isFalse();
	}

	private void clearRedisCache() {
		Cache cache = cacheManager.getCache(CacheConfig.DAILY_SETTLEMENT_CACHE);
		if (cache != null) {
			cache.clear();
		}
	}

	private static Clock kstClock(LocalDate date, int hour, int minute) {
		Instant instant = LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), hour, minute)
			.atZone(KST)
			.toInstant();
		return Clock.fixed(instant, KST);
	}
}
