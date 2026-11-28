package com.yonghyun.commerce_settle.domain.settlement;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * 특정 정산 기준일(Asia/Seoul)의 일 단위 정산 도메인 집계 결과.
 * 4단계 일 배치에서 그대로 받아 영속화(upsert)할 수 있는 순수 도메인 값 객체다.
 */
public record DailySettlement(
	LocalDate settlementDate,
	ZoneId timeZone,
	long recognizedOrderCount,
	long refundedOrderCount,
	long totalSalesAmount,
	long totalRefundAmount,
	long totalNetSalesAmount,
	long totalSupplyAmount,
	long totalVatAmount,
	TaxTypeSettlement taxable,
	TaxTypeSettlement taxFree
) {

	public static DailySettlement of(
		LocalDate settlementDate,
		ZoneId timeZone,
		long recognizedOrderCount,
		long refundedOrderCount,
		TaxTypeSettlement taxable,
		TaxTypeSettlement taxFree
	) {
		Objects.requireNonNull(settlementDate, "정산 기준일은 필수입니다.");
		Objects.requireNonNull(timeZone, "시간대는 필수입니다.");
		Objects.requireNonNull(taxable, "과세 집계는 필수입니다.");
		Objects.requireNonNull(taxFree, "면세 집계는 필수입니다.");
		if (taxable.taxType() != TaxType.TAXABLE) {
			throw new IllegalArgumentException("과세 집계는 TAXABLE이어야 합니다.");
		}
		if (taxFree.taxType() != TaxType.TAX_FREE) {
			throw new IllegalArgumentException("면세 집계는 TAX_FREE여야 합니다.");
		}
		if (recognizedOrderCount < 0 || refundedOrderCount < 0) {
			throw new IllegalArgumentException("정산 주문 건수는 0 이상이어야 합니다.");
		}

		long totalSalesAmount = Math.addExact(taxable.salesAmount(), taxFree.salesAmount());
		long totalRefundAmount = Math.addExact(taxable.refundAmount(), taxFree.refundAmount());
		long totalNetSalesAmount = Math.addExact(taxable.netSalesAmount(), taxFree.netSalesAmount());
		long totalSupplyAmount = Math.addExact(taxable.supplyAmount(), taxFree.supplyAmount());
		long totalVatAmount = Math.addExact(taxable.vatAmount(), taxFree.vatAmount());

		return new DailySettlement(
			settlementDate,
			timeZone,
			recognizedOrderCount,
			refundedOrderCount,
			totalSalesAmount,
			totalRefundAmount,
			totalNetSalesAmount,
			totalSupplyAmount,
			totalVatAmount,
			taxable,
			taxFree
		);
	}
}
