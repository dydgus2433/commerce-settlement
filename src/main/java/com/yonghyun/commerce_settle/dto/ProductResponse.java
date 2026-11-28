package com.yonghyun.commerce_settle.dto;

import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import java.time.LocalDateTime;

public record ProductResponse(
	Long id,
	String name,
	long price,
	TaxType taxType,
	LocalDateTime createdAt
) {

	public static ProductResponse from(Product product) {
		return new ProductResponse(
			product.getId(),
			product.getName(),
			product.getPrice(),
			product.getTaxType(),
			product.getCreatedAt()
		);
	}
}
