package com.yonghyun.commerce_settle.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

public record CreateOrderRequest(
	@NotEmpty(message = "주문상품은 최소 1개 이상이어야 합니다.")
	@Valid
	List<@NotNull(message = "주문상품 항목은 null일 수 없습니다.") CreateOrderItemRequest> items
) {
}
