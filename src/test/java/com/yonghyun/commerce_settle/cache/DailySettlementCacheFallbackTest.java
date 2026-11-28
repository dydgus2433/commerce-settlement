package com.yonghyun.commerce_settle.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.config.CacheConfig;
import com.yonghyun.commerce_settle.config.GracefulCacheErrorHandler;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Redis 연결 실패·타임아웃 등 캐시 계층 장애 발생 시 {@link GracefulCacheErrorHandler}가
 * 예외를 흡수하고 DB로 안전하게 폴백하는지 검증하는 테스트.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DailySettlementCacheFallbackTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private Clock clock;

	@Autowired
	private DailySettlementBatchService dailySettlementBatchService;

	@Autowired
	private DailySettlementRecordRepository dailySettlementRecordRepository;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@MockitoBean
	private CacheManager cacheManager;

	private Cache failingCache;

	@BeforeEach
	void setUp() {
		dailySettlementRecordRepository.deleteAll();
		orderRepository.deleteAll();
		productRepository.deleteAll();

		failingCache = mock(Cache.class);
		when(failingCache.getName()).thenReturn(CacheConfig.DAILY_SETTLEMENT_CACHE);
		when(failingCache.get(any())).thenThrow(new RedisConnectionFailureException("Redis connection refused (get)"));
		doThrow(new RedisConnectionFailureException("Redis connection refused (put)"))
			.when(failingCache).put(any(), any());
		doThrow(new RedisConnectionFailureException("Redis connection refused (evict)"))
			.when(failingCache).evict(any());
		doThrow(new RedisConnectionFailureException("Redis connection refused (clear)"))
			.when(failingCache).clear();

		when(cacheManager.getCache(CacheConfig.DAILY_SETTLEMENT_CACHE)).thenReturn(failingCache);
	}

	@Test
	@DisplayName("Redis 장애 폴백(조회): Cache.get / Cache.put 에서 RedisConnectionFailureException이 발생해도 DB 조회로 200 OK와 정산 데이터를 반환한다")
	void getDailySettlementFallsBackToDbWhenCacheGetAndPutFail() throws Exception {
		LocalDate targetDate = LocalDate.now(clock).minusDays(1);
		Product keyboard = productRepository.save(new Product("기계식 키보드", 110_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(keyboard, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 14, 0));
		order.deliver(kstClock(targetDate, 12, 0));
		orderRepository.save(order);

		assertThat(dailySettlementBatchService.runForDate(targetDate).getStatus()).isEqualTo(BatchStatus.COMPLETED);

		// Cache.get, Cache.put 모두 RedisConnectionFailureException 발생 → 예외 미전파 + DB 조회 200 OK
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(targetDate.toString()))
			.andExpect(jsonPath("$.totalSalesAmount").value(110_000))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(110_000))
			.andExpect(jsonPath("$.totalSupplyAmount").value(100_000))
			.andExpect(jsonPath("$.totalVatAmount").value(10_000));

		verify(failingCache, atLeastOnce()).get(targetDate.toString());
		verify(failingCache, atLeastOnce()).put(any(), any());
	}

	@Test
	@DisplayName("Redis 장애 폴백(재실행): Cache.evict / get / put 이 모두 실패해도 POST /api/settlements/daily/{date}/rerun 은 200 OK로 완료된다")
	void rerunSucceedsEvenWhenCacheEvictGetPutAllFail() throws Exception {
		LocalDate targetDate = LocalDate.now(clock).minusDays(2);
		Product monitor = productRepository.save(new Product("모니터", 220_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(monitor, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 15, 0));
		order.deliver(kstClock(targetDate, 11, 0));
		Order saved = orderRepository.save(order);

		// 1차 rerun (evict + get + put 모두 Redis 예외 발생해도 정상 완료)
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(220_000));

		// 환불 반영 후 2차 rerun도 캐시 장애와 무관하게 200 OK + 최신 결과 반환
		Order reloaded = orderRepository.findById(saved.getId()).orElseThrow();
		reloaded.refund(kstClock(targetDate, 20, 0));
		orderRepository.saveAndFlush(reloaded);

		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalRefundAmount").value(220_000))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(0));

		verify(failingCache, atLeastOnce()).evict(targetDate.toString());
		verify(failingCache, atLeastOnce()).get(targetDate.toString());
		verify(failingCache, atLeastOnce()).put(any(), any());
	}

	@Test
	@DisplayName("GracefulCacheErrorHandler는 get/put/evict/clear 어떤 캐시 오류에서도 예외를 전파하지 않는다")
	void errorHandlerSwallowsAllCacheErrorsWithoutRethrowing() {
		GracefulCacheErrorHandler handler = new GracefulCacheErrorHandler();
		RuntimeException failure = new RedisConnectionFailureException("Redis timeout");

		assertThatCode(() -> handler.handleCacheGetError(failure, failingCache, "2026-11-28")).doesNotThrowAnyException();
		assertThatCode(() -> handler.handleCachePutError(failure, failingCache, "2026-11-28", "payload"))
			.doesNotThrowAnyException();
		assertThatCode(() -> handler.handleCacheEvictError(failure, failingCache, "2026-11-28"))
			.doesNotThrowAnyException();
		assertThatCode(() -> handler.handleCacheClearError(failure, failingCache)).doesNotThrowAnyException();
		assertThatCode(() -> handler.handleCacheGetError(failure, null, "2026-11-28")).doesNotThrowAnyException();
	}

	private static Clock kstClock(LocalDate date, int hour, int minute) {
		Instant instant = LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), hour, minute)
			.atZone(KST)
			.toInstant();
		return Clock.fixed(instant, KST);
	}
}
