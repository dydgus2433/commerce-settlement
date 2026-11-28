package com.yonghyun.commerce_settle.domain.entity;

/**
 * 주문 상태와 허용 전이 규칙.
 * <pre>
 * PAID → SHIPPING → DELIVERED → REFUNDED
 * PAID → CANCELED (매출 인식 전 취소)
 * SHIPPING → CANCELED (매출 인식 전 취소)
 * CANCELED / REFUNDED → (종료, 전이 불가)
 * </pre>
 */
public enum OrderStatus {
	PAID,
	SHIPPING,
	DELIVERED,
	CANCELED,
	REFUNDED;

	public boolean canTransitionTo(OrderStatus target) {
		if (target == null) {
			return false;
		}
		return switch (this) {
			case PAID -> target == SHIPPING || target == CANCELED;
			case SHIPPING -> target == DELIVERED || target == CANCELED;
			case DELIVERED -> target == REFUNDED;
			case CANCELED, REFUNDED -> false;
		};
	}

	public void assertCanTransitionTo(OrderStatus target) {
		if (!canTransitionTo(target)) {
			throw new IllegalOrderStatusTransitionException(this, target);
		}
	}
}
