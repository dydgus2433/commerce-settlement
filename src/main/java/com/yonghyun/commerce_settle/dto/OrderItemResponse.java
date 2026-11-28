package com.yonghyun.commerce_settle.dto;

import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.TaxType;

public record OrderItemResponse(
	Long id,
	Long productId,
	String productName,
	long unitPrice,
	TaxType taxType,
	int quantity,
	long lineAmount
) {

	public static OrderItemResponse from(OrderItem item) {
		return new OrderItemResponse(
			item.getId(),
			item.getProductId(),
			item.getProductName(),
			item.getUnitPrice(),
			item.getTaxType(),
			item.getQuantity(),
			item.getLineAmount()
		);
	}
}
