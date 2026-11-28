package com.yonghyun.commerce_settle.domain.entity;

import com.yonghyun.commerce_settle.domain.settlement.VatCalculator;
import com.yonghyun.commerce_settle.domain.settlement.VatCalculator.VatSplit;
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

	/**
	 * 주문 생성 시점의 과세 품목 합계(부가세 포함) 스냅샷.
	 * 환불 시 매출 인식과 동일한 금액을 역분개하고, 추후 세율·반올림 정책 변경에도 과거 정산을 불변 유지한다.
	 */
	@Column(nullable = false, updatable = false)
	private long taxableAmount;

	/**
	 * 주문 생성 시점의 과세 공급가액 스냅샷({@code taxableAmount - taxableVatAmount}).
	 */
	@Column(nullable = false, updatable = false)
	private long taxableSupplyAmount;

	/**
	 * 주문 생성 시점의 과세 부가세 스냅샷({@code roundHalfUp(taxableAmount / 11)}).
	 */
	@Column(nullable = false, updatable = false)
	private long taxableVatAmount;

	/**
	 * 주문 생성 시점의 면세 품목 합계 스냅샷(부가세 0원, 공급가액과 동일).
	 */
	@Column(nullable = false, updatable = false)
	private long taxFreeAmount;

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

		long taxableSum = 0L;
		long taxFreeSum = 0L;
		for (OrderItem item : orderItems) {
			if (item == null) {
				throw new IllegalArgumentException("주문상품 항목은 null일 수 없습니다.");
			}
			item.assignOrder(this);
			this.items.add(item);
			long lineAmount = item.getLineAmount();
			if (item.getTaxType() == TaxType.TAXABLE) {
				taxableSum = Math.addExact(taxableSum, lineAmount);
			} else {
				taxFreeSum = Math.addExact(taxFreeSum, lineAmount);
			}
		}

		VatSplit taxableVatSplit = VatCalculator.split(TaxType.TAXABLE, taxableSum);

		this.status = OrderStatus.PAID;
		this.taxableAmount = taxableSum;
		this.taxableSupplyAmount = taxableVatSplit.supplyAmount();
		this.taxableVatAmount = taxableVatSplit.vatAmount();
		this.taxFreeAmount = taxFreeSum;
		this.totalAmount = Math.addExact(taxableSum, taxFreeSum);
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

	public boolean hasTaxableAmount() {
		return taxableAmount > 0L;
	}

	public boolean hasTaxFreeAmount() {
		return taxFreeAmount > 0L;
	}

	public List<OrderItem> getItems() {
		return Collections.unmodifiableList(items);
	}
}
