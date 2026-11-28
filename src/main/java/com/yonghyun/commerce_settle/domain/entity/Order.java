package com.yonghyun.commerce_settle.domain.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "orders")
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

	@OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("id asc")
	private List<OrderItem> items = new ArrayList<>();

	private Order(List<OrderItem> orderItems) {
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
		this.orderedAt = LocalDateTime.now();
	}

	public static Order create(List<OrderItem> orderItems) {
		return new Order(orderItems);
	}

	public List<OrderItem> getItems() {
		return Collections.unmodifiableList(items);
	}
}
