package com.yonghyun.commerce_settle.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import com.yonghyun.commerce_settle.domain.settlement.DailySettlementCalculator;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class DailySettlementServiceTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;

	@Autowired
	private DailySettlementService dailySettlementService;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@Autowired
	private DailySettlementCalculator dailySettlementCalculator;

	@BeforeEach
	void setUp() {
		orderRepository.deleteAll();
		productRepository.deleteAll();
	}

	@Test
	@DisplayName("DB 조회 기반 일 정산은 KST 자정 경계(23:59:59.999 vs 00:00:00.000)를 정확히 구분해 집계한다")
	void aggregateRespectsKstMidnightBoundaryInDatabase() {
		Product product = productRepository.save(new Product("블루투스 스피커", 22_000L, TaxType.TAXABLE));

		// 11/28 23:59:59.999 KST 배송완료
		Order orderBeforeMidnight = Order.create(List.of(OrderItem.from(product, 1)), kstClock("2026-11-27T10:00:00"));
		orderBeforeMidnight.ship(kstClock("2026-11-28T09:00:00"));
		orderBeforeMidnight.deliver(Clock.fixed(Instant.parse("2026-11-28T14:59:59.999Z"), KST));
		orderRepository.save(orderBeforeMidnight);

		// 11/29 00:00:00.000 KST 배송완료
		Order orderAtMidnight = Order.create(List.of(OrderItem.from(product, 2)), kstClock("2026-11-27T10:00:00"));
		orderAtMidnight.ship(kstClock("2026-11-28T09:00:00"));
		orderAtMidnight.deliver(Clock.fixed(Instant.parse("2026-11-28T15:00:00.000Z"), KST));
		orderRepository.save(orderAtMidnight);

		DailySettlement nov28 = dailySettlementService.aggregate(LocalDate.of(2026, 11, 28));
		DailySettlement nov29 = dailySettlementService.aggregate(LocalDate.of(2026, 11, 29));

		assertThat(nov28.recognizedOrderCount()).isEqualTo(1);
		assertThat(nov28.totalSalesAmount()).isEqualTo(22_000L);
		assertThat(nov28.totalSupplyAmount()).isEqualTo(20_000L);
		assertThat(nov28.totalVatAmount()).isEqualTo(2_000L);

		assertThat(nov29.recognizedOrderCount()).isEqualTo(1);
		assertThat(nov29.totalSalesAmount()).isEqualTo(44_000L);
		assertThat(nov29.totalSupplyAmount()).isEqualTo(40_000L);
		assertThat(nov29.totalVatAmount()).isEqualTo(4_000L);
	}

	@Test
	@DisplayName("같은 날 배송완료 후 환불된 주문은 DB 두 조회 결과를 병합할 때 중복 집계되지 않고 순매출 0원이 된다")
	void sameDayDeliveredAndRefundedOrderIsNotDoubleCounted() {
		Product product = productRepository.save(new Product("헤드폰", 110_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(OrderItem.from(product, 1)), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T18:00:00"));
		order.deliver(kstClock("2026-11-28T10:00:00"));
		order.refund(kstClock("2026-11-28T16:00:00"));
		orderRepository.save(order);

		DailySettlement result = dailySettlementService.aggregate(LocalDate.of(2026, 11, 28));

		assertThat(result.recognizedOrderCount()).isEqualTo(1);
		assertThat(result.refundedOrderCount()).isEqualTo(1);
		assertThat(result.totalSalesAmount()).isEqualTo(110_000L);
		assertThat(result.totalRefundAmount()).isEqualTo(110_000L);
		assertThat(result.totalNetSalesAmount()).isZero();
		assertThat(result.totalSupplyAmount()).isZero();
		assertThat(result.totalVatAmount()).isZero();
	}

	@Test
	@DisplayName("원본 상품 가격·과세구분이 변경되어도 정산은 주문 시점 스냅샷을 기준으로 재집계해도 멱등하게 동일 결과를 반환한다")
	void aggregateUsesOrderSnapshotAndIsIdempotent() {
		Product book = productRepository.save(new Product("이펙티브 자바", 36_000L, TaxType.TAX_FREE));
		Product mug = productRepository.save(new Product("머그컵", 11_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(
			OrderItem.from(book, 1),
			OrderItem.from(mug, 2)
		), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T14:00:00"));
		order.deliver(kstClock("2026-11-28T12:00:00"));
		orderRepository.save(order);

		// 원본 상품 변경
		book.changePrice(50_000L);
		book.changeTaxType(TaxType.TAXABLE);
		mug.changePrice(99_000L);
		productRepository.saveAndFlush(book);
		productRepository.saveAndFlush(mug);

		DailySettlement firstRun = dailySettlementService.aggregate(LocalDate.of(2026, 11, 28));
		DailySettlement reRun = dailySettlementService.aggregate(LocalDate.of(2026, 11, 28));

		assertThat(firstRun).isEqualTo(reRun);
		assertThat(firstRun.taxable().salesAmount()).isEqualTo(22_000L);
		assertThat(firstRun.taxable().supplyAmount()).isEqualTo(20_000L);
		assertThat(firstRun.taxable().vatAmount()).isEqualTo(2_000L);
		assertThat(firstRun.taxFree().salesAmount()).isEqualTo(36_000L);
		assertThat(firstRun.taxFree().vatAmount()).isZero();
		assertThat(firstRun.totalNetSalesAmount()).isEqualTo(58_000L);
	}

	@Test
	@DisplayName("배치 진입점 aggregateYesterday()는 주입된 KST Clock 기준 전일(D-1)을 집계한다")
	void aggregateYesterdayUsesInjectedKstClock() {
		Product item = productRepository.save(new Product("키캡 세트", 33_000L, TaxType.TAXABLE));

		Order nov28Order = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-27T10:00:00"));
		nov28Order.ship(kstClock("2026-11-27T14:00:00"));
		nov28Order.deliver(kstClock("2026-11-28T20:00:00"));
		orderRepository.save(nov28Order);

		// 2026-11-29 00:05:00 KST (== 2026-11-28 15:05:00 UTC) 시점에 배치 실행 → 전일은 2026-11-28
		Clock batchRunClock = Clock.fixed(Instant.parse("2026-11-28T15:05:00Z"), KST);
		DailySettlementService serviceWithFixedClock = new DailySettlementService(
			orderRepository, dailySettlementCalculator, batchRunClock
		);

		DailySettlement yesterdaySettlement = serviceWithFixedClock.aggregateYesterday();

		assertThat(yesterdaySettlement.settlementDate()).isEqualTo(LocalDate.of(2026, 11, 28));
		assertThat(yesterdaySettlement.recognizedOrderCount()).isEqualTo(1);
		assertThat(yesterdaySettlement.totalSalesAmount()).isEqualTo(33_000L);
		assertThat(yesterdaySettlement.totalSupplyAmount()).isEqualTo(30_000L);
		assertThat(yesterdaySettlement.totalVatAmount()).isEqualTo(3_000L);
	}

	@Test
	@DisplayName("DB 영속화된 과세 10원 주문 6건은 주문 단위 스냅샷 합(공급 54원, 부가세 6원)으로 집계되고 다른 날 환불 시 동일 스냅샷(-9원, -1원)이 역분개된다")
	void aggregateSumsPersistedPerOrderVatSnapshotsAndReversesExactSnapshotOnRefund() {
		Product tenWonTaxable = productRepository.save(new Product("10원 과세 상품", 10L, TaxType.TAXABLE));

		for (int i = 0; i < 6; i++) {
			Order order = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock("2026-11-27T10:00:00"));
			order.ship(kstClock("2026-11-27T15:00:00"));
			order.deliver(kstClock("2026-11-28T12:00:00"));
			if (i == 0) {
				order.refund(kstClock("2026-11-30T09:00:00"));
			}
			orderRepository.save(order);
		}

		DailySettlement nov28 = dailySettlementService.aggregate(LocalDate.of(2026, 11, 28));
		DailySettlement nov30 = dailySettlementService.aggregate(LocalDate.of(2026, 11, 30));

		// 주문 단위 스냅샷 합: 6건 × (공급 9원, 부가세 1원) = 공급 54원, 부가세 6원 (일 합계 60/11 → 55/5가 아님)
		assertThat(nov28.recognizedOrderCount()).isEqualTo(6);
		assertThat(nov28.taxable().netSalesAmount()).isEqualTo(60L);
		assertThat(nov28.taxable().supplyAmount()).isEqualTo(54L);
		assertThat(nov28.taxable().vatAmount()).isEqualTo(6L);
		assertThat(nov28.totalSupplyAmount()).isEqualTo(54L);
		assertThat(nov28.totalVatAmount()).isEqualTo(6L);

		// 11/30 환불 역분개: 주문 스냅샷과 정확히 동일한 -9원 / -1원
		assertThat(nov30.refundedOrderCount()).isEqualTo(1);
		assertThat(nov30.taxable().netSalesAmount()).isEqualTo(-10L);
		assertThat(nov30.taxable().supplyAmount()).isEqualTo(-9L);
		assertThat(nov30.taxable().vatAmount()).isEqualTo(-1L);
		assertThat(nov30.totalSupplyAmount()).isEqualTo(-9L);
		assertThat(nov30.totalVatAmount()).isEqualTo(-1L);
	}

	private static Clock kstClock(String localDateTimeIso) {
		Instant instant = LocalDateTime.parse(localDateTimeIso).atZone(KST).toInstant();
		return Clock.fixed(instant, KST);
	}
}
