package com.yonghyun.commerce_settle.domain.settlement;

import com.yonghyun.commerce_settle.config.TimeConfig;
import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 정산 규칙을 적용해 주문 목록으로부터 특정 기준일(Asia/Seoul)의 일 단위 정산을 계산하는 순수 도메인 계산기.
 *
 * <ol>
 *   <li>매출 인식: {@code deliveredAt}이 {@code [date 00:00:00, date+1 00:00:00)}에 속한 주문을 매출(+)로 인식</li>
 *   <li>환불 차감: {@code refundedAt}이 {@code [date 00:00:00, date+1 00:00:00)}에 속한 주문을 차감(-)으로 반영</li>
 *   <li>배송완료 전 취소({@code CANCELED})는 {@code deliveredAt == null, refundedAt == null}이므로 정산에 포함하지 않음</li>
 *   <li>과세({@link TaxType#TAXABLE})/면세({@link TaxType#TAX_FREE})는 {@link OrderItem} 스냅샷 기준으로 분리 집계</li>
 * </ol>
 */
@Component
public class DailySettlementCalculator {

	public DailySettlement calculate(LocalDate settlementDate, Collection<Order> orders) {
		Objects.requireNonNull(settlementDate, "정산 기준일은 필수입니다.");
		Objects.requireNonNull(orders, "주문 목록은 null일 수 없습니다.");

		LocalDateTime startInclusive = settlementDate.atStartOfDay();
		LocalDateTime endExclusive = settlementDate.plusDays(1).atStartOfDay();

		long recognizedOrderCount = 0L;
		long refundedOrderCount = 0L;

		long taxableSalesAmount = 0L;
		long taxableRefundAmount = 0L;
		long taxableRecognizedOrderCount = 0L;
		long taxableRefundedOrderCount = 0L;

		long taxFreeSalesAmount = 0L;
		long taxFreeRefundAmount = 0L;
		long taxFreeRecognizedOrderCount = 0L;
		long taxFreeRefundedOrderCount = 0L;

		for (Order order : orders) {
			Objects.requireNonNull(order, "주문은 null일 수 없습니다.");

			if (isWithinRange(order.getDeliveredAt(), startInclusive, endExclusive)) {
				recognizedOrderCount++;
				EnumSet<TaxType> presentTaxTypes = EnumSet.noneOf(TaxType.class);
				for (OrderItem item : order.getItems()) {
					long lineAmount = item.getLineAmount();
					if (item.getTaxType() == TaxType.TAXABLE) {
						taxableSalesAmount = Math.addExact(taxableSalesAmount, lineAmount);
					} else {
						taxFreeSalesAmount = Math.addExact(taxFreeSalesAmount, lineAmount);
					}
					presentTaxTypes.add(item.getTaxType());
				}
				if (presentTaxTypes.contains(TaxType.TAXABLE)) {
					taxableRecognizedOrderCount++;
				}
				if (presentTaxTypes.contains(TaxType.TAX_FREE)) {
					taxFreeRecognizedOrderCount++;
				}
			}

			if (isWithinRange(order.getRefundedAt(), startInclusive, endExclusive)) {
				refundedOrderCount++;
				EnumSet<TaxType> presentTaxTypes = EnumSet.noneOf(TaxType.class);
				for (OrderItem item : order.getItems()) {
					long lineAmount = item.getLineAmount();
					if (item.getTaxType() == TaxType.TAXABLE) {
						taxableRefundAmount = Math.addExact(taxableRefundAmount, lineAmount);
					} else {
						taxFreeRefundAmount = Math.addExact(taxFreeRefundAmount, lineAmount);
					}
					presentTaxTypes.add(item.getTaxType());
				}
				if (presentTaxTypes.contains(TaxType.TAXABLE)) {
					taxableRefundedOrderCount++;
				}
				if (presentTaxTypes.contains(TaxType.TAX_FREE)) {
					taxFreeRefundedOrderCount++;
				}
			}
		}

		TaxTypeSettlement taxable = TaxTypeSettlement.of(
			TaxType.TAXABLE,
			taxableRecognizedOrderCount,
			taxableRefundedOrderCount,
			taxableSalesAmount,
			taxableRefundAmount
		);
		TaxTypeSettlement taxFree = TaxTypeSettlement.of(
			TaxType.TAX_FREE,
			taxFreeRecognizedOrderCount,
			taxFreeRefundedOrderCount,
			taxFreeSalesAmount,
			taxFreeRefundAmount
		);

		return DailySettlement.of(
			settlementDate,
			TimeConfig.SETTLEMENT_ZONE,
			recognizedOrderCount,
			refundedOrderCount,
			taxable,
			taxFree
		);
	}

	private static boolean isWithinRange(
		LocalDateTime timestamp,
		LocalDateTime startInclusive,
		LocalDateTime endExclusive
	) {
		return timestamp != null
			&& !timestamp.isBefore(startInclusive)
			&& timestamp.isBefore(endExclusive);
	}
}
