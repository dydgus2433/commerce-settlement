package com.yonghyun.commerce_settle.controller;

import com.yonghyun.commerce_settle.dto.CreateOrderRequest;
import com.yonghyun.commerce_settle.dto.OrderResponse;
import com.yonghyun.commerce_settle.service.OrderService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

	private final OrderService orderService;

	@PostMapping
	public ResponseEntity<OrderResponse> createOrder(@Valid @RequestBody CreateOrderRequest request) {
		OrderResponse response = orderService.createOrder(request);
		return ResponseEntity.created(URI.create("/api/orders/" + response.id()))
			.body(response);
	}

	@GetMapping("/{id}")
	public ResponseEntity<OrderResponse> getOrder(@PathVariable Long id) {
		return ResponseEntity.ok(orderService.getOrder(id));
	}

	@GetMapping
	public ResponseEntity<List<OrderResponse>> getOrders() {
		return ResponseEntity.ok(orderService.getOrders());
	}

	@PostMapping("/{id}/ship")
	public ResponseEntity<OrderResponse> shipOrder(@PathVariable Long id) {
		return ResponseEntity.ok(orderService.shipOrder(id));
	}

	@PostMapping("/{id}/deliver")
	public ResponseEntity<OrderResponse> deliverOrder(@PathVariable Long id) {
		return ResponseEntity.ok(orderService.deliverOrder(id));
	}

	@PostMapping("/{id}/cancel")
	public ResponseEntity<OrderResponse> cancelOrder(@PathVariable Long id) {
		return ResponseEntity.ok(orderService.cancelOrder(id));
	}

	@PostMapping("/{id}/refund")
	public ResponseEntity<OrderResponse> refundOrder(@PathVariable Long id) {
		return ResponseEntity.ok(orderService.refundOrder(id));
	}
}
