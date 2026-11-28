package com.yonghyun.commerce_settle.controller;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import java.time.Clock;
import java.time.Instant;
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
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SettlementApiTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@BeforeEach
	void setUp() {
		orderRepository.deleteAll();
		productRepository.deleteAll();
	}

	@Test
	@DisplayName("GET /api/settlements/daily 는 배송완료일 매출(+)과 환불일 차감(-)을 과세·면세별로 정확히 반환한다")
	void getDailySettlementReturnsSalesAndRefundBreakdown() throws Exception {
		Product keyboard = productRepository.save(new Product("무선 키보드", 110_000L, TaxType.TAXABLE));
		Product book = productRepository.save(new Product("도메인 주도 설계", 30_000L, TaxType.TAX_FREE));

		// 주문1: 11/28 배송완료 (과세 110,000 + 면세 30,000) → 11/30 환불
		Order deliveredThenRefunded = Order.create(List.of(
			OrderItem.from(keyboard, 1),
			OrderItem.from(book, 1)
		), kstClock("2026-11-26T10:00:00"));
		deliveredThenRefunded.ship(kstClock("2026-11-27T12:00:00"));
		deliveredThenRefunded.deliver(kstClock("2026-11-28T15:00:00"));
		deliveredThenRefunded.refund(kstClock("2026-11-30T11:00:00"));
		orderRepository.save(deliveredThenRefunded);

		// 주문2: 11/28 배송완료 전 취소 → 정산 미반영
		Order canceledBeforeDelivery = Order.create(List.of(
			OrderItem.from(keyboard, 1)
		), kstClock("2026-11-28T09:00:00"));
		canceledBeforeDelivery.cancel(kstClock("2026-11-28T10:00:00"));
		orderRepository.save(canceledBeforeDelivery);

		// 11/28 조회: 매출 인식 (+140,000원)
		mockMvc.perform(get("/api/settlements/daily").param("date", "2026-11-28"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value("2026-11-28"))
			.andExpect(jsonPath("$.timeZone").value("Asia/Seoul"))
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

		// 11/30 조회: 환불 차감 (순매출 -140,000원, 공급가액 -130,000원, 부가세 -10,000원)
		mockMvc.perform(get("/api/settlements/daily").param("date", "2026-11-30"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value("2026-11-30"))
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
	@DisplayName("정산 대상 주문이 없는 날짜를 조회하면 200 OK와 함께 모든 금액·건수가 0으로 반환된다")
	void getDailySettlementWithNoOrdersReturnsZeroes() throws Exception {
		mockMvc.perform(get("/api/settlements/daily").param("date", "2026-12-01"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.settlementDate").value("2026-12-01"))
			.andExpect(jsonPath("$.timeZone").value("Asia/Seoul"))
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
	@DisplayName("GET /api/settlements/daily 는 과세 10원 주문 6건을 일 합계 1/11(55/5)이 아닌 주문 단위 스냅샷 합(54/6)과 환불 역분개(-9/-1)로 반환한다")
	void getDailySettlementReturnsPerOrderVatSumAndExactRefundReversal() throws Exception {
		Product tenWonTaxable = productRepository.save(new Product("10원 과세 상품", 10L, TaxType.TAXABLE));

		for (int i = 0; i < 6; i++) {
			Order order = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock("2026-11-27T10:00:00"));
			order.ship(kstClock("2026-11-27T15:00:00"));
			order.deliver(kstClock("2026-11-28T12:00:00"));
			if (i == 0) {
				order.refund(kstClock("2026-11-29T10:00:00"));
			}
			orderRepository.save(order);
		}

		// 11/28: 주문 단위 합 54원 / 6원 (일 합계 60/11 → 55원 / 5원이 아님)
		mockMvc.perform(get("/api/settlements/daily").param("date", "2026-11-28"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recognizedOrderCount").value(6))
			.andExpect(jsonPath("$.refundedOrderCount").value(0))
			.andExpect(jsonPath("$.totalNetSalesAmount").value(60))
			.andExpect(jsonPath("$.totalSupplyAmount").value(54))
			.andExpect(jsonPath("$.totalVatAmount").value(6))
			.andExpect(jsonPath("$.taxable.netSalesAmount").value(60))
			.andExpect(jsonPath("$.taxable.supplyAmount").value(54))
			.andExpect(jsonPath("$.taxable.vatAmount").value(6));

		// 11/29: 1건 환불 시 주문 스냅샷과 동일한 -9원 / -1원 역분개
		mockMvc.perform(get("/api/settlements/daily").param("date", "2026-11-29"))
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
	@DisplayName("date 파라미터가 누락되면 400 Bad Request와 ErrorResponse를 반환한다")
	void missingDateParamReturns400() throws Exception {
		mockMvc.perform(get("/api/settlements/daily"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString("date")));
	}

	@ParameterizedTest(name = "잘못된 date={0}")
	@ValueSource(strings = {"", "not-a-date", "20261128", "2026-13-01", "2026-02-30"})
	@DisplayName("date 파라미터 형식이 잘못되면 400 Bad Request와 ErrorResponse를 반환한다")
	void invalidDateParamReturns400(String invalidDate) throws Exception {
		mockMvc.perform(get("/api/settlements/daily").param("date", invalidDate))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
			.andExpect(jsonPath("$.message", containsString("date")));
	}

	private static Clock kstClock(String localDateTimeIso) {
		Instant instant = LocalDateTime.parse(localDateTimeIso).atZone(KST).toInstant();
		return Clock.fixed(instant, KST);
	}
}
