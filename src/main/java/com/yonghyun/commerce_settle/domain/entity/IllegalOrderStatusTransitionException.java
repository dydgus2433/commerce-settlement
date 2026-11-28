package com.yonghyun.commerce_settle.domain.entity;

/**
 * 허용되지 않는 주문 상태 전이 시 발생한다. API 계층에서 409 Conflict로 매핑한다.
 */
public class IllegalOrderStatusTransitionException extends RuntimeException {

	private final OrderStatus from;
	private final OrderStatus to;

	public IllegalOrderStatusTransitionException(OrderStatus from, OrderStatus to) {
		super("주문 상태를 " + from + "에서 " + to + "(으)로 변경할 수 없습니다.");
		this.from = from;
		this.to = to;
	}

	public OrderStatus getFrom() {
		return from;
	}

	public OrderStatus getTo() {
		return to;
	}
}
