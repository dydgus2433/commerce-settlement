package com.yonghyun.commerce_settle.dto;

import com.yonghyun.commerce_settle.domain.settlement.DailySettlement;
import java.time.LocalDate;
import java.time.LocalDateTime;

public record DailySettlementResponse(
	LocalDate settlementDate,
	String timeZone,
	LocalDateTime aggregatedAt,
	long recognizedOrderCount,
	long refundedOrderCount,
	long totalSalesAmount,
	long totalRefundAmount,
	long totalNetSalesAmount,
	long totalSupplyAmount,
	long totalVatAmount,
	TaxTypeSettlementResponse taxable,
	TaxTypeSettlementResponse taxFree
) {

	public static DailySettlementResponse from(DailySettlement settlement, LocalDateTime aggregatedAt) {
		return new DailySettlementResponse(
			settlement.settlementDate(),
			settlement.timeZone().getId(),
			aggregatedAt,
			settlement.recognizedOrderCount(),
			settlement.refundedOrderCount(),
			settlement.totalSalesAmount(),
			settlement.totalRefundAmount(),
			settlement.totalNetSalesAmount(),
			settlement.totalSupplyAmount(),
			settlement.totalVatAmount(),
			TaxTypeSettlementResponse.from(settlement.taxable()),
			TaxTypeSettlementResponse.from(settlement.taxFree())
		);
	}
}
