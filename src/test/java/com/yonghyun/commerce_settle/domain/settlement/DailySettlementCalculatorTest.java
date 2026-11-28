package com.yonghyun.commerce_settle.domain.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.settlement.VatCalculator.VatSplit;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DailySettlementCalculatorTest {

	private static final ZoneId KST = TimeConfig.SETTLEMENT_ZONE;
	private final DailySettlementCalculator calculator = new DailySettlementCalculator();

	@Test
	@DisplayName("결제일과 배송완료일이 다르면 결제일에는 매출이 0원이고 배송완료일에만 매출로 인식된다")
	void revenueIsRecognizedOnDeliveryDateNotPaymentDate() {
		Product keyboard = new Product("무선 키보드", 110_000L, TaxType.TAXABLE);

		Order order = Order.create(List.of(OrderItem.from(keyboard, 1)), kstClock("2026-11-26T10:00:00"));
		order.ship(kstClock("2026-11-27T09:00:00"));
		order.deliver(kstClock("2026-11-28T14:30:00"));

		DailySettlement paymentDay = calculator.calculate(LocalDate.of(2026, 11, 26), List.of(order));
		DailySettlement shippingDay = calculator.calculate(LocalDate.of(2026, 11, 27), List.of(order));
		DailySettlement deliveryDay = calculator.calculate(LocalDate.of(2026, 11, 28), List.of(order));

		assertEmptySettlement(paymentDay);
		assertEmptySettlement(shippingDay);

		assertThat(deliveryDay.recognizedOrderCount()).isEqualTo(1);
		assertThat(deliveryDay.refundedOrderCount()).isZero();
		assertThat(deliveryDay.totalSalesAmount()).isEqualTo(110_000L);
		assertThat(deliveryDay.totalRefundAmount()).isZero();
		assertThat(deliveryDay.totalNetSalesAmount()).isEqualTo(110_000L);
		assertThat(deliveryDay.totalSupplyAmount()).isEqualTo(100_000L);
		assertThat(deliveryDay.totalVatAmount()).isEqualTo(10_000L);
		assertThat(deliveryDay.taxable().salesAmount()).isEqualTo(110_000L);
		assertThat(deliveryDay.taxFree().salesAmount()).isZero();
	}

	@Test
	@DisplayName("배송완료 전 취소(PAID/SHIPPING → CANCELED)는 결제일과 취소일 모두 매출·차감에 반영되지 않는다")
	void preDeliveryCancellationDoesNotAffectSettlement() {
		Product item = new Product("텀블러", 33_000L, TaxType.TAXABLE);

		Order paidThenCanceled = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-27T10:00:00"));
		paidThenCanceled.cancel(kstClock("2026-11-28T11:00:00"));

		Order shippingThenCanceled = Order.create(List.of(OrderItem.from(item, 2)), kstClock("2026-11-27T12:00:00"));
		shippingThenCanceled.ship(kstClock("2026-11-27T18:00:00"));
		shippingThenCanceled.cancel(kstClock("2026-11-28T15:00:00"));

		List<Order> orders = List.of(paidThenCanceled, shippingThenCanceled);

		assertEmptySettlement(calculator.calculate(LocalDate.of(2026, 11, 27), orders));
		assertEmptySettlement(calculator.calculate(LocalDate.of(2026, 11, 28), orders));
	}

	@Test
	@DisplayName("배송완료 후 환불(DELIVERED → REFUNDED)은 배송완료일에 매출(+), 환불일에 차감(-)으로 반영되어 환불일 순매출이 음수가 된다")
	void refundAfterDeliveryRecognizesOnDeliveryDateAndDeductsOnRefundDate() {
		Product coffee = new Product("스페셜티 원두", 10_000L, TaxType.TAXABLE);

		Order order = Order.create(List.of(OrderItem.from(coffee, 1)), kstClock("2026-11-25T10:00:00"));
		order.ship(kstClock("2026-11-26T10:00:00"));
		order.deliver(kstClock("2026-11-27T14:00:00"));
		order.refund(kstClock("2026-11-29T16:00:00"));

		DailySettlement deliveryDay = calculator.calculate(LocalDate.of(2026, 11, 27), List.of(order));
		DailySettlement middleDay = calculator.calculate(LocalDate.of(2026, 11, 28), List.of(order));
		DailySettlement refundDay = calculator.calculate(LocalDate.of(2026, 11, 29), List.of(order));

		// 배송완료일: 매출 +10,000원 (공급가액 9,091원, 부가세 909원)
		assertThat(deliveryDay.recognizedOrderCount()).isEqualTo(1);
		assertThat(deliveryDay.refundedOrderCount()).isZero();
		assertThat(deliveryDay.totalSalesAmount()).isEqualTo(10_000L);
		assertThat(deliveryDay.totalRefundAmount()).isZero();
		assertThat(deliveryDay.totalNetSalesAmount()).isEqualTo(10_000L);
		assertThat(deliveryDay.totalSupplyAmount()).isEqualTo(9_091L);
		assertThat(deliveryDay.totalVatAmount()).isEqualTo(909L);

		// 중간 날짜: 0원
		assertEmptySettlement(middleDay);

		// 환불일: 매출 0원, 환불 10,000원 → 순매출 -10,000원 (공급가액 -9,091원, 부가세 -909원)
		assertThat(refundDay.recognizedOrderCount()).isZero();
		assertThat(refundDay.refundedOrderCount()).isEqualTo(1);
		assertThat(refundDay.totalSalesAmount()).isZero();
		assertThat(refundDay.totalRefundAmount()).isEqualTo(10_000L);
		assertThat(refundDay.totalNetSalesAmount()).isEqualTo(-10_000L);
		assertThat(refundDay.totalSupplyAmount()).isEqualTo(-9_091L);
		assertThat(refundDay.totalVatAmount()).isEqualTo(-909L);
		assertThat(refundDay.totalSupplyAmount() + refundDay.totalVatAmount())
			.isEqualTo(refundDay.totalNetSalesAmount());
	}

	@Test
	@DisplayName("같은 날 배송완료와 환불이 모두 일어나면 매출과 차감이 각각 1건씩 기록되고 순매출은 0원이 된다")
	void sameDayDeliveryAndRefundNetsToZero() {
		Product keyboard = new Product("기계식 키보드", 55_000L, TaxType.TAXABLE);

		Order order = Order.create(List.of(OrderItem.from(keyboard, 1)), kstClock("2026-11-27T09:00:00"));
		order.ship(kstClock("2026-11-27T18:00:00"));
		order.deliver(kstClock("2026-11-28T10:00:00"));
		order.refund(kstClock("2026-11-28T17:00:00"));

		DailySettlement settlement = calculator.calculate(LocalDate.of(2026, 11, 28), List.of(order));

		assertThat(settlement.recognizedOrderCount()).isEqualTo(1);
		assertThat(settlement.refundedOrderCount()).isEqualTo(1);
		assertThat(settlement.totalSalesAmount()).isEqualTo(55_000L);
		assertThat(settlement.totalRefundAmount()).isEqualTo(55_000L);
		assertThat(settlement.totalNetSalesAmount()).isZero();
		assertThat(settlement.totalSupplyAmount()).isZero();
		assertThat(settlement.totalVatAmount()).isZero();
	}

	@Test
	@DisplayName("과세·면세 상품이 섞인 단일 주문은 과세·면세별로 정확히 분리 집계되고 전체 주문 건수는 1건이다")
	void mixedTaxOrderSplitsTaxableAndTaxFreeAccurately() {
		Product keyboard = new Product("무선 키보드", 88_000L, TaxType.TAXABLE);
		Product mouse = new Product("무선 마우스", 22_000L, TaxType.TAXABLE);
		Product book = new Product("스프링 입문", 28_000L, TaxType.TAX_FREE);

		Order order = Order.create(List.of(
			OrderItem.from(keyboard, 1),
			OrderItem.from(mouse, 1),
			OrderItem.from(book, 2)
		), kstClock("2026-11-27T10:00:00"));
		order.ship(kstClock("2026-11-27T14:00:00"));
		order.deliver(kstClock("2026-11-28T11:00:00"));

		DailySettlement settlement = calculator.calculate(LocalDate.of(2026, 11, 28), List.of(order));

		// 전체: 주문 1건, 과세 110,000 + 면세 56,000 = 166,000원
		assertThat(settlement.recognizedOrderCount()).isEqualTo(1);
		assertThat(settlement.totalSalesAmount()).isEqualTo(166_000L);
		assertThat(settlement.totalNetSalesAmount()).isEqualTo(166_000L);
		assertThat(settlement.totalSupplyAmount()).isEqualTo(156_000L);
		assertThat(settlement.totalVatAmount()).isEqualTo(10_000L);

		// 과세 상품 2종이 들어있어도 과세 인식 주문 건수는 1건
		assertThat(settlement.taxable().recognizedOrderCount()).isEqualTo(1);
		assertThat(settlement.taxable().salesAmount()).isEqualTo(110_000L);
		assertThat(settlement.taxable().supplyAmount()).isEqualTo(100_000L);
		assertThat(settlement.taxable().vatAmount()).isEqualTo(10_000L);

		// 면세: 부가세 0원
		assertThat(settlement.taxFree().recognizedOrderCount()).isEqualTo(1);
		assertThat(settlement.taxFree().salesAmount()).isEqualTo(56_000L);
		assertThat(settlement.taxFree().supplyAmount()).isEqualTo(56_000L);
		assertThat(settlement.taxFree().vatAmount()).isZero();
	}

	@Test
	@DisplayName("KST(Asia/Seoul) 자정 경계에서 23:59:59.999는 당일, 익일 00:00:00.000은 익일로 정확히 분리된다")
	void midnightBoundaryInAsiaSeoulIsHalfOpenInterval() {
		Product item = new Product("경계 테스트 상품", 11_000L, TaxType.TAXABLE);

		// 2026-11-28 23:59:59.999 KST == 2026-11-28 14:59:59.999 UTC
		Clock beforeMidnightKst = Clock.fixed(Instant.parse("2026-11-28T14:59:59.999Z"), KST);
		// 2026-11-29 00:00:00.000 KST == 2026-11-28 15:00:00.000 UTC (UTC 기준으로는 아직 28일!)
		Clock exactMidnightKst = Clock.fixed(Instant.parse("2026-11-28T15:00:00.000Z"), KST);

		Order deliveredBeforeMidnight = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-27T10:00:00"));
		deliveredBeforeMidnight.ship(kstClock("2026-11-27T18:00:00"));
		deliveredBeforeMidnight.deliver(beforeMidnightKst);

		Order deliveredAtMidnight = Order.create(List.of(OrderItem.from(item, 2)), kstClock("2026-11-27T10:00:00"));
		deliveredAtMidnight.ship(kstClock("2026-11-27T18:00:00"));
		deliveredAtMidnight.deliver(exactMidnightKst);

		// 환불 경계도 동일하게 검증 (28일 23:59:59.999 환불 vs 29일 00:00:00.000 환불)
		Order refundedBeforeMidnight = Order.create(List.of(OrderItem.from(item, 1)), kstClock("2026-11-25T10:00:00"));
		refundedBeforeMidnight.ship(kstClock("2026-11-25T12:00:00"));
		refundedBeforeMidnight.deliver(kstClock("2026-11-26T12:00:00"));
		refundedBeforeMidnight.refund(beforeMidnightKst);

		Order refundedAtMidnight = Order.create(List.of(OrderItem.from(item, 3)), kstClock("2026-11-25T10:00:00"));
		refundedAtMidnight.ship(kstClock("2026-11-25T12:00:00"));
		refundedAtMidnight.deliver(kstClock("2026-11-26T12:00:00"));
		refundedAtMidnight.refund(exactMidnightKst);

		List<Order> orders = List.of(
			deliveredBeforeMidnight, deliveredAtMidnight, refundedBeforeMidnight, refundedAtMidnight
		);

		DailySettlement nov28 = calculator.calculate(LocalDate.of(2026, 11, 28), orders);
		DailySettlement nov29 = calculator.calculate(LocalDate.of(2026, 11, 29), orders);

		// 11/28: 매출 11,000원(1건), 환불 11,000원(1건) → 순매출 0원
		assertThat(nov28.recognizedOrderCount()).isEqualTo(1);
		assertThat(nov28.refundedOrderCount()).isEqualTo(1);
		assertThat(nov28.totalSalesAmount()).isEqualTo(11_000L);
		assertThat(nov28.totalRefundAmount()).isEqualTo(11_000L);
		assertThat(nov28.totalNetSalesAmount()).isZero();

		// 11/29: 매출 22,000원(1건), 환불 33,000원(1건) → 순매출 -11,000원 (공급가액 -10,000, 부가세 -1,000)
		assertThat(nov29.recognizedOrderCount()).isEqualTo(1);
		assertThat(nov29.refundedOrderCount()).isEqualTo(1);
		assertThat(nov29.totalSalesAmount()).isEqualTo(22_000L);
		assertThat(nov29.totalRefundAmount()).isEqualTo(33_000L);
		assertThat(nov29.totalNetSalesAmount()).isEqualTo(-11_000L);
		assertThat(nov29.totalSupplyAmount()).isEqualTo(-10_000L);
		assertThat(nov29.totalVatAmount()).isEqualTo(-1_000L);
	}

	@Test
	@DisplayName("여러 주문과 여러 날이 섞인 복합 시나리오에서 날짜별·과세구분별 정산이 모두 정확히 집계된다")
	void multiOrderMultiDayComplexScenario() {
		Product laptopStand = new Product("노트북 거치대", 50_000L, TaxType.TAXABLE);
		Product apple = new Product("제주 사과", 20_000L, TaxType.TAX_FREE);

		// 주문1: 11/27 결제 → 11/28 배송완료 (과세 50,000 + 면세 20,000 = 70,000)
		Order order1 = Order.create(List.of(
			OrderItem.from(laptopStand, 1),
			OrderItem.from(apple, 1)
		), kstClock("2026-11-27T09:00:00"));
		order1.ship(kstClock("2026-11-27T15:00:00"));
		order1.deliver(kstClock("2026-11-28T11:00:00"));

		// 주문2: 11/27 결제 → 11/28 배송완료 → 11/29 환불 (과세 100,000)
		Order order2 = Order.create(List.of(
			OrderItem.from(laptopStand, 2)
		), kstClock("2026-11-27T10:00:00"));
		order2.ship(kstClock("2026-11-27T16:00:00"));
		order2.deliver(kstClock("2026-11-28T14:00:00"));
		order2.refund(kstClock("2026-11-29T10:00:00"));

		// 주문3: 11/28 결제 → 11/28 배송전 취소 (정산 제외)
		Order order3 = Order.create(List.of(
			OrderItem.from(apple, 3)
		), kstClock("2026-11-28T09:00:00"));
		order3.cancel(kstClock("2026-11-28T13:00:00"));

		// 주문4: 11/28 결제 → 11/29 배송완료 (면세 40,000)
		Order order4 = Order.create(List.of(
			OrderItem.from(apple, 2)
		), kstClock("2026-11-28T12:00:00"));
		order4.ship(kstClock("2026-11-28T18:00:00"));
		order4.deliver(kstClock("2026-11-29T15:00:00"));

		// 주문5: 11/29 결제 후 아직 배송중 (정산 제외)
		Order order5 = Order.create(List.of(
			OrderItem.from(laptopStand, 1)
		), kstClock("2026-11-29T08:00:00"));
		order5.ship(kstClock("2026-11-29T14:00:00"));

		List<Order> allOrders = List.of(order1, order2, order3, order4, order5);

		// 11/27: 아직 배송완료 없음 → 0원
		assertEmptySettlement(calculator.calculate(LocalDate.of(2026, 11, 27), allOrders));

		// 11/28: 주문1(과세 50,000 → 공급 45,455 / 부가세 4,545, 면세 20,000)
		//      + 주문2(과세 100,000 → 공급 90,909 / 부가세 9,091)
		// 주문 단위 과세 합계: 순매출 150,000, 공급가액 45,455 + 90,909 = 136,364, 부가세 4,545 + 9,091 = 13,636
		// 면세 순매출 20,000 → 부가세 0, 공급가액 20,000
		DailySettlement nov28 = calculator.calculate(LocalDate.of(2026, 11, 28), allOrders);
		assertThat(nov28.recognizedOrderCount()).isEqualTo(2);
		assertThat(nov28.refundedOrderCount()).isZero();
		assertThat(nov28.totalSalesAmount()).isEqualTo(170_000L);
		assertThat(nov28.totalRefundAmount()).isZero();
		assertThat(nov28.totalNetSalesAmount()).isEqualTo(170_000L);
		assertThat(nov28.taxable().salesAmount()).isEqualTo(150_000L);
		assertThat(nov28.taxable().recognizedOrderCount()).isEqualTo(2);
		assertThat(nov28.taxable().supplyAmount()).isEqualTo(136_364L);
		assertThat(nov28.taxable().vatAmount()).isEqualTo(13_636L);
		assertThat(nov28.taxFree().salesAmount()).isEqualTo(20_000L);
		assertThat(nov28.taxFree().recognizedOrderCount()).isEqualTo(1);
		assertThat(nov28.taxFree().supplyAmount()).isEqualTo(20_000L);
		assertThat(nov28.taxFree().vatAmount()).isZero();
		assertThat(nov28.totalSupplyAmount()).isEqualTo(156_364L);
		assertThat(nov28.totalVatAmount()).isEqualTo(13_636L);

		// 11/29: 주문4(면세 +40,000) 인식, 주문2(과세 -100,000, 스냅샷 공급 -90,909 / 부가세 -9,091) 환불 역분개
		// 면세 순매출 +40,000 → 부가세 0, 공급가액 40,000
		// 합계 순매출 -60,000, 공급가액 -50,909, 부가세 -9,091 (-50,909 + -9,091 == -60,000)
		DailySettlement nov29 = calculator.calculate(LocalDate.of(2026, 11, 29), allOrders);
		assertThat(nov29.recognizedOrderCount()).isEqualTo(1);
		assertThat(nov29.refundedOrderCount()).isEqualTo(1);
		assertThat(nov29.totalSalesAmount()).isEqualTo(40_000L);
		assertThat(nov29.totalRefundAmount()).isEqualTo(100_000L);
		assertThat(nov29.totalNetSalesAmount()).isEqualTo(-60_000L);
		assertThat(nov29.taxable().netSalesAmount()).isEqualTo(-100_000L);
		assertThat(nov29.taxable().supplyAmount()).isEqualTo(-90_909L);
		assertThat(nov29.taxable().vatAmount()).isEqualTo(-9_091L);
		assertThat(nov29.taxFree().netSalesAmount()).isEqualTo(40_000L);
		assertThat(nov29.taxFree().supplyAmount()).isEqualTo(40_000L);
		assertThat(nov29.taxFree().vatAmount()).isZero();
		assertThat(nov29.totalSupplyAmount()).isEqualTo(-50_909L);
		assertThat(nov29.totalVatAmount()).isEqualTo(-9_091L);
		assertThat(nov29.totalSupplyAmount() + nov29.totalVatAmount()).isEqualTo(nov29.totalNetSalesAmount());
	}

	@Test
	@DisplayName("과세 10원짜리 주문 6건은 주문 단위 부가세 합(6원)이 일 합계 1/11(5원)과 1원 다르게 집계된다")
	void perOrderVatRoundingDiffersFromDailyTotalVat() {
		Product tenWonTaxable = new Product("10원 과세 상품", 10L, TaxType.TAXABLE);

		List<Order> orders = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			Order order = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock("2026-11-27T10:00:00"));
			order.ship(kstClock("2026-11-27T15:00:00"));
			order.deliver(kstClock("2026-11-28T12:00:00"));
			// 각 주문 스냅샷: 10 / 11 = 0.909... → vat = 1원, supply = 9원
			assertThat(order.getTaxableSupplyAmount()).isEqualTo(9L);
			assertThat(order.getTaxableVatAmount()).isEqualTo(1L);
			assertThat(order.getTaxableSupplyAmount() + order.getTaxableVatAmount()).isEqualTo(10L);
			orders.add(order);
		}

		DailySettlement settlement = calculator.calculate(LocalDate.of(2026, 11, 28), orders);

		// 주문 단위 합: supply = 9 × 6 = 54원, vat = 1 × 6 = 6원
		assertThat(settlement.recognizedOrderCount()).isEqualTo(6);
		assertThat(settlement.taxable().netSalesAmount()).isEqualTo(60L);
		assertThat(settlement.taxable().supplyAmount()).isEqualTo(54L);
		assertThat(settlement.taxable().vatAmount()).isEqualTo(6L);
		assertThat(settlement.totalSupplyAmount()).isEqualTo(54L);
		assertThat(settlement.totalVatAmount()).isEqualTo(6L);
		// 항등식 검증: supplyAmount + vatAmount == taxableNetSalesAmount
		assertThat(settlement.taxable().supplyAmount() + settlement.taxable().vatAmount())
			.isEqualTo(settlement.taxable().netSalesAmount());

		// 구 일 합계 1/11 방식(60 / 11 = 5.45... → vat = 5원, supply = 55원)과 정확히 1원 차이임을 직접 입증
		VatSplit dailySumSplit = VatCalculator.split(TaxType.TAXABLE, 60L);
		assertThat(dailySumSplit.supplyAmount()).isEqualTo(55L);
		assertThat(dailySumSplit.vatAmount()).isEqualTo(5L);
		assertThat(settlement.taxable().vatAmount() - dailySumSplit.vatAmount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("다른 날 환불 시 주문 스냅샷과 동일한 공급가액·부가세가 역분개되어 다른 주문과 섞여도 다일간 누계가 정확히 일치한다")
	void crossDayRefundReversesExactOrderSnapshotEvenWhenMixedWithOtherDeliveries() {
		Product tenWonTaxable = new Product("10원 과세 상품", 10L, TaxType.TAXABLE);
		Product fiveWonTaxable = new Product("5원 과세 상품", 5L, TaxType.TAXABLE);

		// 주문A: 11/28 배송완료 (10원 → supply 9, vat 1), 유지
		Order keptOrder = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock("2026-11-27T10:00:00"));
		keptOrder.ship(kstClock("2026-11-27T12:00:00"));
		keptOrder.deliver(kstClock("2026-11-28T10:00:00"));

		// 주문B: 11/28 배송완료 (10원 → supply 9, vat 1) → 11/29 환불 (역분개: -9, -1)
		Order refundedOrder = Order.create(List.of(OrderItem.from(tenWonTaxable, 1)), kstClock("2026-11-27T10:00:00"));
		refundedOrder.ship(kstClock("2026-11-27T12:00:00"));
		refundedOrder.deliver(kstClock("2026-11-28T11:00:00"));
		refundedOrder.refund(kstClock("2026-11-29T15:00:00"));

		// 주문C: 11/29 배송완료 (5원 → 5/11=0.454... → supply 5, vat 0)
		Order smallOrderOnRefundDay = Order.create(List.of(OrderItem.from(fiveWonTaxable, 1)), kstClock("2026-11-28T10:00:00"));
		smallOrderOnRefundDay.ship(kstClock("2026-11-28T12:00:00"));
		smallOrderOnRefundDay.deliver(kstClock("2026-11-29T11:00:00"));

		List<Order> orders = List.of(keptOrder, refundedOrder, smallOrderOnRefundDay);

		DailySettlement nov28 = calculator.calculate(LocalDate.of(2026, 11, 28), orders);
		DailySettlement nov29 = calculator.calculate(LocalDate.of(2026, 11, 29), orders);

		// 11/28: 주문A + 주문B = 순매출 20원, 공급가액 18원, 부가세 2원
		assertThat(nov28.taxable().netSalesAmount()).isEqualTo(20L);
		assertThat(nov28.taxable().supplyAmount()).isEqualTo(18L);
		assertThat(nov28.taxable().vatAmount()).isEqualTo(2L);

		// 11/29: 주문C(+5, 공급 +5, 부가세 0) + 주문B 환불(-10, 공급 -9, 부가세 -1)
		// → 순매출 -5원, 공급가액 -4원, 부가세 -1원 (일 합계 -5/11이었다면 부가세 0원으로 1원 오차 발생!)
		assertThat(nov29.taxable().salesAmount()).isEqualTo(5L);
		assertThat(nov29.taxable().refundAmount()).isEqualTo(10L);
		assertThat(nov29.taxable().netSalesAmount()).isEqualTo(-5L);
		assertThat(nov29.taxable().supplyAmount()).isEqualTo(-4L);
		assertThat(nov29.taxable().vatAmount()).isEqualTo(-1L);
		assertThat(nov29.taxable().supplyAmount() + nov29.taxable().vatAmount())
			.isEqualTo(nov29.taxable().netSalesAmount());

		// 이틀 누계는 환불되지 않은 주문A(9/1) + 주문C(5/0) 스냅샷 합(14/1)과 정확히 일치한다
		assertThat(nov28.taxable().supplyAmount() + nov29.taxable().supplyAmount())
			.isEqualTo(keptOrder.getTaxableSupplyAmount() + smallOrderOnRefundDay.getTaxableSupplyAmount());
		assertThat(nov28.taxable().vatAmount() + nov29.taxable().vatAmount())
			.isEqualTo(keptOrder.getTaxableVatAmount() + smallOrderOnRefundDay.getTaxableVatAmount());
	}

	@Test
	@DisplayName("반올림이 발생하는 과세·면세 혼합 주문도 같은 날 배송완료·환불되면 공급가액·부가세·순매출이 정확히 0원으로 상계된다")
	void sameDayMixedTaxOrderDeliveryAndRefundNetsToZero() {
		Product taxableItem = new Product("10원 과세 상품", 10L, TaxType.TAXABLE);
		Product taxFreeItem = new Product("25원 면세 상품", 25L, TaxType.TAX_FREE);

		Order order = Order.create(List.of(
			OrderItem.from(taxableItem, 1),
			OrderItem.from(taxFreeItem, 1)
		), kstClock("2026-11-27T09:00:00"));
		order.ship(kstClock("2026-11-27T18:00:00"));
		order.deliver(kstClock("2026-11-28T10:00:00"));
		order.refund(kstClock("2026-11-28T17:00:00"));

		DailySettlement settlement = calculator.calculate(LocalDate.of(2026, 11, 28), List.of(order));

		assertThat(settlement.recognizedOrderCount()).isEqualTo(1);
		assertThat(settlement.refundedOrderCount()).isEqualTo(1);
		assertThat(settlement.taxable().salesAmount()).isEqualTo(10L);
		assertThat(settlement.taxable().refundAmount()).isEqualTo(10L);
		assertThat(settlement.taxable().netSalesAmount()).isZero();
		assertThat(settlement.taxable().supplyAmount()).isZero();
		assertThat(settlement.taxable().vatAmount()).isZero();
		assertThat(settlement.taxFree().salesAmount()).isEqualTo(25L);
		assertThat(settlement.taxFree().refundAmount()).isEqualTo(25L);
		assertThat(settlement.taxFree().netSalesAmount()).isZero();
		assertThat(settlement.taxFree().supplyAmount()).isZero();
		assertThat(settlement.taxFree().vatAmount()).isZero();
		assertThat(settlement.totalNetSalesAmount()).isZero();
		assertThat(settlement.totalSupplyAmount()).isZero();
		assertThat(settlement.totalVatAmount()).isZero();
	}

	@Test
	@DisplayName("TaxTypeSettlement는 공급가액 + 부가세 == 순매출 항등식이나 면세 부가세 0원 불변식을 위반하면 예외를 던진다")
	void taxTypeSettlementEnforcesIdentityAndTaxFreeZeroVatInvariant() {
		assertThatThrownBy(() -> TaxTypeSettlement.of(TaxType.TAXABLE, 1, 0, 100L, 0L, 90L, 9L))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("일치");

		assertThatThrownBy(() -> TaxTypeSettlement.of(TaxType.TAX_FREE, 1, 0, 100L, 0L, 91L, 9L))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("0원");
	}

	private static Clock kstClock(String localDateTimeIso) {
		Instant instant = LocalDateTime.parse(localDateTimeIso).atZone(KST).toInstant();
		return Clock.fixed(instant, KST);
	}

	private static void assertEmptySettlement(DailySettlement settlement) {
		assertThat(settlement.recognizedOrderCount()).isZero();
		assertThat(settlement.refundedOrderCount()).isZero();
		assertThat(settlement.totalSalesAmount()).isZero();
		assertThat(settlement.totalRefundAmount()).isZero();
		assertThat(settlement.totalNetSalesAmount()).isZero();
		assertThat(settlement.totalSupplyAmount()).isZero();
		assertThat(settlement.totalVatAmount()).isZero();
		assertThat(settlement.taxable().netSalesAmount()).isZero();
		assertThat(settlement.taxFree().netSalesAmount()).isZero();
	}
}
