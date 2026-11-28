package com.yonghyun.commerce_settle.dto;

import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.settlement.TaxTypeSettlement;

public record TaxTypeSettlementResponse(
	TaxType taxType,
	long recognizedOrderCount,
	long refundedOrderCount,
	long salesAmount,
	long refundAmount,
	long netSalesAmount,
	long supplyAmount,
	long vatAmount
) {

	public static TaxTypeSettlementResponse from(TaxTypeSettlement settlement) {
		return new TaxTypeSettlementResponse(
			settlement.taxType(),
			settlement.recognizedOrderCount(),
			settlement.refundedOrderCount(),
			settlement.salesAmount(),
			settlement.refundAmount(),
			settlement.netSalesAmount(),
			settlement.supplyAmount(),
			settlement.vatAmount()
		);
	}
}
