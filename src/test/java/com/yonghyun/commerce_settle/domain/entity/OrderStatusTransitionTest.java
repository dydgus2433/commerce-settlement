package com.yonghyun.commerce_settle.domain.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

class OrderStatusTransitionTest {

	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
	private static final Instant FIXED_INSTANT = Instant.parse("2026-11-28T03:00:00Z");
	private static final Clock FIXED_CLOCK = Clock.fixed(FIXED_INSTANT, ZONE);
	private static final LocalDateTime FIXED_TIME = LocalDateTime.ofInstant(FIXED_INSTANT, ZONE);

	@Nested
	@DisplayName("허용된 전이")
	class AllowedTransitions {

		@Test
		@DisplayName("PAID → SHIPPING 시 shippedAt이 기록된다")
		void paidToShipping() {
			Order order = paidOrder();

			order.ship(FIXED_CLOCK);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.SHIPPING);
			assertThat(order.getShippedAt()).isEqualTo(FIXED_TIME);
			assertThat(order.getDeliveredAt()).isNull();
			assertThat(order.getCanceledAt()).isNull();
		}

		@Test
		@DisplayName("SHIPPING → DELIVERED 시 deliveredAt이 기록된다")
		void shippingToDelivered() {
			Order order = paidOrder();
			order.ship(FIXED_CLOCK);
			Clock deliverClock = Clock.fixed(Instant.parse("2026-11-29T05:00:00Z"), ZONE);

			order.deliver(deliverClock);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
			assertThat(order.getDeliveredAt()).isEqualTo(LocalDateTime.ofInstant(
				Instant.parse("2026-11-29T05:00:00Z"), ZONE));
			assertThat(order.getCanceledAt()).isNull();
		}

		@Test
		@DisplayName("PAID → CANCELED 시 canceledAt이 기록된다")
		void paidToCanceled() {
			Order order = paidOrder();

			order.cancel(FIXED_CLOCK);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
			assertThat(order.getCanceledAt()).isEqualTo(FIXED_TIME);
			assertThat(order.getShippedAt()).isNull();
			assertThat(order.getDeliveredAt()).isNull();
		}

		@Test
		@DisplayName("SHIPPING → CANCELED 시 canceledAt이 기록된다")
		void shippingToCanceled() {
			Order order = paidOrder();
			order.ship(Clock.fixed(Instant.parse("2026-11-28T01:00:00Z"), ZONE));

			order.cancel(FIXED_CLOCK);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELED);
			assertThat(order.getCanceledAt()).isEqualTo(FIXED_TIME);
			assertThat(order.getShippedAt()).isNotNull();
			assertThat(order.getDeliveredAt()).isNull();
			assertThat(order.getRefundedAt()).isNull();
		}

		@Test
		@DisplayName("DELIVERED → REFUNDED 시 deliveredAt은 유지되고 refundedAt이 기록된다")
		void deliveredToRefunded() {
			Order order = paidOrder();
			Clock shipClock = Clock.fixed(Instant.parse("2026-11-28T01:00:00Z"), ZONE);
			Clock deliverClock = Clock.fixed(Instant.parse("2026-11-29T05:00:00Z"), ZONE);
			Clock refundClock = Clock.fixed(Instant.parse("2026-12-01T06:00:00Z"), ZONE);
			order.ship(shipClock);
			order.deliver(deliverClock);

			order.refund(refundClock);

			assertThat(order.getStatus()).isEqualTo(OrderStatus.REFUNDED);
			assertThat(order.getDeliveredAt()).isEqualTo(LocalDateTime.ofInstant(
				Instant.parse("2026-11-29T05:00:00Z"), ZONE));
			assertThat(order.getRefundedAt()).isEqualTo(LocalDateTime.ofInstant(
				Instant.parse("2026-12-01T06:00:00Z"), ZONE));
			assertThat(order.getCanceledAt()).isNull();
		}
	}

	@Nested
	@DisplayName("금지된 전이 (엔티티 메서드)")
	class ForbiddenEntityTransitions {

		@ParameterizedTest(name = "현재={0} 에 ship")
		@EnumSource(value = OrderStatus.class, names = {"SHIPPING", "DELIVERED", "CANCELED", "REFUNDED"})
		@DisplayName("PAID가 아니면 ship 불가")
		void cannotShipUnlessPaid(OrderStatus from) {
			Order order = orderInStatus(from);

			assertThatThrownBy(() -> order.ship(FIXED_CLOCK))
				.isInstanceOf(IllegalOrderStatusTransitionException.class)
				.hasMessageContaining(from.name())
				.hasMessageContaining(OrderStatus.SHIPPING.name());
			assertThat(order.getStatus()).isEqualTo(from);
		}

		@ParameterizedTest(name = "현재={0} 에 deliver")
		@EnumSource(value = OrderStatus.class, names = {"PAID", "DELIVERED", "CANCELED", "REFUNDED"})
		@DisplayName("SHIPPING이 아니면 deliver 불가")
		void cannotDeliverUnlessShipping(OrderStatus from) {
			Order order = orderInStatus(from);

			assertThatThrownBy(() -> order.deliver(FIXED_CLOCK))
				.isInstanceOf(IllegalOrderStatusTransitionException.class)
				.hasMessageContaining(from.name())
				.hasMessageContaining(OrderStatus.DELIVERED.name());
			assertThat(order.getStatus()).isEqualTo(from);
		}

		@ParameterizedTest(name = "현재={0} 에 cancel")
		@EnumSource(value = OrderStatus.class, names = {"DELIVERED", "CANCELED", "REFUNDED"})
		@DisplayName("DELIVERED·CANCELED·REFUNDED에서는 cancel 불가 (배송완료 이후는 refund 사용)")
		void cannotCancelFromDeliveredOrTerminal(OrderStatus from) {
			Order order = orderInStatus(from);

			assertThatThrownBy(() -> order.cancel(FIXED_CLOCK))
				.isInstanceOf(IllegalOrderStatusTransitionException.class)
				.hasMessageContaining(from.name())
				.hasMessageContaining(OrderStatus.CANCELED.name());
			assertThat(order.getStatus()).isEqualTo(from);
		}

		@ParameterizedTest(name = "현재={0} 에 refund")
		@EnumSource(value = OrderStatus.class, names = {"PAID", "SHIPPING", "CANCELED", "REFUNDED"})
		@DisplayName("DELIVERED가 아니면 refund 불가")
		void cannotRefundUnlessDelivered(OrderStatus from) {
			Order order = orderInStatus(from);

			assertThatThrownBy(() -> order.refund(FIXED_CLOCK))
				.isInstanceOf(IllegalOrderStatusTransitionException.class)
				.hasMessageContaining(from.name())
				.hasMessageContaining(OrderStatus.REFUNDED.name());
			assertThat(order.getStatus()).isEqualTo(from);
		}
	}

	@Nested
	@DisplayName("OrderStatus 전이 행렬 (모든 조합)")
	class TransitionMatrix {

		@ParameterizedTest(name = "{0} → {1}")
		@MethodSource("com.yonghyun.commerce_settle.domain.entity.OrderStatusTransitionTest#allCombinations")
		@DisplayName("허용 여부가 규칙과 일치한다")
		void matrixMatchesRules(OrderStatus from, OrderStatus to, boolean allowed) {
			assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
			if (allowed) {
				from.assertCanTransitionTo(to);
			} else {
				assertThatThrownBy(() -> from.assertCanTransitionTo(to))
					.isInstanceOf(IllegalOrderStatusTransitionException.class);
			}
		}

		@ParameterizedTest
		@EnumSource(OrderStatus.class)
		@DisplayName("null 대상은 false")
		void nullTarget(OrderStatus from) {
			assertThat(from.canTransitionTo(null)).isFalse();
		}
	}

	@Test
	@DisplayName("주문 생성 시 orderedAt은 Clock 기준이다")
	void createUsesClock() {
		Order order = paidOrder();

		assertThat(order.getStatus()).isEqualTo(OrderStatus.PAID);
		assertThat(order.getOrderedAt()).isEqualTo(FIXED_TIME);
		assertThat(order.getShippedAt()).isNull();
		assertThat(order.getDeliveredAt()).isNull();
		assertThat(order.getCanceledAt()).isNull();
		assertThat(order.getRefundedAt()).isNull();
	}

	static Stream<Arguments> allCombinations() {
		// 기대 허용 쌍을 하드코딩해 도메인 규칙과 독립적으로 검증한다.
		var allowed = java.util.Set.of(
			OrderStatus.PAID.name() + "->" + OrderStatus.SHIPPING.name(),
			OrderStatus.PAID.name() + "->" + OrderStatus.CANCELED.name(),
			OrderStatus.SHIPPING.name() + "->" + OrderStatus.DELIVERED.name(),
			OrderStatus.SHIPPING.name() + "->" + OrderStatus.CANCELED.name(),
			OrderStatus.DELIVERED.name() + "->" + OrderStatus.REFUNDED.name()
		);
		return Stream.of(OrderStatus.values())
			.flatMap(from -> Stream.of(OrderStatus.values())
				.map(to -> Arguments.of(from, to, allowed.contains(from.name() + "->" + to.name()))));
	}

	private static Order paidOrder() {
		Product product = new Product("테스트 상품", 10_000L, TaxType.TAXABLE);
		return Order.create(List.of(OrderItem.from(product, 1)), FIXED_CLOCK);
	}

	private static Order orderInStatus(OrderStatus status) {
		Order order = paidOrder();
		Clock earlier = Clock.fixed(Instant.parse("2026-11-27T00:00:00Z"), ZONE);
		return switch (status) {
			case PAID -> order;
			case SHIPPING -> {
				order.ship(earlier);
				yield order;
			}
			case DELIVERED -> {
				order.ship(earlier);
				order.deliver(earlier);
				yield order;
			}
			case CANCELED -> {
				order.cancel(earlier);
				yield order;
			}
			case REFUNDED -> {
				order.ship(earlier);
				order.deliver(earlier);
				order.refund(earlier);
				yield order;
			}
		};
	}
}
