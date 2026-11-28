package com.yonghyun.commerce_settle.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.yonghyun.commerce_settle.domain.entity.Product;
import com.yonghyun.commerce_settle.domain.entity.TaxType;
import com.yonghyun.commerce_settle.domain.repository.OrderRepository;
import com.yonghyun.commerce_settle.domain.repository.ProductRepository;
import com.yonghyun.commerce_settle.dto.CreateOrderItemRequest;
import com.yonghyun.commerce_settle.dto.CreateOrderRequest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
class OrderStatusApiTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private OrderRepository orderRepository;

	@Autowired
	private ProductRepository productRepository;

	@BeforeEach
	void setUp() {
		orderRepository.deleteAll();
		productRepository.deleteAll();
	}

	@Test
	@DisplayName("PAID → SHIPPING → DELIVERED 성공 시 상태와 시각이 응답에 포함된다")
	void shipThenDeliverHappyPath() throws Exception {
		long orderId = createPaidOrder();

		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("SHIPPING"))
			.andExpect(jsonPath("$.shippedAt", notNullValue()))
			.andExpect(jsonPath("$.deliveredAt", nullValue()))
			.andExpect(jsonPath("$.canceledAt", nullValue()));

		mockMvc.perform(post("/api/orders/{id}/deliver", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DELIVERED"))
			.andExpect(jsonPath("$.shippedAt", notNullValue()))
			.andExpect(jsonPath("$.deliveredAt", notNullValue()))
			.andExpect(jsonPath("$.canceledAt", nullValue()));

		mockMvc.perform(get("/api/orders/{id}", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DELIVERED"))
			.andExpect(jsonPath("$.shippedAt", notNullValue()))
			.andExpect(jsonPath("$.deliveredAt", notNullValue()))
			.andExpect(jsonPath("$.canceledAt", nullValue()));
	}

	@Test
	@DisplayName("PAID 주문을 취소하면 CANCELED와 canceledAt이 반환된다")
	void cancelFromPaid() throws Exception {
		long orderId = createPaidOrder();

		mockMvc.perform(post("/api/orders/{id}/cancel", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELED"))
			.andExpect(jsonPath("$.canceledAt", notNullValue()))
			.andExpect(jsonPath("$.shippedAt", nullValue()))
			.andExpect(jsonPath("$.deliveredAt", nullValue()));
	}

	@Test
	@DisplayName("SHIPPING 주문을 취소할 수 있다")
	void cancelFromShipping() throws Exception {
		long orderId = createPaidOrder();
		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isOk());

		mockMvc.perform(post("/api/orders/{id}/cancel", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELED"))
			.andExpect(jsonPath("$.shippedAt", notNullValue()))
			.andExpect(jsonPath("$.canceledAt", notNullValue()));
	}

	@Test
	@DisplayName("존재하지 않는 주문 상태 변경은 404")
	void missingOrderReturns404() throws Exception {
		mockMvc.perform(post("/api/orders/{id}/ship", 999_999L))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.message", containsString("999999")));

		mockMvc.perform(post("/api/orders/{id}/deliver", 999_999L))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		mockMvc.perform(post("/api/orders/{id}/cancel", 999_999L))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		mockMvc.perform(post("/api/orders/{id}/refund", 999_999L))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	@DisplayName("DELIVERED 주문을 환불하면 REFUNDED와 refundedAt이 반환되고 deliveredAt은 유지된다")
	void refundFromDelivered() throws Exception {
		long orderId = createPaidOrder();
		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/{id}/deliver", orderId))
			.andExpect(status().isOk());

		mockMvc.perform(post("/api/orders/{id}/refund", orderId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REFUNDED"))
			.andExpect(jsonPath("$.deliveredAt", notNullValue()))
			.andExpect(jsonPath("$.refundedAt", notNullValue()))
			.andExpect(jsonPath("$.canceledAt", nullValue()));

		// 환불된 주문은 다시 환불/취소/배송 불가 (409)
		mockMvc.perform(post("/api/orders/{id}/refund", orderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"));
		mockMvc.perform(post("/api/orders/{id}/cancel", orderId))
			.andExpect(status().isConflict());
		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isConflict());
	}

	@Test
	@DisplayName("PAID·SHIPPING·CANCELED 상태에서 환불 요청 시 409 Conflict를 반환한다")
	void refundBeforeDeliveredReturns409() throws Exception {
		long paidOrderId = createPaidOrder();
		mockMvc.perform(post("/api/orders/{id}/refund", paidOrderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"))
			.andExpect(jsonPath("$.message", containsString("PAID")))
			.andExpect(jsonPath("$.message", containsString("REFUNDED")));

		mockMvc.perform(post("/api/orders/{id}/ship", paidOrderId))
			.andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/{id}/refund", paidOrderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"));

		mockMvc.perform(post("/api/orders/{id}/cancel", paidOrderId))
			.andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/{id}/refund", paidOrderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"));
	}

	@Test
	@DisplayName("불법 전이는 409 Conflict")
	void illegalTransitionsReturn409() throws Exception {
		long orderId = createPaidOrder();

		// PAID에서 바로 deliver
		mockMvc.perform(post("/api/orders/{id}/deliver", orderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"))
			.andExpect(jsonPath("$.message", containsString("PAID")))
			.andExpect(jsonPath("$.message", containsString("DELIVERED")));

		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isOk());
		mockMvc.perform(post("/api/orders/{id}/deliver", orderId))
			.andExpect(status().isOk());

		// DELIVERED 이후 cancel / ship
		mockMvc.perform(post("/api/orders/{id}/cancel", orderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"))
			.andExpect(jsonPath("$.message", containsString("DELIVERED")));

		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"));
	}

	@Test
	@DisplayName("취소된 주문은 다시 ship/deliver/cancel 불가 (409)")
	void canceledIsTerminal() throws Exception {
		long orderId = createPaidOrder();
		mockMvc.perform(post("/api/orders/{id}/cancel", orderId))
			.andExpect(status().isOk());

		mockMvc.perform(post("/api/orders/{id}/ship", orderId))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ILLEGAL_STATUS_TRANSITION"));
		mockMvc.perform(post("/api/orders/{id}/deliver", orderId))
			.andExpect(status().isConflict());
		mockMvc.perform(post("/api/orders/{id}/cancel", orderId))
			.andExpect(status().isConflict());
	}

	private long createPaidOrder() throws Exception {
		Product product = productRepository.save(new Product("상태전이 테스트 상품", 20_000L, TaxType.TAXABLE));
		CreateOrderRequest request = new CreateOrderRequest(List.of(
			new CreateOrderItemRequest(product.getId(), 1)
		));

		MvcResult result = mockMvc.perform(post("/api/orders")
				.contentType(MediaType.APPLICATION_JSON)
				.content(objectMapper.writeValueAsString(request)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.shippedAt", nullValue()))
			.andExpect(jsonPath("$.deliveredAt", nullValue()))
			.andExpect(jsonPath("$.canceledAt", nullValue()))
			.andReturn();

		JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
		return body.get("id").asLong();
	}
}
