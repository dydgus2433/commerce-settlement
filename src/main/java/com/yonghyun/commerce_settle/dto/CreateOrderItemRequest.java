package com.yonghyun.commerce_settle.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record CreateOrderItemRequest(
	@NotNull(message = "상품 ID는 필수입니다.")
	@Positive(message = "상품 ID는 양수여야 합니다.")
	Long productId,

	@NotNull(message = "주문 수량은 필수입니다.")
	@Positive(message = "주문 수량은 1개 이상이어야 합니다.")
	Integer quantity
) {
}
