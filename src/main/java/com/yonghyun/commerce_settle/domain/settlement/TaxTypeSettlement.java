package com.yonghyun.commerce_settle.domain.settlement;

import com.yonghyun.commerce_settle.domain.entity.TaxType;

/**
 * 과세 구분({@link TaxType#TAXABLE} / {@link TaxType#TAX_FREE})별 일 정산 집계 결과.
 *
 * <p>{@code supplyAmount}와 {@code vatAmount}는 일 합계에 1/11을 재적용한 값이 아니라,
 * 각 주문 생성 시점에 스냅샷으로 확정된 주문 단위 공급가액·부가세의 합(배송완료 +, 환불 -)이다.
 */
public record TaxTypeSettlement(
	TaxType taxType,
	long recognizedOrderCount,
	long refundedOrderCount,
	long salesAmount,
	long refundAmount,
	long netSalesAmount,
	long supplyAmount,
	long vatAmount
) {

	public static TaxTypeSettlement of(
		TaxType taxType,
		long recognizedOrderCount,
		long refundedOrderCount,
		long salesAmount,
		long refundAmount,
		long supplyAmount,
		long vatAmount
	) {
		if (taxType == null) {
			throw new IllegalArgumentException("과세 구분은 필수입니다.");
		}
		if (recognizedOrderCount < 0 || refundedOrderCount < 0) {
			throw new IllegalArgumentException("정산 건수는 0 이상이어야 합니다.");
		}
		if (salesAmount < 0 || refundAmount < 0) {
			throw new IllegalArgumentException("매출 인식액과 환불 차감액은 0원 이상이어야 합니다.");
		}
		long netSalesAmount = Math.subtractExact(salesAmount, refundAmount);
		if (taxType == TaxType.TAX_FREE && vatAmount != 0L) {
			throw new IllegalArgumentException("면세 집계의 부가세는 항상 0원이어야 합니다. 입력값: " + vatAmount);
		}
		if (Math.addExact(supplyAmount, vatAmount) != netSalesAmount) {
			throw new IllegalArgumentException(
				"공급가액(" + supplyAmount + ") + 부가세(" + vatAmount + ")는 순매출(" + netSalesAmount + ")과 일치해야 합니다."
			);
		}
		return new TaxTypeSettlement(
			taxType,
			recognizedOrderCount,
			refundedOrderCount,
			salesAmount,
			refundAmount,
			netSalesAmount,
			supplyAmount,
			vatAmount
		);
	}
}
