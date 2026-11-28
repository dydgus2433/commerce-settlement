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

		// 주문 재조회 시 기존 스냅샷 유지 검증
		Order foundOrder = orderRepository.findByIdWithItems(savedOrder.getId()).orElseThrow();
		assertThat(foundOrder.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(foundOrder.getTotalAmount()).isEqualTo(56_000L);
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
