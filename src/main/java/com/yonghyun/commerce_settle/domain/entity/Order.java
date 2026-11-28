package com.yonghyun.commerce_settle.domain.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(
	name = "orders",
	indexes = {
		@Index(name = "idx_orders_delivered_at", columnList = "delivered_at"),
		@Index(name = "idx_orders_refunded_at", columnList = "refunded_at")
	}
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private OrderStatus status;

	@Column(nullable = false)
	private long totalAmount;

	@Column(nullable = false, updatable = false)
	private LocalDateTime orderedAt;

	private LocalDateTime shippedAt;

	@Column(name = "delivered_at")
	private LocalDateTime deliveredAt;

	private LocalDateTime canceledAt;

	@Column(name = "refunded_at")
	private LocalDateTime refundedAt;

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("id asc")
	private List<OrderItem> items = new ArrayList<>();

	private Order(List<OrderItem> orderItems, Clock clock) {
		Objects.requireNonNull(clock, "clock must not be null");
		if (orderItems == null || orderItems.isEmpty()) {
			throw new IllegalArgumentException("주문에는 최소 1개 이상의 주문상품이 포함되어야 합니다.");
		}

		long sum = 0L;
		for (OrderItem item : orderItems) {
			if (item == null) {
				throw new IllegalArgumentException("주문상품 항목은 null일 수 없습니다.");
			}
			item.assignOrder(this);
			this.items.add(item);
			sum = Math.addExact(sum, item.getLineAmount());
		}

		this.status = OrderStatus.PAID;
		this.totalAmount = sum;
		this.orderedAt = LocalDateTime.now(clock);
	}

	public static Order create(List<OrderItem> orderItems, Clock clock) {
		return new Order(orderItems, clock);
	}

	public void ship(Clock clock) {
		Objects.requireNonNull(clock, "clock must not be null");
		status.assertCanTransitionTo(OrderStatus.SHIPPING);
		this.status = OrderStatus.SHIPPING;
		this.shippedAt = LocalDateTime.now(clock);
	}

	public void deliver(Clock clock) {
		Objects.requireNonNull(clock, "clock must not be null");
		status.assertCanTransitionTo(OrderStatus.DELIVERED);
		this.status = OrderStatus.DELIVERED;
		this.deliveredAt = LocalDateTime.now(clock);
	}

	public void cancel(Clock clock) {
		Objects.requireNonNull(clock, "clock must not be null");
		status.assertCanTransitionTo(OrderStatus.CANCELED);
		this.status = OrderStatus.CANCELED;
		this.canceledAt = LocalDateTime.now(clock);
	}

	public void refund(Clock clock) {
		Objects.requireNonNull(clock, "clock must not be null");
		status.assertCanTransitionTo(OrderStatus.REFUNDED);
		this.status = OrderStatus.REFUNDED;
		this.refundedAt = LocalDateTime.now(clock);
	}

	public List<OrderItem> getItems() {
		return Collections.unmodifiableList(items);
	}
}
