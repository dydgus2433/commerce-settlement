package com.yonghyun.commerce_settle.domain.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "products")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Product {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 200)
	private String name;

	@Column(nullable = false)
	private long price;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private TaxType taxType;

	@Column(nullable = false, updatable = false)
	private LocalDateTime createdAt;

	public Product(String name, long price, TaxType taxType) {
		this.name = validateName(name);
		this.price = validatePrice(price);
		this.taxType = validateTaxType(taxType);
		this.createdAt = LocalDateTime.now();
	}

	public void changeName(String newName) {
		this.name = validateName(newName);
	}

	public void changePrice(long newPrice) {
		this.price = validatePrice(newPrice);
	}

	public void changeTaxType(TaxType newTaxType) {
		this.taxType = validateTaxType(newTaxType);
	}

	private static String validateName(String name) {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("상품명은 비어 있을 수 없습니다.");
		}
		return name.trim();
	}

	private static long validatePrice(long price) {
		if (price <= 0) {
			throw new IllegalArgumentException("상품 가격은 0원보다 커야 합니다. 입력값: " + price);
		}
		return price;
	}

	private static TaxType validateTaxType(TaxType taxType) {
		if (taxType == null) {
			throw new IllegalArgumentException("과세 구분은 필수입니다.");
		}
		return taxType;
	}
}
