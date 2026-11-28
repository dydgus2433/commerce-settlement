package com.yonghyun.commerce_settle.domain.settlement;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.settlement.VatCalculator.VatSplit;

/**
 * 과세 구분({@link TaxType#TAXABLE} / {@link TaxType#TAX_FREE})별 일 정산 집계 결과.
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
		long refundAmount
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
		VatSplit vatSplit = VatCalculator.split(taxType, netSalesAmount);
		return new TaxTypeSettlement(
			taxType,
			recognizedOrderCount,
			refundedOrderCount,
			salesAmount,
			refundAmount,
			netSalesAmount,
			vatSplit.supplyAmount(),
			vatSplit.vatAmount()
		);
	}
}
