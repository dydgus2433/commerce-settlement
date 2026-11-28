package com.yonghyun.commerce_settle.domain.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.OrderStatus;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

@DataJpaTest
class OrderRepositoryTest {

	private static final Clock CLOCK = Clock.fixed(
		Instant.parse("2026-11-28T00:00:00Z"),
		ZoneId.of("Asia/Seoul")
	);

	@Autowired
	private ProductRepository productRepository;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private EntityManager entityManager;

	@Test
	@DisplayName("상품을 저장하고 ID로 조회할 수 있다")
	void saveAndFindProduct() {
		Product saved = productRepository.save(new Product("아메리카노 원두", 18_000L, TaxType.TAXABLE));
		entityManager.flush();
		entityManager.clear();

		Product found = productRepository.findById(saved.getId()).orElseThrow();

		assertThat(found.getId()).isEqualTo(saved.getId());
		assertThat(found.getName()).isEqualTo("아메리카노 원두");
		assertThat(found.getPrice()).isEqualTo(18_000L);
		assertThat(found.getTaxType()).isEqualTo(TaxType.TAXABLE);
		assertThat(found.getCreatedAt()).isNotNull();
	}

	@Test
	@DisplayName("주문 저장 시 주문상품이 cascade 영속화되고, 원본 상품 변경 후에도 DB 스냅샷이 유지된다")
	void saveOrderWithCascadeAndVerifySnapshotPersistence() {
		Product book = productRepository.save(new Product("도메인 주도 설계", 32_000L, TaxType.TAX_FREE));
		Product mug = productRepository.save(new Product("세라믹 머그컵", 12_000L, TaxType.TAXABLE));

		Order order = Order.create(List.of(
			OrderItem.from(book, 1),
			OrderItem.from(mug, 2)
		), CLOCK);
		Order savedOrder = orderRepository.save(order);
		entityManager.flush();
		entityManager.clear();

		// 원본 상품 정보 변경
		Product reloadedBook = productRepository.findById(book.getId()).orElseThrow();
		reloadedBook.changeName("도메인 주도 설계 개정판");
		reloadedBook.changePrice(40_000L);
		entityManager.flush();
		entityManager.clear();

		// 주문 재조회 시 기존 품목 스냅샷 및 주문 단위 과세·공급가액·부가세·면세 스냅샷 유지 검증
		// 과세 머그컵 12,000 × 2 = 24,000원 → vat = round(24000/11 = 2181.81...) = 2,182원, supply = 21,818원
		// 면세 도서 32,000 × 1 = 32,000원 → vat = 0원
		Order foundOrder = orderRepository.findByIdWithItems(savedOrder.getId()).orElseThrow();
		assertThat(foundOrder.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(foundOrder.getTotalAmount()).isEqualTo(56_000L);
		assertThat(foundOrder.getTaxableAmount()).isEqualTo(24_000L);
		assertThat(foundOrder.getTaxableSupplyAmount()).isEqualTo(21_818L);
		assertThat(foundOrder.getTaxableVatAmount()).isEqualTo(2_182L);
		assertThat(foundOrder.getTaxFreeAmount()).isEqualTo(32_000L);
		assertThat(foundOrder.getTaxableSupplyAmount() + foundOrder.getTaxableVatAmount())
			.isEqualTo(foundOrder.getTaxableAmount());
		assertThat(foundOrder.getTaxableAmount() + foundOrder.getTaxFreeAmount())
			.isEqualTo(foundOrder.getTotalAmount());
		assertThat(foundOrder.getItems()).hasSize(2);

		OrderItem bookItem = foundOrder.getItems().stream()
			.filter(item -> item.getProductId().equals(book.getId()))
			.findFirst()
			.orElseThrow();
		assertThat(bookItem.getProductName()).isEqualTo("도메인 주도 설계");
		assertThat(bookItem.getUnitPrice()).isEqualTo(32_000L);
		assertThat(bookItem.getTaxType()).isEqualTo(TaxType.TAX_FREE);
		assertThat(bookItem.getQuantity()).isEqualTo(1);
	}

	@Test
	@DisplayName("배송완료·환불 기간 조회 시 주문 스냅샷 컬럼이 정확히 영속화되어 복원된다")
	void settlementQueriesRestorePersistedOrderVatSnapshotColumns() {
		Product taxableTenWon = productRepository.save(new Product("소액 과세 상품", 10L, TaxType.TAXABLE));
		Product taxFreeItem = productRepository.save(new Product("소액 면세 상품", 20L, TaxType.TAX_FREE));

		Order order = Order.create(List.of(
			OrderItem.from(taxableTenWon, 1),
			OrderItem.from(taxFreeItem, 1)
		), CLOCK);
		order.ship(Clock.fixed(Instant.parse("2026-11-28T01:00:00Z"), ZoneId.of("Asia/Seoul")));
		order.deliver(Clock.fixed(Instant.parse("2026-11-28T03:00:00Z"), ZoneId.of("Asia/Seoul")));
		order.refund(Clock.fixed(Instant.parse("2026-11-29T03:00:00Z"), ZoneId.of("Asia/Seoul")));
		orderRepository.save(order);
		entityManager.flush();
		entityManager.clear();

		List<Order> delivered = orderRepository.findDeliveredOrdersBetween(
			java.time.LocalDate.of(2026, 11, 28).atStartOfDay(),
			java.time.LocalDate.of(2026, 11, 29).atStartOfDay()
		);
		List<Order> refunded = orderRepository.findRefundedOrdersBetween(
			java.time.LocalDate.of(2026, 11, 29).atStartOfDay(),
			java.time.LocalDate.of(2026, 11, 30).atStartOfDay()
		);

		assertThat(delivered).hasSize(1);
		assertThat(refunded).hasSize(1);
		for (Order persisted : List.of(delivered.getFirst(), refunded.getFirst())) {
			assertThat(persisted.getTotalAmount()).isEqualTo(30L);
			assertThat(persisted.getTaxableAmount()).isEqualTo(10L);
			assertThat(persisted.getTaxableSupplyAmount()).isEqualTo(9L);
			assertThat(persisted.getTaxableVatAmount()).isEqualTo(1L);
			assertThat(persisted.getTaxFreeAmount()).isEqualTo(20L);
		}
	}

	@Test
	@DisplayName("주문 목록을 주문상품과 함께 중복 없이 조회할 수 있다")
	void findAllWithItemsReturnsDistinctOrders() {
		Product p1 = productRepository.save(new Product("상품A", 10_000L, TaxType.TAXABLE));
		Product p2 = productRepository.save(new Product("상품B", 5_000L, TaxType.TAX_FREE));

		Order order1 = orderRepository.save(Order.create(List.of(
			OrderItem.from(p1, 1),
			OrderItem.from(p2, 2)
		), CLOCK));
		Order order2 = orderRepository.save(Order.create(List.of(
			OrderItem.from(p1, 3)
		), CLOCK));
		entityManager.flush();
		entityManager.clear();

		List<Order> orders = orderRepository.findAllWithItems();

		assertThat(orders).hasSize(2);
		assertThat(orders).extracting(Order::getId).containsExactly(order2.getId(), order1.getId());
		assertThat(orders.get(0).getItems()).hasSize(1);
		assertThat(orders.get(1).getItems()).hasSize(2);
	}
}
