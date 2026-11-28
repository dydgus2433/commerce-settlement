package com.yonghyun.commerce_settle.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 일 정산 조회({@code GET /api/settlements/daily}) 및 수동 재실행({@code POST /api/settlements/daily/{date}/rerun}) API 통합 테스트.
 *
 * <p>4단계 전환에 따라 {@code GET /api/settlements/daily}는 매 요청마다 주문 테이블을 직접 집계하지 않고
 * 일 배치가 {@code daily_settlement_records}에 저장한 결과를 조회한다.
 * 따라서 배치가 아직 실행되지 않은 날짜는 {@code 404 Not Found}를 반환하고,
 * 주문이 0건이라도 배치가 완료된 날짜는 {@code 200 OK}(0원 + {@code aggregatedAt})를 반환한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SettlementApiTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private DailySettlementRecordRepository dailySettlementRecordRepository;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@Autowired
	private Clock clock;

	@Autowired
	private CacheManager cacheManager;

	@BeforeEach
	void setUp() {
		Cache cache = cacheManager.getCache(CacheConfig.DAILY_SETTLEMENT_CACHE);
		if (cache != null) {
			cache.clear();
		}
		dailySettlementRecordRepository.deleteAll();
		orderRepository.deleteAll();
		productRepository.deleteAll();
	}

	@Test
	@DisplayName("배치 실행 후 GET /api/settlements/daily 는 저장된 배송완료일 매출(+)과 환불일 차감(-)을 과세·면세별로 정확히 반환한다")
	void getDailySettlementAfterBatchReturnsSalesAndRefundBreakdown() throws Exception {
		LocalDate today = LocalDate.now(clock);
		LocalDate deliveryDate = today.minusDays(3);
		LocalDate refundDate = today.minusDays(1);

		Product keyboard = productRepository.save(new Product("무선 키보드", 110_000L, TaxType.TAXABLE));
		Product book = productRepository.save(new Product("도메인 주도 설계", 30_000L, TaxType.TAX_FREE));

		// 주문1: deliveryDate 배송완료 (과세 110,000 + 면세 30,000) → refundDate 환불
		Order deliveredThenRefunded = Order.create(List.of(
			OrderItem.from(keyboard, 1),
			OrderItem.from(book, 1)
		), kstClock(deliveryDate.minusDays(2), 10, 0));
		deliveredThenRefunded.ship(kstClock(deliveryDate.minusDays(1), 12, 0));
		deliveredThenRefunded.deliver(kstClock(deliveryDate, 15, 0));
		deliveredThenRefunded.refund(kstClock(refundDate, 11, 0));
		orderRepository.save(deliveredThenRefunded);

		// 주문2: 배송완료 전 취소 → 정산 미반영
		Order canceledBeforeDelivery = Order.create(List.of(
			OrderItem.from(keyboard, 1)
		), kstClock(deliveryDate, 9, 0));
		canceledBeforeDelivery.cancel(kstClock(deliveryDate, 10, 0));
		orderRepository.save(canceledBeforeDelivery);

		// 두 날짜 배치 수동 실행
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", deliveryDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.executionId", notNullValue()))
			.andExpect(jsonPath("$.jobName").value("dailySettlementJob"))
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.targetDate").value(deliveryDate.toString()))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(140_000))
			.andExpect(jsonPath("$.settlement.aggregatedAt", notNullValue()));

		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", refundDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(-140_000));

		// 배송완료일 조회: 저장된 정산 결과 반환 (+140,000원)
		mockMvc.perform(get("/api/settlements/daily").param("date", deliveryDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(deliveryDate.toString()))
			.andExpect(jsonPath("$.timeZone").value("Asia/Seoul"))
			.andExpect(jsonPath("$.aggregatedAt", notNullValue()))
			.andExpect(jsonPath("$.recognizedOrderCount").value(1))
			.andExpect(jsonPath("$.refundedOrderCount").value(0))
			.andExpect(jsonPath("$.totalSalesAmount").value(140_000))
			.andExpect(jsonPath("$.totalRefundAmount").value(0))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(140_000))
			.andExpect(jsonPath("$.totalSupplyAmount").value(130_000))
			.andExpect(jsonPath("$.totalVatAmount").value(10_000))
			.andExpect(jsonPath("$.taxable.taxType").value("TAXABLE"))
			.andExpect(jsonPath("$.taxable.recognizedOrderCount").value(1))
			.andExpect(jsonPath("$.taxable.refundedOrderCount").value(0))
			.andExpect(jsonPath("$.taxable.salesAmount").value(110_000))
			.andExpect(jsonPath("$.taxable.refundAmount").value(0))
			.andExpect(jsonPath("$.taxable.netSalesAmount").value(110_000))
			.andExpect(jsonPath("$.taxable.supplyAmount").value(100_000))
			.andExpect(jsonPath("$.taxable.vatAmount").value(10_000))
			.andExpect(jsonPath("$.taxFree.taxType").value("TAX_FREE"))
			.andExpect(jsonPath("$.taxFree.recognizedOrderCount").value(1))
			.andExpect(jsonPath("$.taxFree.refundedOrderCount").value(0))
			.andExpect(jsonPath("$.taxFree.salesAmount").value(30_000))
			.andExpect(jsonPath("$.taxFree.refundAmount").value(0))
			.andExpect(jsonPath("$.taxFree.netSalesAmount").value(30_000))
			.andExpect(jsonPath("$.taxFree.supplyAmount").value(30_000))
			.andExpect(jsonPath("$.taxFree.vatAmount").value(0));

		// 환불일 조회: 저장된 정산 결과 반환 (순매출 -140,000원, 공급가액 -130,000원, 부가세 -10,000원)
		mockMvc.perform(get("/api/settlements/daily").param("date", refundDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(refundDate.toString()))
			.andExpect(jsonPath("$.aggregatedAt", notNullValue()))
			.andExpect(jsonPath("$.recognizedOrderCount").value(0))
			.andExpect(jsonPath("$.refundedOrderCount").value(1))
			.andExpect(jsonPath("$.totalSalesAmount").value(0))
			.andExpect(jsonPath("$.totalRefundAmount").value(140_000))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(-140_000))
			.andExpect(jsonPath("$.totalSupplyAmount").value(-130_000))
			.andExpect(jsonPath("$.totalVatAmount").value(-10_000))
			.andExpect(jsonPath("$.taxable.netSalesAmount").value(-110_000))
			.andExpect(jsonPath("$.taxable.supplyAmount").value(-100_000))
			.andExpect(jsonPath("$.taxable.vatAmount").value(-10_000))
			.andExpect(jsonPath("$.taxFree.netSalesAmount").value(-30_000))
			.andExpect(jsonPath("$.taxFree.supplyAmount").value(-30_000))
			.andExpect(jsonPath("$.taxFree.vatAmount").value(0));
	}

	@Test
	@DisplayName("미집계 날짜를 GET /api/settlements/daily 로 조회하면 404 Not Found를 반환하고, 주문 없는 날 배치 실행 후에는 200 OK(0원)를 반환한다")
	void unaggregatedDateReturns404AndAggregatedEmptyDateReturnsZeroes() throws Exception {
		LocalDate emptyPastDate = LocalDate.now(clock).minusDays(10);

		// 1) 배치 미실행(미집계) 상태 → 404 Not Found
		mockMvc.perform(get("/api/settlements/daily").param("date", emptyPastDate.toString()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.message", containsString(emptyPastDate.toString())));

		// 2) 주문 0건인 과거 날짜 배치 실행 → 200 OK (0원 행 영속화)
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", emptyPastDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(0));

		// 3) 배치 완료 후 조회 → 200 OK (모든 금액·건수 0원 + aggregatedAt 존재)
		mockMvc.perform(get("/api/settlements/daily").param("date", emptyPastDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value(emptyPastDate.toString()))
			.andExpect(jsonPath("$.timeZone").value("Asia/Seoul"))
			.andExpect(jsonPath("$.aggregatedAt", notNullValue()))
			.andExpect(jsonPath("$.recognizedOrderCount").value(0))
			.andExpect(jsonPath("$.refundedOrderCount").value(0))
			.andExpect(jsonPath("$.totalSalesAmount").value(0))
			.andExpect(jsonPath("$.totalRefundAmount").value(0))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(0))
			.andExpect(jsonPath("$.totalSupplyAmount").value(0))
			.andExpect(jsonPath("$.totalVatAmount").value(0))
			.andExpect(jsonPath("$.taxable.netSalesAmount").value(0))
			.andExpect(jsonPath("$.taxFree.netSalesAmount").value(0));
	}

	@Test
	@DisplayName("과세 10원 주문 6건은 배치 집계 후에도 주문 단위 스냅샷 합(54/6)과 환불 역분개(-9/-1)로 조회된다")
	void getDailySettlementReturnsPerOrderVatSumAndExactRefundReversal() throws Exception {
		LocalDate today = LocalDate.now(clock);
		LocalDate deliveryDate = today.minusDays(2);
		LocalDate refundDate = today.minusDays(1);

		Product tenWonTaxable = productRepository.save(new Product("10원 과세 상품", 10L, TaxType.TAXABLE));

		for (int i = 0; i < 6; i++) {
			Order order = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock(deliveryDate.minusDays(1), 10, 0));
			order.ship(kstClock(deliveryDate.minusDays(1), 15, 0));
			order.deliver(kstClock(deliveryDate, 12, 0));
			if (i == 0) {
				order.refund(kstClock(refundDate, 10, 0));
			}
			orderRepository.save(order);
		}

		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", deliveryDate))
			.andExpect(status().isOk());
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", refundDate))
			.andExpect(status().isOk());

		// 배송완료일: 주문 단위 합 54원 / 6원 (일 합계 60/11 → 55원 / 5원이 아님)
		mockMvc.perform(get("/api/settlements/daily").param("date", deliveryDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recognizedOrderCount").value(6))
			.andExpect(jsonPath("$.refundedOrderCount").value(0))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(60))
			.andExpect(jsonPath("$.totalSupplyAmount").value(54))
			.andExpect(jsonPath("$.totalVatAmount").value(6))
			.andExpect(jsonPath("$.taxable.netSalesAmount").value(60))
			.andExpect(jsonPath("$.taxable.supplyAmount").value(54))
			.andExpect(jsonPath("$.taxable.vatAmount").value(6));

		// 환불일: 1건 환불 시 주문 스냅샷과 동일한 -9원 / -1원 역분개
		mockMvc.perform(get("/api/settlements/daily").param("date", refundDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recognizedOrderCount").value(0))
			.andExpect(jsonPath("$.refundedOrderCount").value(1))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(-10))
			.andExpect(jsonPath("$.totalSupplyAmount").value(-9))
			.andExpect(jsonPath("$.totalVatAmount").value(-1))
			.andExpect(jsonPath("$.taxable.netSalesAmount").value(-10))
			.andExpect(jsonPath("$.taxable.supplyAmount").value(-9))
			.andExpect(jsonPath("$.taxable.vatAmount").value(-1));
	}

	@Test
	@DisplayName("1차 집계 이후 뒤늦은 환불이 반영되면 POST /api/settlements/daily/{date}/rerun 으로 재집계해 조회 결과를 갱신한다")
	void rerunUpdatesPersistedSettlementAfterLateRefund() throws Exception {
		LocalDate targetDate = LocalDate.now(clock).minusDays(2);
		Product monitor = productRepository.save(new Product("4K 모니터", 220_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(monitor, 1)), kstClock(targetDate.minusDays(1), 10, 0));
		order.ship(kstClock(targetDate.minusDays(1), 14, 0));
		order.deliver(kstClock(targetDate, 11, 0));
		Order saved = orderRepository.save(order);

		// 1차 배치 실행
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalSalesAmount").value(220_000))
			.andExpect(jsonPath("$.settlement.totalRefundAmount").value(0))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(220_000));

		// 뒤늦은 당일 환불 반영
		Order reloaded = orderRepository.findById(saved.getId()).orElseThrow();
		reloaded.refund(kstClock(targetDate, 22, 0));
		orderRepository.saveAndFlush(reloaded);

		// 수동 재실행 → 환불 반영 확인
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", targetDate))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.settlement.totalSalesAmount").value(220_000))
			.andExpect(jsonPath("$.settlement.totalRefundAmount").value(220_000))
			.andExpect(jsonPath("$.settlement.totalNetSalesAmount").value(0))
			.andExpect(jsonPath("$.settlement.totalSupplyAmount").value(0))
			.andExpect(jsonPath("$.settlement.totalVatAmount").value(0));

		// GET 조회도 갱신된 결과 반환
		mockMvc.perform(get("/api/settlements/daily").param("date", targetDate.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recognizedOrderCount").value(1))
			.andExpect(jsonPath("$.refundedOrderCount").value(1))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(0))
			.andExpect(jsonPath("$.totalSupplyAmount").value(0))
			.andExpect(jsonPath("$.totalVatAmount").value(0));
	}

	@Test
	@DisplayName("POST /api/settlements/daily/{date}/rerun 는 오늘 날짜 요청을 400 Bad Request로 거절한다")
	void rerunTodayIsRejectedWith400() throws Exception {
		LocalDate today = LocalDate.now(clock);

		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", today))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString(today.toString())));
	}

	@Test
	@DisplayName("POST /api/settlements/daily/{date}/rerun 는 미래 날짜 요청을 400 Bad Request로 거절한다")
	void rerunFutureDateIsRejectedWith400() throws Exception {
		LocalDate tomorrow = LocalDate.now(clock).plusDays(1);

		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", tomorrow))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString(tomorrow.toString())));
	}

	@ParameterizedTest(name = "잘못된 rerun date={0}")
	@ValueSource(strings = {"not-a-date", "20261128", "2026-13-01", "2026-02-30"})
	@DisplayName("POST /api/settlements/daily/{date}/rerun 는 잘못된 날짜 형식을 400 Bad Request로 거절한다")
	void rerunInvalidDateFormatReturns400(String invalidDate) throws Exception {
		mockMvc.perform(post("/api/settlements/daily/{date}/rerun", invalidDate))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString("date")));
	}

	@Test
	@DisplayName("GET /api/settlements/daily 에서 date 파라미터가 누락되면 400 Bad Request와 ErrorResponse를 반환한다")
	void missingDateParamReturns400() throws Exception {
		mockMvc.perform(get("/api/settlements/daily"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString("date")));
	}

	@ParameterizedTest(name = "잘못된 date={0}")
	@ValueSource(strings = {"", "not-a-date", "20261128", "2026-13-01", "2026-02-30"})
	@DisplayName("GET /api/settlements/daily 에서 date 파라미터 형식이 잘못되면 400 Bad Request와 ErrorResponse를 반환한다")
	void invalidDateParamReturns400(String invalidDate) throws Exception {
		mockMvc.perform(get("/api/settlements/daily").param("date", invalidDate))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString("date")));
	}

	private static Clock kstClock(LocalDate date, int hour, int minute) {
		Instant instant = LocalDateTime.of(date.getYear(), date.getMonth(), date.getDayOfMonth(), hour, minute)
			.atZone(KST)
			.toInstant();
		return Clock.fixed(instant, KST);
	}
}
