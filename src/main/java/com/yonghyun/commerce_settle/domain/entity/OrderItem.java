package com.yonghyun.commerce_settle.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주문 시점의 상품 정보(상품명, 단가, 과세구분)를 스냅샷으로 보관하는 주문상품 엔티티.
 */
@Entity
@Table(name = "order_items")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "order_id", nullable = false)
	private Order order;

	@Column(name = "product_id", nullable = false)
	private Long productId;

	@Column(nullable = false, length = 200)
	private String productName;

	@Column(nullable = false)
	private long unitPrice;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TaxType taxType;

	@Column(nullable = false)
	private int quantity;

	private OrderItem(Long productId, String productName, long unitPrice, TaxType taxType, int quantity) {
		if (productName == null || productName.isBlank()) {
			throw new IllegalArgumentException("주문상품명은 비어 있을 수 없습니다.");
		}
		if (unitPrice <= 0) {
			throw new IllegalArgumentException("주문상품 단가는 0원보다 커야 합니다. 입력값: " + unitPrice);
		}
		if (taxType == null) {
			throw new IllegalArgumentException("주문상품 과세 구분은 필수입니다.");
		}
		if (quantity <= 0) {
			throw new IllegalArgumentException("주문 수량은 1개 이상이어야 합니다. 입력값: " + quantity);
		}
		this.productId = productId;
		this.productName = productName;
		this.unitPrice = unitPrice;
		this.taxType = taxType;
		this.quantity = quantity;
	}

	public static OrderItem from(Product product, int quantity) {
		if (product == null) {
			throw new IllegalArgumentException("상품은 필수입니다.");
		}
		return new OrderItem(
			product.getId(),
			product.getName(),
			product.getPrice(),
			product.getTaxType(),
			quantity
		);
	}

	public static OrderItem of(Long productId, String productName, long unitPrice, TaxType taxType, int quantity) {
		if (productId == null) {
			throw new IllegalArgumentException("상품 ID는 필수입니다.");
		}
		return new OrderItem(productId, productName, unitPrice, taxType, quantity);
	}

	public long getLineAmount() {
		return Math.multiplyExact(unitPrice, (long) quantity);
	}

	void assignOrder(Order order) {
		this.order = order;
	}
}
