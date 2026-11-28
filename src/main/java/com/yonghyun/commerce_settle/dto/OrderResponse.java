package com.yonghyun.commerce_settle.dto;

import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderStatus;
import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
	Long id,
	OrderStatus status,
	long totalAmount,
	long taxableAmount,
	long taxableSupplyAmount,
	long taxableVatAmount,
	long taxFreeAmount,
	LocalDateTime orderedAt,
	LocalDateTime shippedAt,
	LocalDateTime deliveredAt,
	LocalDateTime canceledAt,
	LocalDateTime refundedAt,
	List<OrderItemResponse> items
) {

	public static OrderResponse from(Order order) {
		List<OrderItemResponse> itemResponses = order.getItems().stream()
			.map(OrderItemResponse::from)
			.toList();
		return new OrderResponse(
			order.getId(),
			order.getStatus(),
			order.getTotalAmount(),
			order.getTaxableAmount(),
			order.getTaxableSupplyAmount(),
			order.getTaxableVatAmount(),
			order.getTaxFreeAmount(),
			order.getOrderedAt(),
			order.getShippedAt(),
			order.getDeliveredAt(),
			order.getCanceledAt(),
			order.getRefundedAt(),
			itemResponses
		);
	}
}
