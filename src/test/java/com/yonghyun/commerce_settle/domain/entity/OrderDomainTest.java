package com.yonghyun.commerce_settle.domain.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class OrderDomainTest {

	private static final Clock CLOCK = Clock.fixed(
		Instant.parse("2026-11-28T00:00:00Z"),
		ZoneId.of("Asia/Seoul")
	);

	@Test
	@DisplayName("단일 주문상품으로 주문을 생성하면 총액이 계산되고 상태는 PAID가 된다")
	void createOrderWithSingleItem() {
		Product coffee = new Product("원두커피", 15_000L, TaxType.TAXABLE);
		OrderItem item = OrderItem.from(coffee, 3);

		Order order = Order.create(List.of(item), CLOCK);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getTotalAmount()).isEqualTo(45_000L);
		assertThat(order.getOrderedAt()).isNotNull();
		assertThat(order.getItems()).hasSize(1);
		assertThat(order.getItems().getFirst().getLineAmount()).isEqualTo(45_000L);
	}

	@Test
	@DisplayName("과세·면세 복수 주문상품으로 주문을 생성하면 각 항목의 합계가 총액이 된다")
	void createOrderWithMultipleMixedTaxItems() {
		Product keyboard = new Product("기계식 키보드", 120_000L, TaxType.TAXABLE);
		Product apple = new Product("제주 사과 3kg", 25_000L, TaxType.TAX_FREE);

		Order order = Order.create(List.of(
			OrderItem.from(keyboard, 1),
			OrderItem.from(apple, 2)
		), CLOCK);

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getTotalAmount()).isEqualTo(170_000L);
		assertThat(order.getItems())
			.extracting(OrderItem::getProductName, OrderItem::getUnitPrice, OrderItem::getTaxType, OrderItem::getQuantity)
			.containsExactly(
				org.assertj.core.groups.Tuple.tuple("기계식 키보드", 120_000L, TaxType.TAXABLE, 1),
				org.assertj.core.groups.Tuple.tuple("제주 사과 3kg", 25_000L, TaxType.TAX_FREE, 2)
			);
	}

	@Test
	@DisplayName("원본 상품의 이름·가격·과세구분이 변경되어도 기존 주문의 스냅샷과 총액은 유지된다")
	void orderItemSnapshotRemainsImmutableAfterProductChanges() {
		Product product = new Product("유기농 우유", 4_500L, TaxType.TAX_FREE);
		Order order = Order.create(List.of(OrderItem.from(product, 2)), CLOCK);

		product.changeName("프리미엄 유기농 우유");
		product.changePrice(6_000L);
		product.changeTaxType(TaxType.TAXABLE);

		OrderItem snapshot = order.getItems().getFirst();
		assertThat(snapshot.getProductName()).isEqualTo("유기농 우유");
		assertThat(snapshot.getUnitPrice()).isEqualTo(4_500L);
		assertThat(snapshot.getTaxType()).isEqualTo(TaxType.TAX_FREE);
		assertThat(order.getTotalAmount()).isEqualTo(9_000L);
	}

	@Test
	@DisplayName("주문의 주문상품 목록은 외부에서 수정할 수 없다")
	void orderItemsListIsUnmodifiable() {
		Product product = new Product("텀블러", 18_000L, TaxType.TAXABLE);
		Order order = Order.create(List.of(OrderItem.from(product, 1)), CLOCK);

		assertThatThrownBy(() -> order.getItems().add(OrderItem.from(product, 1)))
			.isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	@DisplayName("주문상품이 비어 있거나 null이면 주문 생성에 실패한다")
	void createOrderFailsWhenItemsEmptyOrNull() {
		assertThatThrownBy(() -> Order.create(List.of(), CLOCK))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> Order.create(null, CLOCK))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1, -10})
	@DisplayName("주문 수량이 0 이하이면 주문상품 생성에 실패한다")
	void createOrderItemFailsWhenQuantityNotPositive(int invalidQuantity) {
		Product product = new Product("노트북 거치대", 32_000L, TaxType.TAXABLE);

		assertThatThrownBy(() -> OrderItem.from(product, invalidQuantity))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, -10_000L})
	@DisplayName("상품 가격이나 주문상품 단가가 0원 이하이면 생성에 실패한다")
	void failsWhenPriceNotPositive(long invalidPrice) {
		assertThatThrownBy(() -> new Product("무선 마우스", invalidPrice, TaxType.TAXABLE))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> OrderItem.of(1L, "무선 마우스", invalidPrice, TaxType.TAXABLE, 1))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"   "})
	@DisplayName("상품명이 비어 있으면 생성 또는 변경에 실패한다")
	void productFailsWhenNameBlank(String invalidName) {
		assertThatThrownBy(() -> new Product(invalidName, 10_000L, TaxType.TAXABLE))
			.isInstanceOf(IllegalArgumentException.class);

		Product product = new Product("정상 상품", 10_000L, TaxType.TAXABLE);
		assertThatThrownBy(() -> product.changeName(invalidName))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("과세구분이 null이거나 상품이 null이면 예외가 발생한다")
	void failsWhenTaxTypeOrProductNull() {
		assertThatThrownBy(() -> new Product("책", 15_000L, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> OrderItem.from(null, 1))
			.isInstanceOf(IllegalArgumentException.class);
	}
}
