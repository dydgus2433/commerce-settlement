package com.yonghyun.commerce_settle.service;

import com.yonghyun.commerce_settle.domain.entity.Order;
import com.yonghyun.commerce_settle.domain.entity.OrderItem;
import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.dto.CreateOrderItemRequest;
import com.yonghyun.commerce_settle.dto.CreateOrderRequest;
import com.yonghyun.commerce_settle.dto.OrderResponse;
import com.yonghyun.commerce_settle.exception.ResourceNotFoundException;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderService {

	private final OrderRepository orderRepository;
	private final ProductRepository productRepository;
	private final Clock clock;

	@Transactional
	public OrderResponse createOrder(CreateOrderRequest request) {
		Set<Long> requestedProductIds = request.items().stream()
			.map(CreateOrderItemRequest::productId)
			.collect(Collectors.toCollection(LinkedHashSet::new));

		Map<Long, Product> productMap = productRepository.findAllById(requestedProductIds).stream()
			.collect(Collectors.toMap(Product::getId, Function.identity()));

		List<Long> missingProductIds = requestedProductIds.stream()
			.filter(id -> !productMap.containsKey(id))
			.toList();
		if (!missingProductIds.isEmpty()) {
			throw new IllegalArgumentException("존재하지 않는 상품입니다. productIds=" + missingProductIds);
		}

		List<OrderItem> orderItems = request.items().stream()
			.map(itemRequest -> OrderItem.from(productMap.get(itemRequest.productId()), itemRequest.quantity()))
			.toList();

		Order order = Order.create(orderItems, clock);
		Order saved = orderRepository.save(order);
		return OrderResponse.from(saved);
	}

	public OrderResponse getOrder(Long id) {
		Order order = findOrderOrThrow(id);
		return OrderResponse.from(order);
	}

	public List<OrderResponse> getOrders() {
		return orderRepository.findAllWithItems().stream()
			.map(OrderResponse::from)
			.toList();
	}

	@Transactional
	public OrderResponse shipOrder(Long id) {
		Order order = findOrderOrThrow(id);
		order.ship(clock);
		return OrderResponse.from(order);
	}

	@Transactional
	public OrderResponse deliverOrder(Long id) {
		Order order = findOrderOrThrow(id);
		order.deliver(clock);
		return OrderResponse.from(order);
	}

	@Transactional
	public OrderResponse cancelOrder(Long id) {
		Order order = findOrderOrThrow(id);
		order.cancel(clock);
		return OrderResponse.from(order);
	}

	@Transactional
	public OrderResponse refundOrder(Long id) {
		Order order = findOrderOrThrow(id);
		order.refund(clock);
		return OrderResponse.from(order);
	}

	private Order findOrderOrThrow(Long id) {
		return orderRepository.findByIdWithItems(id)
			.orElseThrow(() -> new ResourceNotFoundException("주문을 찾을 수 없습니다. id=" + id));
	}
}
