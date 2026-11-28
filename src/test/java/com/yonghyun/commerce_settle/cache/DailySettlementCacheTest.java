package com.yonghyun.commerce_settle.cache;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.config.CacheConfig;
import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.DailySettlementRecord;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.DailySettlementRecordRepository;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.TaxTypeSettlement;
import com.yonghyun.commerce_settle.service.DailySettlementBatchService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 일 정산 조회 캐시 히트·무효화·제외 조건(미집계 404, 오늘/미래 날짜)·롤백 보호 통합 테스트.
 *
 * <p>기본 프로필({@code spring.cache.type=simple})에서 외부 Redis 없이 실행되며,
 * 고정 {@link Clock}(2026-11-29 10:00 KST)을 사용해 과거/오늘/미래 경계를 결정적으로 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class DailySettlementCacheTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;
	private static final LocalDate FIXED_TODAY = LocalDate.of(2026, 11, 29);

	@TestConfiguration
	static class FixedClockConfig {

		@Bean
		@Primary
		Clock fixedClock() {
			Instant fixedInstant = LocalDateTime.of(2026, 11, 29, 10, 0).atZone(KST).toInstant();
			return Clock.fixed(fixedInstant, KST);
		}
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private CacheManager cacheManager;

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
		reset(dailySettlementRecordRepository);
		clearSettlementCache();
		dailySettlementRecordRepository.deleteAll();
		orderRepository.deleteAll();
		productRepository.deleteAll();
		clearInvocations(dailySettlementRecordRepository);
	}

	@AfterEach
	void tearDown() {
		reset(dailySettlementRecordRepository);
		clearSettlementCache();
	}

	@Test
	@DisplayName("기본 프로필은 외부 Redis 없이 ConcurrentMapCacheManager로 기동한다")
	void defaultProfileUsesSimpleCacheManagerWithoutRedis() {
		assertThat(cacheManager).isInstanceOf(ConcurrentMapCacheManager.class);
		assertThat(cacheManager).isNotInstanceOf(RedisCacheManager.class);
	}

	@Test
	@DisplayName("캐시 히트: 마감된 과거 날짜를 두 번 조회하면 두 번째 호출에서는 DB(Repository) 조회가 발생하지 않는다")
	void pastDateSecondQueryHitsCacheWithoutDbAccess() throws Exception {
		LocalDate pastDate = FIXED_TODAY.minusDays(1); // 2026-11-28
		Product keyboard = productRepository.save(new Product("무선 키보드", 110_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(keyboard, 1)), kstClock(pastDate.minusDays(1), 10, 0));
		order.ship(kstClock(pastDate.minusDays(1), 15, 0));
		order.deliver(kstClock(pastDate, 14, 0));
		orderRepository.save(order);

		JobExecution execution = dailySettlementBatchService.runForDate(pastDate);
		assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
		clearInvocations(dailySettlementRecordRepository);

		// 1차 조회: 캐시 미스 → DB 조회 1회 + 캐시 적재
		mockMvc.perform(get("/api/settlements/daily").param("date", pastDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(pastDate.toString()))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(110_000))
			.andExpect(jsonPath("$.totalSupplyAmount").value(100_000))
			.andExpect(jsonPath("$.totalVatAmount").value(10_000));

		// 2차 조회: 캐시 히트 → DB 조회 추가 없음
		mockMvc.perform(get("/api/settlements/daily").param("date", pastDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(pastDate.toString()))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(110_000))
			.andExpect(jsonPath("$.totalSupplyAmount").value(100_000))
			.andExpect(jsonPath("$.totalVatAmount").value(10_000));

		verify(dailySettlementRecordRepository, times(1)).findBySettlementDateOrderByTaxTypeAsc(pastDate);
	}

	@Test
	@DisplayName("캐시 무효화(rerun): 배치 실행 → 조회(캐시 적재) → 환불 반영 → rerun 재실행 후 다시 조회하면 무효화되어 새 값을 반환한다")
	void rerunEvictsCacheAndReturnsUpdatedSettlement() throws Exception {
		LocalDate targetDate = FIXED_TODAY.minusDays(1); // 2026-11-28
		Product monitor = productRepository.save(new Product("4K 모니터", 220_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(monitor, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 14, 0));
		order.deliver(kstClock(targetDate, 11, 0));
		Order saved = orderRepository.save(order);

		// 1차 배치 실행 후 조회하여 캐시 적재 (220,000원)
		assertThat(dailySettlementBatchService.runForDate(targetDate).getStatus()).isEqualTo(BatchStatus.COMPLETED);
		clearInvocations(dailySettlementRecordRepository);

		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalSalesAmount").value(220_000))
			.andExpect(jsonPath("$.totalRefundAmount").value(0))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(220_000));

		// 캐시 적재 확인 (2회차는 DB 미조회)
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(220_000));
		verify(dailySettlementRecordRepository, times(1)).findBySettlementDateOrderByTaxTypeAsc(targetDate);

		// 뒤늦은 당일 환불 반영
		Order reloaded = orderRepository.findById(saved.getId()).orElseThrow();
		reloaded.refund(kstClock(targetDate, 22, 0));
		orderRepository.saveAndFlush(reloaded);

		// 수동 재실행(rerun) → 커밋 후 캐시 무효화 + 최신 값 반환
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalSalesAmount").value(220_000))
			.andExpect(jsonPath("$.settlement.totalRefundAmount").value(220_000))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(0));

		// 다시 조회 → 구 값(220,000)이 아니라 무효화 후 갱신된 새 값(0원) 반환
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recognizedOrderCount").value(1))
			.andExpect(jsonPath("$.refundedOrderCount").value(1))
			.andExpect(jsonPath("$.totalSalesAmount").value(220_000))
			.andExpect(jsonPath("$.totalRefundAmount").value(220_000))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(0))
			.andExpect(jsonPath("$.totalSupplyAmount").value(0))
			.andExpect(jsonPath("$.totalVatAmount").value(0));
	}

	@Test
	@DisplayName("캐시 무효화(배치 직접 실행): 스케줄러/배치 Job 재실행만으로도 트랜잭션 커밋 후 해당 날짜 캐시가 삭제되어 새 값을 조회한다")
	void batchJobExecutionEvictsCacheAfterCommit() throws Exception {
		LocalDate targetDate = FIXED_TODAY.minusDays(2); // 2026-11-27
		Product mouse = productRepository.save(new Product("무선 마우스", 55_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(mouse, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 12, 0));
		order.deliver(kstClock(targetDate, 13, 0));
		Order saved = orderRepository.save(order);

		assertThat(dailySettlementBatchService.runForDate(targetDate).getStatus()).isEqualTo(BatchStatus.COMPLETED);
		clearInvocations(dailySettlementRecordRepository);

		// 조회 → 캐시 적재 (55,000원)
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(55_000));

		// 환불 반영 후 배치 Job 직접 재실행
		Order reloaded = orderRepository.findById(saved.getId()).orElseThrow();
		reloaded.refund(kstClock(targetDate, 21, 0));
		orderRepository.saveAndFlush(reloaded);

		assertThat(dailySettlementBatchService.runForDate(targetDate).getStatus()).isEqualTo(BatchStatus.COMPLETED);

		// 캐시가 무효화되었으므로 DB에서 최신 0원을 조회
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(0))
			.andExpect(jsonPath("$.totalRefundAmount").value(55_000));

		verify(dailySettlementRecordRepository, times(2)).findBySettlementDateOrderByTaxTypeAsc(targetDate);
	}

	@Test
	@DisplayName("트랜잭션 롤백 시 AFTER_COMMIT 무효화가 실행되지 않아 기존 정상 캐시가 유지된다")
	void rollbackDoesNotEvictExistingCache() throws Exception {
		LocalDate targetDate = FIXED_TODAY.minusDays(1);
		Product speaker = productRepository.save(new Product("스피커", 33_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(speaker, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 12, 0));
		order.deliver(kstClock(targetDate, 14, 0));
		orderRepository.save(order);

		assertThat(dailySettlementBatchService.runForDate(targetDate).getStatus()).isEqualTo(BatchStatus.COMPLETED);
		clearInvocations(dailySettlementRecordRepository);

		// 1차 조회로 캐시 적재
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(33_000));

		// 재실행 도중 TAX_FREE 저장 실패 → Step 트랜잭션 전체 롤백
		doThrow(new RuntimeException("면세 행 저장 중 강제 장애"))
			.when(dailySettlementRecordRepository)
			.saveAndFlush(argThat(record -> record != null && record.getTaxType() == TaxType.TAX_FREE));

		JobExecution failed = dailySettlementBatchService.runForDate(targetDate);
		assertThat(failed.getStatus()).isEqualTo(BatchStatus.FAILED);

		// 롤백되었으므로 캐시는 무효화되지 않고 그대로 히트(DB 추가 조회 없음)
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(33_000));

		verify(dailySettlementRecordRepository, times(1)).findBySettlementDateOrderByTaxTypeAsc(targetDate);
	}

	@Test
	@DisplayName("캐시 제외(미집계 404): 미집계 날짜 조회(404)는 캐시되지 않아 이후 배치 실행 후 조회 시 200 OK를 반환한다")
	void unaggregated404IsNotCachedAndSubsequentQueryAfterBatchReturns200() throws Exception {
		LocalDate unaggregatedDate = FIXED_TODAY.minusDays(5); // 2026-11-24

		// 1) 미집계 상태 조회 → 404 Not Found (예외 발생이므로 캐시 적재되지 않음)
		mockMvc.perform(get("/api/settlements/daily").param("date", unaggregatedDate.toString()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		Cache cache = cacheManager.getCache(CacheConfig.DAILY_SETTLEMENT_CACHE);
		assertThat(cache == null ? null : cache.get(unaggregatedDate.toString())).isNull();

		// 2) 배치 실행 (주문 0건 → 0원 집계 영속화)
		assertThat(dailySettlementBatchService.runForDate(unaggregatedDate).getStatus())
			.isEqualTo(BatchStatus.COMPLETED);

		// 3) 다시 조회 → 404가 캐시되지 않았으므로 200 OK 정상 반환
		mockMvc.perform(get("/api/settlements/daily").param("date", unaggregatedDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(unaggregatedDate.toString()))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(0));
	}

	@Test
	@DisplayName("캐시 제외(오늘 및 미래 날짜): 고정 Clock 기준 오늘·미래 날짜는 2회 조회해도 캐시되지 않고 매번 DB를 조회한다")
	void todayAndFutureDatesAreNeverCached() throws Exception {
		LocalDate today = FIXED_TODAY; // 2026-11-29
		LocalDate tomorrow = FIXED_TODAY.plusDays(1); // 2026-11-30

		persistDirectRecords(today, 11_000L, 10_000L, 1_000L);
		persistDirectRecords(tomorrow, 22_000L, 20_000L, 2_000L);
		clearInvocations(dailySettlementRecordRepository);

		// 오늘 날짜 2회 조회 → 매번 DB 조회
		mockMvc.perform(get("/api/settlements/daily").param("date", today.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(11_000));
		mockMvc.perform(get("/api/settlements/daily").param("date", today.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(11_000));

		verify(dailySettlementRecordRepository, times(2)).findBySettlementDateOrderByTaxTypeAsc(today);

		// 미래 날짜 2회 조회 → 매번 DB 조회
		mockMvc.perform(get("/api/settlements/daily").param("date", tomorrow.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(22_000));
		mockMvc.perform(get("/api/settlements/daily").param("date", tomorrow.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalNetSalesAmount").value(22_000));

		verify(dailySettlementRecordRepository, times(2)).findBySettlementDateOrderByTaxTypeAsc(tomorrow);
	}

	private void persistDirectRecords(LocalDate date, long salesAmount, long supplyAmount, long vatAmount) {
		TaxTypeSettlement taxable = new TaxTypeSettlement(
			TaxType.TAXABLE, 1, 0, salesAmount, 0, salesAmount, supplyAmount, vatAmount
		);
		TaxTypeSettlement taxFree = new TaxTypeSettlement(TaxType.TAX_FREE, 0, 0, 0, 0, 0, 0, 0);
		DailySettlement settlement = DailySettlement.of(date, KST, 1, 0, taxable, taxFree);
		LocalDateTime aggregatedAt = LocalDateTime.of(2026, 11, 29, 9, 0);

		dailySettlementRecordRepository.saveAndFlush(DailySettlementRecord.from(settlement, taxable, aggregatedAt));
		dailySettlementRecordRepository.saveAndFlush(DailySettlementRecord.from(settlement, taxFree, aggregatedAt));
	}

	private void clearSettlementCache() {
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
