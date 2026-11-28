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
	@DisplayName("단일 과세 주문상품으로 주문을 생성하면 총액과 주문 단위 공급가액·부가세 스냅샷이 계산되고 상태는 PAID가 된다")
	void createOrderWithSingleItem() {
		Product coffee = new Product("원두커피", 15_000L, TaxType.TAXABLE);
		OrderItem item = OrderItem.from(coffee, 3);

		Order order = Order.create(List.of(item), CLOCK);

		// 과세 45,000원 → vat = round(45000/11 = 4090.90...) = 4,091원, supply = 40,909원
		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getTotalAmount()).isEqualTo(45_000L);
		assertThat(order.getTaxableAmount()).isEqualTo(45_000L);
		assertThat(order.getTaxableSupplyAmount()).isEqualTo(40_909L);
		assertThat(order.getTaxableVatAmount()).isEqualTo(4_091L);
		assertThat(order.getTaxFreeAmount()).isZero();
		assertThat(order.getTaxableSupplyAmount() + order.getTaxableVatAmount()).isEqualTo(order.getTaxableAmount());
		assertThat(order.getOrderedAt()).isNotNull();
		assertThat(order.getItems()).hasSize(1);
		assertThat(order.getItems().getFirst().getLineAmount()).isEqualTo(45_000L);
	}

	@Test
	@DisplayName("과세·면세 복수 주문상품으로 주문을 생성하면 과세 부분만 부가세가 계산되고 면세는 부가세 0원으로 스냅샷된다")
	void createOrderWithMultipleMixedTaxItems() {
		Product keyboard = new Product("기계식 키보드", 120_000L, TaxType.TAXABLE);
		Product apple = new Product("제주 사과 3kg", 25_000L, TaxType.TAX_FREE);

		Order order = Order.create(List.of(
			OrderItem.from(keyboard, 1),
			OrderItem.from(apple, 2)
		), CLOCK);

		// 과세 120,000원 → vat = round(120000/11 = 10909.09...) = 10,909원, supply = 109,091원
		// 면세 50,000원 → vat = 0원
		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getTotalAmount()).isEqualTo(170_000L);
		assertThat(order.getTaxableAmount()).isEqualTo(120_000L);
		assertThat(order.getTaxableSupplyAmount()).isEqualTo(109_091L);
		assertThat(order.getTaxableVatAmount()).isEqualTo(10_909L);
		assertThat(order.getTaxFreeAmount()).isEqualTo(50_000L);
		assertThat(order.getTaxableSupplyAmount() + order.getTaxableVatAmount()).isEqualTo(order.getTaxableAmount());
		assertThat(order.getTaxableAmount() + order.getTaxFreeAmount()).isEqualTo(order.getTotalAmount());
		assertThat(order.getItems())
			.extracting(OrderItem::getProductName, OrderItem::getUnitPrice, OrderItem::getTaxType, OrderItem::getQuantity)
			.containsExactly(
				org.assertj.core.groups.Tuple.tuple("기계식 키보드", 120_000L, TaxType.TAXABLE, 1),
				org.assertj.core.groups.Tuple.tuple("제주 사과 3kg", 25_000L, TaxType.TAX_FREE, 2)
			);
	}

	@Test
	@DisplayName("면세 상품만 포함된 주문은 과세 금액과 부가세가 모두 0원이다")
	void createTaxFreeOnlyOrderHasZeroVat() {
		Product book = new Product("도메인 주도 설계", 32_000L, TaxType.TAX_FREE);

		Order order = Order.create(List.of(OrderItem.from(book, 2)), CLOCK);

		assertThat(order.getTotalAmount()).isEqualTo(64_000L);
		assertThat(order.getTaxableAmount()).isZero();
		assertThat(order.getTaxableSupplyAmount()).isZero();
		assertThat(order.getTaxableVatAmount()).isZero();
		assertThat(order.getTaxFreeAmount()).isEqualTo(64_000L);
		assertThat(order.hasTaxableAmount()).isFalse();
		assertThat(order.hasTaxFreeAmount()).isTrue();
	}

	@Test
	@DisplayName("한 주문 안에 과세 품목이 여러 개 있으면 품목별이 아니라 주문 과세 합계에 대해 부가세를 1회 계산한다")
	void multipleTaxableItemsInSingleOrderCalculateVatOnOrderTaxableSum() {
		Product candyA = new Product("사탕A", 5L, TaxType.TAXABLE);
		Product candyB = new Product("사탕B", 5L, TaxType.TAXABLE);

		// 품목별 계산이었다면 각 5원/11 = 0원 → 합 0원이 되지만, 주문 과세 합계 10원 기준으로는 vat 1원, supply 9원
		Order order = Order.create(List.of(
			OrderItem.from(candyA, 1),
			OrderItem.from(candyB, 1)
		), CLOCK);

		assertThat(order.getTaxableAmount()).isEqualTo(10L);
		assertThat(order.getTaxableSupplyAmount()).isEqualTo(9L);
		assertThat(order.getTaxableVatAmount()).isEqualTo(1L);
		assertThat(order.getTaxableSupplyAmount() + order.getTaxableVatAmount()).isEqualTo(order.getTaxableAmount());
	}

	@Test
	@DisplayName("원본 상품의 이름·가격·과세구분이 변경되어도 기존 주문의 스냅샷과 과세·부가세·총액은 유지된다")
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
		assertThat(order.getTaxFreeAmount()).isEqualTo(9_000L);
		assertThat(order.getTaxableAmount()).isZero();
		assertThat(order.getTaxableSupplyAmount()).isZero();
		assertThat(order.getTaxableVatAmount()).isZero();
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
